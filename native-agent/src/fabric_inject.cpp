// fabric_inject.cpp — Native injection pipeline for fabric-bridge at runtime.
// Phase 1: JVM/JVMTI capabilities
// Phase 2: KnotClassLoader discovery
// Phase 3: attach JAR to KnotClassLoader + load Bootstrap on Knot
// Phase 4: confirm JAR attachment via Bootstrap.addJar (fallbacks)
// Phase 5: load Dispatch/ClassTransformer/Bridge on Knot, ABI + RegisterNatives
// Phase 6: retransform the loaded Window.updateDisplay class via JVMTI
// Phase 7: activate native runtime (Manager + Dispatch.active)
// Phase 8: schedule Bootstrap.start() on the Minecraft client thread

#include "fabric_inject.h"
#include <cstdio>
#include <cstring>
#include <cstdarg>
#include <string>
#include <mutex>
#include <thread>
#include <chrono>

// ── Structured logging ───────────────────────────────────────────────────────

static std::mutex g_log_mutex;

static void sanitize_detail(const char* in, char* out, size_t cap) {
    if (!out || cap == 0) return;
    if (!in) { out[0] = '\0'; return; }
    size_t j = 0;
    for (size_t i = 0; in[i] && j + 1 < cap; ++i) {
        char c = in[i];
        out[j++] = (c == '\n' || c == '\r' || c == '\t') ? ' ' : c;
    }
    out[j] = '\0';
}

static void runtime_log_path(wchar_t* out, size_t cap) {
    DWORD n = GetEnvironmentVariableW(L"LOCALCLIENT_RUNTIME_LOG", out, (DWORD)cap);
    if (n > 0 && n < cap) return;
    wchar_t base[MAX_PATH];
    DWORD m = GetEnvironmentVariableW(L"LOCALAPPDATA", base, MAX_PATH);
    if (m > 0 && m < MAX_PATH - 40) {
        wchar_t dir[MAX_PATH + 32];
        swprintf(dir, MAX_PATH + 32, L"%ls\\LocalClient", base);
        CreateDirectoryW(dir, nullptr);
        swprintf(out, cap, L"%ls\\LocalClient\\runtime.log", base);
        return;
    }
    swprintf(out, cap, L"runtime.log");
}

static void write_runtime_line(const char* line) {
    std::lock_guard<std::mutex> lock(g_log_mutex);
    wchar_t path[1024];
    runtime_log_path(path, 1024);
    FILE* f = _wfopen(path, L"ab");
    if (!f) return;
    fseek(f, 0, SEEK_END);
    long size = ftell(f);
    if (size > 262144) {
        fclose(f);
        f = _wfopen(path, L"wb");
        if (!f) return;
    }
    fwrite(line, 1, strlen(line), f);
    fwrite("\r\n", 1, 2, f);
    fclose(f);
}

void inject_log(int code, const char* message) {
    char clean[768];
    sanitize_detail(message, clean, sizeof(clean));
    char line[1100];
    snprintf(line, sizeof(line),
             "%llu [NATIVE] phase=NATIVE rc=%d detail=%s",
             (unsigned long long)GetTickCount64(), code, clean);
    write_runtime_line(line);
}

void inject_log_phase(int phase_num, const char* phase_name, int rc, const char* detail) {
    char clean[768];
    sanitize_detail(detail, clean, sizeof(clean));
    char line[1100];
    snprintf(line, sizeof(line),
             "%llu [PHASE %d] phase=%s rc=%d detail=%s",
             (unsigned long long)GetTickCount64(), phase_num, phase_name, rc, clean);
    write_runtime_line(line);
}

// ── JNI helpers ──────────────────────────────────────────────────────────────

static bool has_exception(JNIEnv* env) {
    return env && env->ExceptionCheck() == JNI_TRUE;
}

static std::string exception_string(JNIEnv* env) {
    if (!env || !env->ExceptionCheck()) return "";
    env->ExceptionDescribe();
    jthrowable ex = env->ExceptionOccurred();
    env->ExceptionClear();
    std::string out = "java-exception";
    if (ex) {
        jclass cls = env->GetObjectClass(ex);
        if (cls) {
            jmethodID toString = env->GetMethodID(cls, "toString", "()Ljava/lang/String;");
            if (toString && !env->ExceptionCheck()) {
                auto str = (jstring)env->CallObjectMethod(ex, toString);
                if (!env->ExceptionCheck() && str) {
                    const char* utf = env->GetStringUTFChars(str, nullptr);
                    if (utf) {
                        out = utf;
                        env->ReleaseStringUTFChars(str, utf);
                    }
                }
                if (env->ExceptionCheck()) env->ExceptionClear();
                if (str) env->DeleteLocalRef(str);
            } else if (env->ExceptionCheck()) {
                env->ExceptionClear();
            }
            env->DeleteLocalRef(cls);
        }
        env->DeleteLocalRef(ex);
    }
    for (char& c : out) {
        if (c == '\n' || c == '\r') c = ' ';
    }
    return out;
}

static jclass find_loaded_class(JNIEnv* env, jvmtiEnv* jvmti, const char* signature) {
    jint count = 0;
    jclass* classes = nullptr;
    if (jvmti->GetLoadedClasses(&count, &classes) != JVMTI_ERROR_NONE) return nullptr;
    jclass result = nullptr;
    for (jint i = 0; i < count; ++i) {
        char* sig = nullptr;
        if (jvmti->GetClassSignature(classes[i], &sig, nullptr) == JVMTI_ERROR_NONE && sig) {
            if (!result && strcmp(sig, signature) == 0) {
                result = (jclass)env->NewLocalRef(classes[i]);
                if (has_exception(env)) {
                    exception_string(env);
                    result = nullptr;
                }
            }
            jvmti->Deallocate((unsigned char*)sig);
        }
        env->DeleteLocalRef(classes[i]);
    }
    jvmti->Deallocate((unsigned char*)classes);
    return result;
}

static jfieldID lookup_field(JNIEnv* env, jclass cls, const char* name, const char* sig) {
    if (!cls) return nullptr;
    jfieldID id = env->GetFieldID(cls, name, sig);
    if (has_exception(env)) {
        env->ExceptionClear();
        return nullptr;
    }
    return id;
}

// ── ClassFileLoadHook — delegates bytecode transformation to Java ────────────

static jclass     g_transformer = nullptr;
static jmethodID  g_transform   = nullptr;
static char       g_window_name[256] = {0};
static volatile int g_hook_applied = 0;
static volatile int g_hook_rc = 0;
static char       g_hook_detail[256] = {0};

static void set_hook_error(int rc, const char* detail) {
    g_hook_rc = rc;
    snprintf(g_hook_detail, sizeof(g_hook_detail), "%s", detail ? detail : "");
}

static void JNICALL classFileLoadHook(
    jvmtiEnv*            jvmti,
    JNIEnv*              env,
    jclass               /*class_being_redefined*/,
    jobject              /*loader*/,
    const char*          name,
    jobject              /*protection_domain*/,
    jint                 class_data_len,
    const unsigned char* class_data,
    jint*                new_class_data_len,
    unsigned char**      new_class_data)
{
    if (!name || !g_window_name[0] || strcmp(name, g_window_name) != 0) return;
    if (!g_transformer || !g_transform || g_hook_applied) return;

    jbyteArray input = env->NewByteArray(class_data_len);
    if (!input) {
        std::string e = exception_string(env);
        set_hook_error(89, ("NewByteArray: " + e).c_str());
        return;
    }
    env->SetByteArrayRegion(input, 0, class_data_len, (const jbyte*)class_data);
    if (has_exception(env)) {
        std::string e = exception_string(env);
        env->DeleteLocalRef(input);
        set_hook_error(93, ("SetByteArrayRegion: " + e).c_str());
        return;
    }

    auto output = (jbyteArray)env->CallStaticObjectMethod(g_transformer, g_transform, input);
    env->DeleteLocalRef(input);
    if (has_exception(env)) {
        std::string e = exception_string(env);
        set_hook_error(90, ("ClassTransformer exception: " + e).c_str());
        return;
    }
    if (!output) {
        set_hook_error(91, "ClassTransformer returned null");
        return;
    }

    jint len = env->GetArrayLength(output);
    if (has_exception(env) || len <= 0) {
        std::string e = has_exception(env) ? exception_string(env) : "empty";
        env->DeleteLocalRef(output);
        set_hook_error(91, ("invalid transformed array: " + e).c_str());
        return;
    }
    unsigned char* buf = nullptr;
    jvmtiError alloc_err = jvmti->Allocate(len, &buf);
    if (alloc_err != JVMTI_ERROR_NONE || !buf) {
        env->DeleteLocalRef(output);
        char detail[128];
        snprintf(detail, sizeof(detail), "Allocate failed err=%d len=%d", (int)alloc_err, (int)len);
        set_hook_error(92, detail);
        return;
    }
    env->GetByteArrayRegion(output, 0, len, (jbyte*)buf);
    env->DeleteLocalRef(output);
    if (has_exception(env)) {
        std::string e = exception_string(env);
        jvmti->Deallocate(buf);
        set_hook_error(94, ("GetByteArrayRegion: " + e).c_str());
        return;
    }
    *new_class_data     = buf;
    *new_class_data_len = len;
    g_hook_applied = 1;
    g_hook_rc = 0;
    snprintf(g_hook_detail, sizeof(g_hook_detail), "transformed_bytes=%d", (int)len);
}

// ── Phase 1 — JVM discovery + JVMTI capabilities ────────────────────────────

typedef jint (JNICALL *GetCreatedJavaVMsFn)(JavaVM**, jsize, jsize*);

static GetCreatedJavaVMsFn resolve_get_created_java_vms() {
    HMODULE jvm = GetModuleHandleA("jvm.dll");
    if (!jvm) jvm = LoadLibraryA("jvm.dll");
    if (!jvm) return nullptr;
    return (GetCreatedJavaVMsFn)(void*)GetProcAddress(jvm, "JNI_GetCreatedJavaVMs");
}

static int phase1_jvm(InjectContext* ctx) {
    GetCreatedJavaVMsFn get_vms = resolve_get_created_java_vms();
    if (!get_vms) {
        inject_log_phase(1, "JVM", 9, "JNI_GetCreatedJavaVMs unavailable (jvm.dll not found)");
        return 9;
    }
    JavaVM* vms[1] = {nullptr};
    jsize count = 0;
    for (int i = 0; i < 20; ++i) {
        if (get_vms(vms, 1, &count) == JNI_OK && count > 0) break;
        std::this_thread::sleep_for(std::chrono::milliseconds(500));
    }
    if (count == 0) {
        inject_log_phase(1, "JVM", 10, "No JVM found after 10s");
        return 10;
    }
    ctx->vm = vms[0];

    JNIEnv* env = nullptr;
    jint rc = ctx->vm->GetEnv((void**)&env, JNI_VERSION_1_8);
    if (rc == JNI_EDETACHED) {
        JavaVMAttachArgs args{JNI_VERSION_1_8, (char*)"localclient-inject", nullptr};
        if (ctx->vm->AttachCurrentThread((void**)&env, &args) != JNI_OK) {
            inject_log_phase(1, "JVM", 11, "AttachCurrentThread failed");
            return 11;
        }
        ctx->attached_thread = true;
    } else if (rc != JNI_OK) {
        inject_log_phase(1, "JVM", 12, "GetEnv(JNIEnv) failed");
        return 12;
    }
    ctx->env = env;

    jvmtiEnv* jvmti = nullptr;
    if (ctx->vm->GetEnv((void**)&jvmti, JVMTI_VERSION_1_2) != JNI_OK || !jvmti) {
        inject_log_phase(1, "JVM", 13, "JVMTI 1.2 not available");
        return 13;
    }
    ctx->jvmti = jvmti;

    jvmtiCapabilities caps{};
    caps.can_retransform_classes = 1;
    caps.can_generate_all_class_hook_events = 1;
    jvmtiError err = jvmti->AddCapabilities(&caps);
    if (err != JVMTI_ERROR_NONE) {
        char detail[128];
        snprintf(detail, sizeof(detail), "AddCapabilities failed jvmti_err=%d", (int)err);
        inject_log_phase(1, "JVM", 14, detail);
        return 14;
    }

    inject_log_phase(1, "JVM", 0,
                     "jvmti=1.2 capabilities=retransform,class_hook attached_thread=1");
    return 0;
}

// ── Phase 2 — Find KnotClassLoader instance ──────────────────────────────────

static int phase2_find_knot(InjectContext* ctx) {
    JNIEnv*   env   = ctx->env;
    jvmtiEnv* jvmti = ctx->jvmti;
    const char* via = nullptr;

    for (int attempt = 0; attempt < 60 && !ctx->knot_loader; ++attempt) {
        jclass knot_cls = find_loaded_class(env, jvmti,
                "Lnet/fabricmc/loader/impl/launch/knot/KnotClassLoader;");
        jclass fabric_cls = find_loaded_class(env, jvmti,
                "Lnet/fabricmc/loader/impl/FabricLoaderImpl;");

        // Strategy A: FabricLoaderImpl is loaded by the KnotClassLoader
        if (knot_cls && fabric_cls) {
            jclass clsClass = env->FindClass("java/lang/Class");
            if (clsClass) {
                jmethodID getCL = env->GetMethodID(clsClass, "getClassLoader",
                                                   "()Ljava/lang/ClassLoader;");
                if (getCL && !has_exception(env)) {
                    jobject loader = env->CallObjectMethod(fabric_cls, getCL);
                    if (has_exception(env)) {
                        exception_string(env);
                    } else if (loader && env->IsInstanceOf(loader, knot_cls)) {
                        ctx->knot_loader = env->NewGlobalRef(loader);
                        if (ctx->knot_loader) via = "FabricLoaderImpl";
                    }
                    if (loader) env->DeleteLocalRef(loader);
                } else if (has_exception(env)) {
                    exception_string(env);
                }
                env->DeleteLocalRef(clsClass);
            } else if (has_exception(env)) {
                exception_string(env);
            }
        }

        // Strategy B: any loaded class whose ClassLoader is a KnotClassLoader
        if (!ctx->knot_loader && knot_cls) {
            jclass classCls = env->FindClass("java/lang/Class");
            jmethodID getCL = (classCls && !has_exception(env))
                    ? env->GetMethodID(classCls, "getClassLoader", "()Ljava/lang/ClassLoader;") : nullptr;
            if (has_exception(env)) exception_string(env);
            if (getCL) {
                jint loaded_count = 0;
                jclass* loaded = nullptr;
                if (jvmti->GetLoadedClasses(&loaded_count, &loaded) == JVMTI_ERROR_NONE) {
                    for (jint i = 0; i < loaded_count; ++i) {
                        if (!ctx->knot_loader) {
                            jobject loader = env->CallObjectMethod(loaded[i], getCL);
                            if (has_exception(env)) {
                                env->ExceptionClear();
                            } else if (loader && env->IsInstanceOf(loader, knot_cls)) {
                                ctx->knot_loader = env->NewGlobalRef(loader);
                                if (ctx->knot_loader) via = "loaded_class_loader";
                            }
                            if (loader) env->DeleteLocalRef(loader);
                        }
                        env->DeleteLocalRef(loaded[i]);
                    }
                    jvmti->Deallocate((unsigned char*)loaded);
                }
            }
            if (classCls) env->DeleteLocalRef(classCls);
        }

        // Strategy C: thread context classloader
        if (!ctx->knot_loader && knot_cls) {
            jthread* threads = nullptr;
            jint thread_count = 0;
            if (jvmti->GetAllThreads(&thread_count, &threads) == JVMTI_ERROR_NONE) {
                jclass thrCls = env->FindClass("java/lang/Thread");
                if (thrCls) {
                    jmethodID getCtx = env->GetMethodID(thrCls, "getContextClassLoader",
                                                        "()Ljava/lang/ClassLoader;");
                    if (getCtx && !has_exception(env)) {
                        for (jint t = 0; t < thread_count && !ctx->knot_loader; ++t) {
                            jobject cl = env->CallObjectMethod(threads[t], getCtx);
                            if (has_exception(env)) {
                                env->ExceptionClear();
                            } else if (cl && env->IsInstanceOf(cl, knot_cls)) {
                                ctx->knot_loader = env->NewGlobalRef(cl);
                                if (ctx->knot_loader) via = "thread_context";
                            }
                            if (cl) env->DeleteLocalRef(cl);
                        }
                    } else if (has_exception(env)) {
                        env->ExceptionClear();
                    }
                    env->DeleteLocalRef(thrCls);
                } else if (has_exception(env)) {
                    env->ExceptionClear();
                }
                for (jint t = 0; t < thread_count; ++t) env->DeleteLocalRef(threads[t]);
                jvmti->Deallocate((unsigned char*)threads);
            }
        }

        if (knot_cls) env->DeleteLocalRef(knot_cls);
        if (fabric_cls) env->DeleteLocalRef(fabric_cls);

        if (!ctx->knot_loader)
            std::this_thread::sleep_for(std::chrono::milliseconds(500));
    }

    if (!ctx->knot_loader) {
        inject_log_phase(2, "KNOT_DISCOVERY", 20,
                         "KnotClassLoader not found after 30s");
        return 20;
    }
    char detail[160];
    snprintf(detail, sizeof(detail), "loader=KnotClassLoader via=%s", via ? via : "unknown");
    inject_log_phase(2, "KNOT_DISCOVERY", 0, detail);
    return 0;
}

// ── JAR attachment helpers (native reflection into KnotClassLoader) ──────────

static bool attach_via_addCodeSource(JNIEnv* env, jobject knot, jobject pathObj,
                                     std::string& err) {
    jclass knotCls = env->GetObjectClass(knot);
    if (!knotCls) { err = "GetObjectClass failed"; return false; }
    jfieldID df = lookup_field(env, knotCls,
            "delegate", "Lnet/fabricmc/loader/impl/launch/knot/KnotClassDelegate;");
    jobject delegate = nullptr;
    if (df) {
        delegate = env->GetObjectField(knot, df);
        if (has_exception(env)) { err = "GetObjectField(delegate): " + exception_string(env); env->DeleteLocalRef(knotCls); return false; }
    }
    if (!delegate) {
        err = "delegate field/method unavailable";
        env->DeleteLocalRef(knotCls);
        return false;
    }
    jclass dcls = env->GetObjectClass(delegate);
    jmethodID m = dcls ? env->GetMethodID(dcls, "addCodeSource", "(Ljava/nio/file/Path;)V") : nullptr;
    if (!m || has_exception(env)) {
        err = "addCodeSource lookup: " + exception_string(env);
        if (dcls) env->DeleteLocalRef(dcls);
        env->DeleteLocalRef(delegate);
        env->DeleteLocalRef(knotCls);
        return false;
    }
    env->CallVoidMethod(delegate, m, pathObj);
    if (has_exception(env)) {
        err = "addCodeSource: " + exception_string(env);
        env->DeleteLocalRef(dcls);
        env->DeleteLocalRef(delegate);
        env->DeleteLocalRef(knotCls);
        return false;
    }
    env->DeleteLocalRef(dcls);
    env->DeleteLocalRef(delegate);
    env->DeleteLocalRef(knotCls);
    return true;
}

static bool attach_via_addUrlFwd(JNIEnv* env, jobject knot, jobject urlObj,
                                 std::string& err) {
    jclass knotCls = env->GetObjectClass(knot);
    if (!knotCls) { err = "GetObjectClass failed"; return false; }
    jmethodID m = env->GetMethodID(knotCls, "addUrlFwd", "(Ljava/net/URL;)V");
    if (!m || has_exception(env)) {
        err = "addUrlFwd lookup: " + exception_string(env);
        env->DeleteLocalRef(knotCls);
        return false;
    }
    env->CallVoidMethod(knot, m, urlObj);
    if (has_exception(env)) {
        err = "addUrlFwd: " + exception_string(env);
        env->DeleteLocalRef(knotCls);
        return false;
    }
    env->DeleteLocalRef(knotCls);
    return true;
}

static bool attach_via_urlClassLoader(JNIEnv* env, jobject knot, jobject urlObj,
                                      std::string& err) {
    jclass knotCls = env->GetObjectClass(knot);
    if (!knotCls) { err = "GetObjectClass failed"; return false; }
    jfieldID uf = lookup_field(env, knotCls,
            "urlLoader", "Lnet/fabricmc/loader/impl/launch/knot/KnotClassLoader$DynamicURLClassLoader;");
    jobject urlLoader = nullptr;
    if (uf) {
        urlLoader = env->GetObjectField(knot, uf);
        if (has_exception(env)) { err = "GetObjectField(urlLoader): " + exception_string(env); env->DeleteLocalRef(knotCls); return false; }
    }
    if (!urlLoader) {
        err = "urlLoader field unavailable";
        env->DeleteLocalRef(knotCls);
        return false;
    }
    jclass uclCls = env->FindClass("java/net/URLClassLoader");
    jmethodID addURL = (uclCls && !has_exception(env))
            ? env->GetMethodID(uclCls, "addURL", "(Ljava/net/URL;)V") : nullptr;
    if (!addURL || has_exception(env)) {
        err = "URLClassLoader.addURL lookup: " + exception_string(env);
        if (uclCls) env->DeleteLocalRef(uclCls);
        env->DeleteLocalRef(urlLoader);
        env->DeleteLocalRef(knotCls);
        return false;
    }
    env->CallVoidMethod(urlLoader, addURL, urlObj);
    bool ok = !has_exception(env);
    if (!ok) err = "URLClassLoader.addURL: " + exception_string(env);
    env->DeleteLocalRef(uclCls);
    env->DeleteLocalRef(urlLoader);
    env->DeleteLocalRef(knotCls);
    return ok;
}

// ── Phase 3 — Attach JAR to Knot + load Bootstrap on KnotClassLoader ─────────

static int phase3_load_bootstrap(InjectContext* ctx, std::string& strategy_out) {
    JNIEnv* env = ctx->env;
    env->PushLocalFrame(32);

    jclass fileCls = env->FindClass("java/io/File");
    jmethodID fileCtor = fileCls ? env->GetMethodID(fileCls, "<init>", "(Ljava/lang/String;)V") : nullptr;
    jmethodID toPath = fileCls ? env->GetMethodID(fileCls, "toPath", "()Ljava/nio/file/Path;") : nullptr;
    jmethodID toURI = fileCls ? env->GetMethodID(fileCls, "toURI", "()Ljava/net/URI;") : nullptr;
    jstring jpath = env->NewStringUTF(ctx->jar_path);
    jobject fileObj = (fileCtor && jpath) ? env->NewObject(fileCls, fileCtor, jpath) : nullptr;
    jobject pathObj = (fileObj && toPath) ? env->CallObjectMethod(fileObj, toPath) : nullptr;
    jobject uriObj = (fileObj && toURI) ? env->CallObjectMethod(fileObj, toURI) : nullptr;
    jclass uriCls = env->FindClass("java/net/URI");
    jmethodID toURL = (uriCls && !has_exception(env)) ? env->GetMethodID(uriCls, "toURL", "()Ljava/net/URL;") : nullptr;
    jobject urlObj = (uriObj && toURL) ? env->CallObjectMethod(uriObj, toURL) : nullptr;
    if (has_exception(env) || !pathObj || !urlObj) {
        std::string e = has_exception(env) ? exception_string(env) : "null path/url";
        inject_log_phase(3, "BOOTSTRAP_LOAD", 30,
                         ("jar path/url setup failed: " + e).c_str());
        env->PopLocalFrame(nullptr);
        return 30;
    }

    std::string errors;
    std::string strategy;
    bool attached = false;
    std::string err;

    if (attach_via_addCodeSource(env, ctx->knot_loader, pathObj, err)) {
        attached = true;
        strategy = "KnotClassDelegate.addCodeSource(Path)";
    } else {
        errors += "delegate.addCodeSource=" + err + "; ";
    }
    if (!attached) {
        err.clear();
        if (attach_via_addUrlFwd(env, ctx->knot_loader, urlObj, err)) {
            attached = true;
            strategy = "KnotClassLoader.addUrlFwd(URL)";
        } else {
            errors += "addUrlFwd=" + err + "; ";
        }
    }
    if (!attached) {
        err.clear();
        if (attach_via_urlClassLoader(env, ctx->knot_loader, urlObj, err)) {
            attached = true;
            strategy = "URLClassLoader.addURL(URL)";
        } else {
            errors += "URLClassLoader.addURL=" + err + "; ";
            errors += "AddToSystemClassLoaderSearch=unavailable(no Instrumentation)";
        }
    }
    if (!attached) {
        inject_log_phase(3, "BOOTSTRAP_LOAD", 31,
                         ("jar attach failed: " + errors).c_str());
        env->PopLocalFrame(nullptr);
        return 31;
    }

    // Load local.Bootstrap through the KnotClassLoader itself (no temp URLClassLoader).
    jclass clCls = env->FindClass("java/lang/ClassLoader");
    jmethodID loadClass = clCls ? env->GetMethodID(clCls, "loadClass",
                                                 "(Ljava/lang/String;)Ljava/lang/Class;") : nullptr;
    jstring name = env->NewStringUTF("local.Bootstrap");
    jclass bootstrapLocal = (loadClass && name)
            ? (jclass)env->CallObjectMethod(ctx->knot_loader, loadClass, name) : nullptr;
    if (has_exception(env) || !bootstrapLocal) {
        std::string e = has_exception(env) ? exception_string(env) : "null class";
        inject_log_phase(3, "BOOTSTRAP_LOAD", 32,
                         ("local.Bootstrap load failed on KnotClassLoader: " + e).c_str());
        env->PopLocalFrame(nullptr);
        return 32;
    }

    jclass classCls = env->FindClass("java/lang/Class");
    jmethodID getCL = classCls ? env->GetMethodID(classCls, "getClassLoader",
                                                  "()Ljava/lang/ClassLoader;") : nullptr;
    jobject bLoader = (getCL && !has_exception(env))
            ? env->CallObjectMethod(bootstrapLocal, getCL) : nullptr;
    if (has_exception(env) || !bLoader || !env->IsSameObject(bLoader, ctx->knot_loader)) {
        std::string e = has_exception(env) ? exception_string(env) : "wrong or null classloader";
        inject_log_phase(3, "BOOTSTRAP_LOAD", 33,
                         ("Bootstrap classloader mismatch: " + e).c_str());
        env->PopLocalFrame(nullptr);
        return 33;
    }

    ctx->bootstrap_class = (jclass)env->NewGlobalRef(bootstrapLocal);
    if (!ctx->bootstrap_class) {
        inject_log_phase(3, "BOOTSTRAP_LOAD", 34, "NewGlobalRef(Bootstrap) failed");
        env->PopLocalFrame(nullptr);
        return 34;
    }
    strategy_out = strategy;
    env->PopLocalFrame(nullptr);
    return 0;
}

// ── Phase 4 — Confirm JAR attachment via Bootstrap.addJar ────────────────────

static int phase4_add_jar(InjectContext* ctx, const std::string& strategy) {
    JNIEnv* env = ctx->env;
    env->PushLocalFrame(8);

    jmethodID addJar = env->GetStaticMethodID(ctx->bootstrap_class, "addJar",
                                              "(Ljava/lang/ClassLoader;Ljava/lang/String;)V");
    if (!addJar || has_exception(env)) {
        std::string e = has_exception(env) ? exception_string(env) : "method id null";
        inject_log_phase(4, "JAR_ATTACH", 40,
                         ("Bootstrap.addJar not found: " + e).c_str());
        env->PopLocalFrame(nullptr);
        return 40;
    }
    jstring jarStr = env->NewStringUTF(ctx->jar_path);
    env->CallStaticVoidMethod(ctx->bootstrap_class, addJar, ctx->knot_loader, jarStr);
    if (has_exception(env)) {
        std::string e = exception_string(env);
        inject_log_phase(4, "JAR_ATTACH", 41,
                         ("Bootstrap.addJar failed: " + e).c_str());
        env->PopLocalFrame(nullptr);
        return 41;
    }
    env->PopLocalFrame(nullptr);
    char detail[256];
    snprintf(detail, sizeof(detail), "confirmed=true initial_strategy=%s", strategy.c_str());
    inject_log_phase(4, "JAR_ATTACH", 0, detail);
    return 0;
}

// ── Phase 5 — Load classes from Knot + ABI + RegisterNatives ─────────────────

static int load_knot_class(JNIEnv* env, jobject knot, jmethodID loadClass,
                           const char* name, jclass* outGlobal,
                           int failRc, const char* phaseName) {
    jstring jname = env->NewStringUTF(name);
    jclass local = (jclass)env->CallObjectMethod(knot, loadClass, jname);
    if (has_exception(env) || !local) {
        std::string e = has_exception(env) ? exception_string(env) : "null";
        char detail[256];
        snprintf(detail, sizeof(detail), "%s load failed: %s", name, e.c_str());
        inject_log_phase(5, phaseName, failRc, detail);
        return failRc;
    }
    jclass classCls = env->FindClass("java/lang/Class");
    jmethodID getCL = classCls ? env->GetMethodID(classCls, "getClassLoader",
                                                  "()Ljava/lang/ClassLoader;") : nullptr;
    jobject loader = (getCL && !has_exception(env))
            ? env->CallObjectMethod(local, getCL) : nullptr;
    if (has_exception(env) || !loader || !env->IsSameObject(loader, knot)) {
        std::string e = has_exception(env) ? exception_string(env) : "classloader mismatch";
        char detail[256];
        snprintf(detail, sizeof(detail), "%s loaded by wrong loader: %s", name, e.c_str());
        inject_log_phase(5, phaseName, failRc + 1, detail);
        return failRc + 1;
    }
    if (outGlobal) {
        *outGlobal = (jclass)env->NewGlobalRef(local);
        if (!*outGlobal) {
            inject_log_phase(5, phaseName, failRc + 2, "NewGlobalRef failed");
            return failRc + 2;
        }
    }
    return 0;
}

static int phase5_load_classes(InjectContext* ctx) {
    JNIEnv* env = ctx->env;
    env->PushLocalFrame(16);

    jclass clCls = env->FindClass("java/lang/ClassLoader");
    jmethodID loadClass = clCls ? env->GetMethodID(clCls, "loadClass",
                                                 "(Ljava/lang/String;)Ljava/lang/Class;") : nullptr;
    if (!loadClass || has_exception(env)) {
        std::string e = has_exception(env) ? exception_string(env) : "null";
        inject_log_phase(5, "CLASS_LOAD", 50,
                         ("ClassLoader.loadClass missing: " + e).c_str());
        env->PopLocalFrame(nullptr);
        return 50;
    }

    int rc = load_knot_class(env, ctx->knot_loader, loadClass, "local.Dispatch",
                             &ctx->dispatch_class, 50, "CLASS_LOAD");
    if (rc) { env->PopLocalFrame(nullptr); return rc; }

    jmethodID abi = env->GetStaticMethodID(ctx->dispatch_class, "abi", "()I");
    int version = 0;
    if (abi && !has_exception(env)) {
        version = env->CallStaticIntMethod(ctx->dispatch_class, abi);
    }
    if (has_exception(env) || version != 5) {
        std::string e = has_exception(env) ? exception_string(env) : "value";
        char detail[160];
        snprintf(detail, sizeof(detail), "Dispatch.abi expected=5 got=%d err=%s",
                 version, e.c_str());
        inject_log_phase(5, "CLASS_LOAD", 51, detail);
        env->PopLocalFrame(nullptr);
        return 51;
    }

    rc = load_knot_class(env, ctx->knot_loader, loadClass, "local.ClassTransformer",
                         &ctx->transformer_class, 52, "CLASS_LOAD");
    if (rc) { env->PopLocalFrame(nullptr); return rc; }

    // Bridge must also resolve through Knot (no duplicate class in temp loader).
    jclass bridgeLocal = nullptr;
    rc = load_knot_class(env, ctx->knot_loader, loadClass, "local.Bridge",
                         nullptr, 54, "CLASS_LOAD");
    if (rc) { env->PopLocalFrame(nullptr); return rc; }
    (void)bridgeLocal;

    int reg = register_natives(env, ctx->dispatch_class);
    if (has_exception(env)) {
        std::string e = exception_string(env);
        char detail[200];
        snprintf(detail, sizeof(detail), "RegisterNatives threw: %s", e.c_str());
        inject_log_phase(5, "CLASS_LOAD", 56, detail);
        env->PopLocalFrame(nullptr);
        return 56;
    }
    if (reg != 0) {
        char detail[160];
        snprintf(detail, sizeof(detail), "RegisterNatives returned rc=%d", reg);
        inject_log_phase(5, "CLASS_LOAD", 55, detail);
        env->PopLocalFrame(nullptr);
        return 55;
    }

    env->PopLocalFrame(nullptr);
    inject_log_phase(5, "CLASS_LOAD", 0,
                     "classes=Dispatch,ClassTransformer,Bridge loader=KnotClassLoader abi=5 natives=registered");
    return 0;
}

// ── Phase 6 — Transform Window.updateDisplay via JVMTI RetransformClasses ────

static int phase6_transform_window(InjectContext* ctx) {
    JNIEnv*   env   = ctx->env;
    jvmtiEnv* jvmti = ctx->jvmti;
    env->PushLocalFrame(16);

    g_transformer = ctx->transformer_class;
    g_transform = env->GetStaticMethodID(g_transformer, "transformWindow", "([B)[B");
    if (!g_transform || has_exception(env)) {
        std::string e = has_exception(env) ? exception_string(env) : "null";
        g_transformer = nullptr;
        g_transform = nullptr;
        inject_log_phase(6, "WINDOW_TRANSFORM", 60,
                         ("ClassTransformer.transformWindow not found: " + e).c_str());
        env->PopLocalFrame(nullptr);
        return 60;
    }

    jclass windowClass = find_loaded_class(env, jvmti,
            "Lcom/mojang/blaze3d/platform/Window;");
    if (!windowClass) {
        windowClass = find_loaded_class(env, jvmti,
                "Lnet/minecraft/class_1041;");
    }
    if (!windowClass) {
        g_transformer = nullptr;
        g_transform = nullptr;
        inject_log_phase(6, "WINDOW_TRANSFORM", 63,
                         "Window class not loaded (named/intermediary not found)");
        env->PopLocalFrame(nullptr);
        return 63;
    }

    std::string internal = "unknown";
    char* sig = nullptr;
    if (jvmti->GetClassSignature(windowClass, &sig, nullptr) == JVMTI_ERROR_NONE && sig) {
        internal = sig;
        if (internal.size() >= 2 && internal.front() == 'L' && internal.back() == ';')
            internal = internal.substr(1, internal.size() - 2);
        jvmti->Deallocate((unsigned char*)sig);
    }
    snprintf(g_window_name, sizeof(g_window_name), "%s", internal.c_str());
    g_hook_applied = 0;
    g_hook_rc = 0;
    g_hook_detail[0] = '\0';

    jvmtiEventCallbacks cbs{};
    cbs.ClassFileLoadHook = classFileLoadHook;
    jvmtiError err = jvmti->SetEventCallbacks(&cbs, sizeof(cbs));
    if (err != JVMTI_ERROR_NONE) {
        char detail[128];
        snprintf(detail, sizeof(detail), "SetEventCallbacks jvmti_err=%d", (int)err);
        g_transformer = nullptr; g_transform = nullptr; g_window_name[0] = '\0';
        inject_log_phase(6, "WINDOW_TRANSFORM", 61, detail);
        env->PopLocalFrame(nullptr);
        return 61;
    }
    err = jvmti->SetEventNotificationMode(JVMTI_ENABLE,
            JVMTI_EVENT_CLASS_FILE_LOAD_HOOK, nullptr);
    if (err != JVMTI_ERROR_NONE) {
        char detail[128];
        snprintf(detail, sizeof(detail), "EnableEvent CLASS_FILE_LOAD_HOOK jvmti_err=%d", (int)err);
        g_transformer = nullptr; g_transform = nullptr; g_window_name[0] = '\0';
        inject_log_phase(6, "WINDOW_TRANSFORM", 62, detail);
        env->PopLocalFrame(nullptr);
        return 62;
    }

    err = jvmti->RetransformClasses(1, &windowClass);
    jvmti->SetEventNotificationMode(JVMTI_DISABLE,
            JVMTI_EVENT_CLASS_FILE_LOAD_HOOK, nullptr);
    env->DeleteLocalRef(windowClass);
    g_transformer = nullptr;
    g_transform = nullptr;
    g_window_name[0] = '\0';

    if (err != JVMTI_ERROR_NONE) {
        char detail[256];
        snprintf(detail, sizeof(detail), "RetransformClasses jvmti_err=%d class=%s hook_rc=%d hook=%s",
                 (int)err, internal.c_str(), g_hook_rc, g_hook_detail);
        inject_log_phase(6, "WINDOW_TRANSFORM", 64, detail);
        env->PopLocalFrame(nullptr);
        return 64;
    }
    if (!g_hook_applied) {
        char detail[256];
        snprintf(detail, sizeof(detail), "hook not applied hook_rc=%d hook_detail=%s class=%s",
                 g_hook_rc, g_hook_detail, internal.c_str());
        inject_log_phase(6, "WINDOW_TRANSFORM", 65, detail);
        env->PopLocalFrame(nullptr);
        return 65;
    }

    env->PopLocalFrame(nullptr);
    char detail[256];
    snprintf(detail, sizeof(detail), "class=%s hook=%s", internal.c_str(), g_hook_detail);
    inject_log_phase(6, "WINDOW_TRANSFORM", 0, detail);
    return 0;
}

// ── Phase 7 — Activate runtime (Manager + Dispatch.active) ───────────────────

static int phase7_activate(InjectContext* ctx) {
    JNIEnv* env = ctx->env;
    int native_rc = activate_runtime(env, ctx->dispatch_class);
    if (has_exception(env)) {
        std::string e = exception_string(env);
        inject_log_phase(7, "RUNTIME_ACTIVATE", 71,
                         ("JNI exception after activate_runtime: " + e).c_str());
        return 71;
    }
    if (native_rc != 0) {
        char detail[128];
        snprintf(detail, sizeof(detail), "activate_runtime rc=%d", native_rc);
        inject_log_phase(7, "RUNTIME_ACTIVATE", 70, detail);
        return 70;
    }
    inject_log_phase(7, "RUNTIME_ACTIVATE", 0, "running=1 active=1 abi=5");
    return 0;
}

// ── Phase 8 — Bootstrap.start() scheduled on client thread ───────────────────

static int phase8_bootstrap(InjectContext* ctx) {
    JNIEnv* env = ctx->env;
    env->PushLocalFrame(8);

    jmethodID start = env->GetStaticMethodID(ctx->bootstrap_class, "start",
                                             "(Ljava/lang/ClassLoader;)I");
    if (!start || has_exception(env)) {
        std::string e = has_exception(env) ? exception_string(env) : "null";
        inject_log_phase(8, "BOOTSTRAP_START", 80,
                         ("Bootstrap.start not found: " + e).c_str());
        env->PopLocalFrame(nullptr);
        return 80;
    }
    jint start_rc = env->CallStaticIntMethod(ctx->bootstrap_class, start, ctx->knot_loader);
    if (has_exception(env)) {
        std::string e = exception_string(env);
        inject_log_phase(8, "BOOTSTRAP_START", 81,
                         ("Bootstrap.start threw: " + e).c_str());
        env->PopLocalFrame(nullptr);
        return 81;
    }
    env->PopLocalFrame(nullptr);
    if (start_rc != 0) {
        char detail[128];
        snprintf(detail, sizeof(detail), "Bootstrap.start returned %d", (int)start_rc);
        inject_log_phase(8, "BOOTSTRAP_START", 82, detail);
        return 82;
    }
    inject_log_phase(8, "BOOTSTRAP_START", 0,
                     "CLIENT_INIT scheduled via Minecraft.execute");
    return 0;
}

// ── Main entry point ─────────────────────────────────────────────────────────

int inject_run(HMODULE dll_handle) {
    InjectContext ctx{};
    ctx.dll = dll_handle;

    char dll_path[MAX_PATH];
    DWORD n = GetModuleFileNameA(dll_handle, dll_path, MAX_PATH);
    if (n == 0 || n >= MAX_PATH) {
        inject_log_phase(0, "INJECT_START", 1, "GetModuleFileNameA failed");
        return 1;
    }
    char* sep = strrchr(dll_path, '\\');
    if (!sep) {
        inject_log_phase(0, "INJECT_START", 2, "Invalid DLL path");
        return 2;
    }
    *(sep + 1) = '\0';
    snprintf(ctx.jar_path, sizeof(ctx.jar_path), "%sfabric-bridge-1.0.jar", dll_path);

    char detail[MAX_PATH + 64];
    snprintf(detail, sizeof(detail), "jar=%s thread=inject-worker", ctx.jar_path);
    inject_log_phase(0, "INJECT_START", 0, detail);

    if (GetFileAttributesA(ctx.jar_path) == INVALID_FILE_ATTRIBUTES) {
        inject_log_phase(0, "INJECT_START", 3,
                         "fabric-bridge-1.0.jar not found next to DLL");
        if (ctx.attached_thread && ctx.vm) ctx.vm->DetachCurrentThread();
        return 3;
    }

    int rc = 0;
    std::string attach_strategy;
    if ((rc = phase1_jvm(&ctx))) goto cleanup;
    if ((rc = phase2_find_knot(&ctx))) goto cleanup;

    if ((rc = phase3_load_bootstrap(&ctx, attach_strategy))) goto cleanup;
    {
        char p3detail[320];
        snprintf(p3detail, sizeof(p3detail),
                 "class=local.Bootstrap loader=KnotClassLoader attach=%s",
                 attach_strategy.c_str());
        inject_log_phase(3, "BOOTSTRAP_LOAD", 0, p3detail);
    }

    if ((rc = phase4_add_jar(&ctx, attach_strategy))) goto cleanup;
    if ((rc = phase5_load_classes(&ctx))) goto cleanup;
    if ((rc = phase6_transform_window(&ctx))) goto cleanup;
    if ((rc = phase7_activate(&ctx))) goto cleanup;
    if ((rc = phase8_bootstrap(&ctx))) goto cleanup;

cleanup:
    if (ctx.env && has_exception(ctx.env)) {
        std::string e = exception_string(ctx.env);
        inject_log_phase(9, "JNI_CLEANUP", 1,
                         ("pending exception cleared: " + e).c_str());
    }
    if (ctx.attached_thread && ctx.vm) {
        jint detach_rc = ctx.vm->DetachCurrentThread();
        if (detach_rc != JNI_OK) {
            char det[96];
            snprintf(det, sizeof(det), "DetachCurrentThread rc=%d", (int)detach_rc);
            inject_log_phase(9, "THREAD_DETACH", detach_rc, det);
        } else {
            inject_log_phase(9, "THREAD_DETACH", 0, "inject-worker detached");
        }
    }
    char done[160];
    snprintf(done, sizeof(done), "rc=%d result=%s", rc, rc == 0 ? "success" : "failed");
    inject_log_phase(9, "INJECT_DONE", rc, done);
    return rc;
}
