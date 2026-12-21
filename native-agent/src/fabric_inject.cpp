// fabric_inject.cpp - Native injection pipeline for Minecraft Java 1.21.11 vanilla.
// The bridge JAR is standalone (no Fabric Loader / KnotClassLoader / Fabric API).
//
// Phase 1: JVM discovery + JVMTI capabilities (retransform + class hook)
// Phase 2: locate the ClassLoader that loaded Minecraft / Window (vanilla AppClassLoader)
// Phase 3: attach the bridge JAR with JVMTI AddToSystemClassLoaderSearch (or URLClassLoader fallback)
//          and load local.Bootstrap through the game ClassLoader
// Phase 4: confirm JAR visibility via Bootstrap.addJar (URLClassLoader/ucp fallbacks)
// Phase 5: load Dispatch/ClassTransformer/Bridge through the same ClassLoader, validate ABI and
//          register native methods
// Phase 6: retransform Window.updateDisplay (named or obfuscated, found by ASM fingerprint)
// Phase 7: activate the native runtime (Manager + Dispatch.active)
// Phase 8: run Bootstrap.start(loader) to validate the bridge side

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

void inject_log_event(const char* phase_name, int rc, const char* detail) {
    char clean[768];
    sanitize_detail(detail, clean, sizeof(clean));
    char line[1100];
    snprintf(line, sizeof(line),
             "%llu [NATIVE] phase=%s rc=%d detail=%s",
             (unsigned long long)GetTickCount64(), phase_name, rc, clean);
    write_runtime_line(line);
}

// ── JNI helpers ──────────────────────────────────────────────────────────────

static bool has_exception(JNIEnv* env) {
    return env && env->ExceptionCheck() == JNI_TRUE;
}

static std::string exception_string(JNIEnv* env, bool describe = true) {
    if (!env || !env->ExceptionCheck()) return "";
    if (describe) env->ExceptionDescribe();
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

static std::string loader_class_name(JNIEnv* env, jobject loader) {
    if (!loader) return "bootstrap";
    std::string result = "unknown";
    jclass objCls = env->GetObjectClass(loader);
    jclass classCls = env->FindClass("java/lang/Class");
    if (objCls && classCls && !has_exception(env)) {
        jmethodID getName = env->GetMethodID(classCls, "getName", "()Ljava/lang/String;");
        if (getName && !has_exception(env)) {
            auto str = (jstring)env->CallObjectMethod(objCls, getName);
            if (!has_exception(env) && str) {
                const char* utf = env->GetStringUTFChars(str, nullptr);
                if (utf) {
                    result = utf;
                    env->ReleaseStringUTFChars(str, utf);
                }
                env->DeleteLocalRef(str);
            }
            if (has_exception(env)) exception_string(env, false);
        } else if (has_exception(env)) {
            exception_string(env, false);
        }
    } else if (has_exception(env)) {
        exception_string(env, false);
    }
    if (objCls) env->DeleteLocalRef(objCls);
    if (classCls) env->DeleteLocalRef(classCls);
    return result;
}

static jclass load_class_through(JNIEnv* env, jobject loader, jmethodID loadClass,
                                 const char* name, std::string* error) {
    jstring jname = env->NewStringUTF(name);
    if (!jname) {
        if (error) *error = "NewStringUTF failed";
        return nullptr;
    }
    auto cls = (jclass)env->CallObjectMethod(loader, loadClass, jname);
    env->DeleteLocalRef(jname);
    if (has_exception(env) || !cls) {
        if (error) *error = has_exception(env) ? exception_string(env) : "null class";
        return nullptr;
    }
    return cls;
}

// ── ClassFileLoadHook - delegates bytecode transformation to Java ────────────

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
        std::string e = exception_string(env, false);
        set_hook_error(89, ("NewByteArray: " + e).c_str());
        return;
    }
    env->SetByteArrayRegion(input, 0, class_data_len, (const jbyte*)class_data);
    if (has_exception(env)) {
        std::string e = exception_string(env, false);
        env->DeleteLocalRef(input);
        set_hook_error(93, ("SetByteArrayRegion: " + e).c_str());
        return;
    }

    auto output = (jbyteArray)env->CallStaticObjectMethod(g_transformer, g_transform, input);
    env->DeleteLocalRef(input);
    if (has_exception(env)) {
        std::string e = exception_string(env, false);
        set_hook_error(90, ("ClassTransformer exception: " + e).c_str());
        return;
    }
    if (!output) {
        set_hook_error(91, "ClassTransformer returned null");
        return;
    }

    jint len = env->GetArrayLength(output);
    if (has_exception(env) || len <= 0) {
        std::string e = has_exception(env) ? exception_string(env, false) : "empty";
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
        std::string e = exception_string(env, false);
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

// ── Phase 1 - JVM discovery + JVMTI capabilities ─────────────────────────────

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

// ── Phase 2 - Find the ClassLoader that loaded Minecraft / Window ────────────

static bool is_anchor_signature(const char* sig) {
    if (!sig) return false;
    return strcmp(sig, "Lcom/mojang/blaze3d/platform/Window;") == 0
        || strcmp(sig, "Lfyk;") == 0
        || strcmp(sig, "Lnet/minecraft/class_1041;") == 0
        || strcmp(sig, "Lnet/minecraft/client/Minecraft;") == 0
        || strcmp(sig, "Lgfj;") == 0;
}

static int phase2_find_loader(InjectContext* ctx) {
    JNIEnv*   env   = ctx->env;
    jvmtiEnv* jvmti = ctx->jvmti;
    std::string via;

    for (int attempt = 0; attempt < 60 && !ctx->game_loader; ++attempt) {
        jint count = 0;
        jclass* classes = nullptr;
        if (jvmti->GetLoadedClasses(&count, &classes) != JVMTI_ERROR_NONE) {
            std::this_thread::sleep_for(std::chrono::milliseconds(500));
            continue;
        }
        jclass classCls = env->FindClass("java/lang/Class");
        jmethodID getCL = (classCls && !has_exception(env))
                ? env->GetMethodID(classCls, "getClassLoader", "()Ljava/lang/ClassLoader;") : nullptr;
        if (has_exception(env)) exception_string(env, false);
        if (getCL) {
            for (jint i = 0; i < count && !ctx->game_loader; ++i) {
                char* sig = nullptr;
                if (jvmti->GetClassSignature(classes[i], &sig, nullptr) == JVMTI_ERROR_NONE && sig) {
                    if (is_anchor_signature(sig)) {
                        jobject loader = env->CallObjectMethod(classes[i], getCL);
                        if (has_exception(env)) {
                            exception_string(env, false);
                        } else if (loader) {
                            jobject global = env->NewGlobalRef(loader);
                            if (global) {
                                ctx->game_loader = global;
                                via = sig;
                            }
                            env->DeleteLocalRef(loader);
                        }
                    }
                    jvmti->Deallocate((unsigned char*)sig);
                }
                env->DeleteLocalRef(classes[i]);
            }
        } else {
            for (jint i = 0; i < count; ++i) env->DeleteLocalRef(classes[i]);
        }
        if (classCls) env->DeleteLocalRef(classCls);
        jvmti->Deallocate((unsigned char*)classes);
        if (!ctx->game_loader) {
            std::this_thread::sleep_for(std::chrono::milliseconds(500));
        }
    }

    if (!ctx->game_loader) {
        jclass classCls = env->FindClass("java/lang/ClassLoader");
        jmethodID getSystem = (classCls && !has_exception(env))
                ? env->GetStaticMethodID(classCls, "getSystemClassLoader", "()Ljava/lang/ClassLoader;") : nullptr;
        if (has_exception(env)) exception_string(env, false);
        if (getSystem) {
            jobject sys = env->CallStaticObjectMethod(classCls, getSystem);
            if (has_exception(env)) exception_string(env, false);
            else if (sys) {
                ctx->game_loader = env->NewGlobalRef(sys);
                if (ctx->game_loader) via = "ClassLoader.getSystemClassLoader";
                env->DeleteLocalRef(sys);
            }
        }
        if (classCls) env->DeleteLocalRef(classCls);
    }

    if (!ctx->game_loader) {
        inject_log_phase(2, "LOADER_DISCOVERY", 20,
                         "Minecraft/Window class loader not found after 30s");
        return 20;
    }

    std::string cls = loader_class_name(env, ctx->game_loader);
    char detail[320];
    snprintf(detail, sizeof(detail), "loader=%s via=%s",
             cls.c_str(), via.empty() ? "unknown" : via.c_str());
    inject_log_phase(2, "LOADER_DISCOVERY", 0, detail);
    return 0;
}

// ── Phase 3 - Attach JAR and load local.Bootstrap ────────────────────────────

static jobject make_jar_url(JNIEnv* env, const char* jar_path) {
    jclass fileCls = env->FindClass("java/io/File");
    jmethodID fileCtor = fileCls ? env->GetMethodID(fileCls, "<init>", "(Ljava/lang/String;)V") : nullptr;
    jmethodID toURI = fileCls ? env->GetMethodID(fileCls, "toURI", "()Ljava/net/URI;") : nullptr;
    jclass uriCls = env->FindClass("java/net/URI");
    jmethodID toURL = (uriCls && !has_exception(env))
            ? env->GetMethodID(uriCls, "toURL", "()Ljava/net/URL;") : nullptr;
    jstring jpath = env->NewStringUTF(jar_path);
    if (has_exception(env) || !fileCls || !fileCtor || !toURI || !uriCls || !toURL || !jpath) {
        if (has_exception(env)) exception_string(env, false);
        if (jpath) env->DeleteLocalRef(jpath);
        if (uriCls) env->DeleteLocalRef(uriCls);
        if (fileCls) env->DeleteLocalRef(fileCls);
        return nullptr;
    }
    jobject fileObj = env->NewObject(fileCls, fileCtor, jpath);
    env->DeleteLocalRef(jpath);
    jobject uriObj = (fileObj && !has_exception(env)) ? env->CallObjectMethod(fileObj, toURI) : nullptr;
    jobject urlObj = (uriObj && !has_exception(env)) ? env->CallObjectMethod(uriObj, toURL) : nullptr;
    if (has_exception(env)) exception_string(env, false);
    if (fileObj) env->DeleteLocalRef(fileObj);
    if (uriObj) env->DeleteLocalRef(uriObj);
    env->DeleteLocalRef(uriCls);
    env->DeleteLocalRef(fileCls);
    return urlObj;
}

static jclass load_bootstrap_from_temp_loader(JNIEnv* env, jobject parent, jobject urlObj,
                                              jobject* tempLoaderGlobal) {
    jclass urlCls = env->FindClass("java/net/URL");
    jclass uclCls = env->FindClass("java/net/URLClassLoader");
    jmethodID ctor = (uclCls && !has_exception(env))
            ? env->GetMethodID(uclCls, "<init>", "([Ljava/net/URL;Ljava/lang/ClassLoader;)V") : nullptr;
    jmethodID loadClass = (uclCls && !has_exception(env))
            ? env->GetMethodID(uclCls, "loadClass", "(Ljava/lang/String;)Ljava/lang/Class;") : nullptr;
    if (!urlCls || !uclCls || !ctor || !loadClass || has_exception(env)) {
        if (has_exception(env)) exception_string(env, false);
        if (urlCls) env->DeleteLocalRef(urlCls);
        if (uclCls) env->DeleteLocalRef(uclCls);
        return nullptr;
    }
    jobjectArray urls = env->NewObjectArray(1, urlCls, urlObj);
    jobject temp = (urls && !has_exception(env)) ? env->NewObject(uclCls, ctor, urls, parent) : nullptr;
    if (urls) env->DeleteLocalRef(urls);
    if (has_exception(env) || !temp) {
        if (has_exception(env)) exception_string(env, false);
        env->DeleteLocalRef(urlCls);
        env->DeleteLocalRef(uclCls);
        return nullptr;
    }
    std::string err;
    jclass boot = load_class_through(env, temp, loadClass, "local.Bootstrap", &err);
    if (!boot) {
        env->DeleteLocalRef(temp);
        env->DeleteLocalRef(urlCls);
        env->DeleteLocalRef(uclCls);
        return nullptr;
    }
    jobject global = env->NewGlobalRef(temp);
    env->DeleteLocalRef(temp);
    env->DeleteLocalRef(urlCls);
    env->DeleteLocalRef(uclCls);
    if (!global) {
        env->DeleteLocalRef(boot);
        return nullptr;
    }
    *tempLoaderGlobal = global;
    return boot;
}

static int phase3_load_bootstrap(InjectContext* ctx, std::string& strategy_out) {
    JNIEnv* env = ctx->env;
    env->PushLocalFrame(64);

    bool attached = false;
    std::string strategy;
    std::string errors;

    jvmtiError add_err = ctx->jvmti->AddToSystemClassLoaderSearch(ctx->jar_path);
    if (add_err == JVMTI_ERROR_NONE) {
        attached = true;
        strategy = "AddToSystemClassLoaderSearch";
    } else {
        char detail[96];
        snprintf(detail, sizeof(detail), "AddToSystemClassLoaderSearch err=%d", (int)add_err);
        errors = detail;
    }

    jclass clCls = env->FindClass("java/lang/ClassLoader");
    jmethodID loadClass = (clCls && !has_exception(env))
            ? env->GetMethodID(clCls, "loadClass", "(Ljava/lang/String;)Ljava/lang/Class;") : nullptr;
    if (has_exception(env)) exception_string(env, false);
    if (!loadClass) {
        inject_log_phase(3, "BOOTSTRAP_LOAD", 30,
                         "ClassLoader.loadClass unavailable");
        env->PopLocalFrame(nullptr);
        return 30;
    }

    jclass bootstrapLocal = nullptr;
    if (attached) {
        std::string err;
        bootstrapLocal = load_class_through(env, ctx->game_loader, loadClass, "local.Bootstrap", &err);
        if (!bootstrapLocal) {
            errors += "; direct Bootstrap load failed: " + err;
        }
    }

    if (!bootstrapLocal) {
        jobject urlObj = make_jar_url(env, ctx->jar_path);
        if (!urlObj) {
            errors += "; jar URL creation failed";
        } else {
            jobject tempGlobal = nullptr;
            bootstrapLocal = load_bootstrap_from_temp_loader(env, ctx->game_loader, urlObj,
                                                              &tempGlobal);
            env->DeleteLocalRef(urlObj);
            if (bootstrapLocal && tempGlobal) {
                ctx->bootstrap_loader = tempGlobal;
                strategy = "URLClassLoader(temp)+Bootstrap.addJar";
            } else {
                errors += "; temporary URLClassLoader load failed";
            }
        }
    }

    if (!bootstrapLocal) {
        inject_log_phase(3, "BOOTSTRAP_LOAD", 32,
                         ("local.Bootstrap load failed: " + errors).c_str());
        if (clCls) env->DeleteLocalRef(clCls);
        env->PopLocalFrame(nullptr);
        return 32;
    }

    // Verify class loader ownership: direct path must use the game loader; the
    // fallback path uses a temporary URLClassLoader whose parent is the game loader.
    jclass classCls = env->FindClass("java/lang/Class");
    jmethodID getCL = (classCls && !has_exception(env))
            ? env->GetMethodID(classCls, "getClassLoader", "()Ljava/lang/ClassLoader;") : nullptr;
    jobject bLoader = (getCL && !has_exception(env))
            ? env->CallObjectMethod(bootstrapLocal, getCL) : nullptr;
    if (has_exception(env)) {
        std::string e = exception_string(env, false);
        inject_log_phase(3, "BOOTSTRAP_LOAD", 33,
                         ("Bootstrap loader lookup failed: " + e).c_str());
        if (classCls) env->DeleteLocalRef(classCls);
        if (clCls) env->DeleteLocalRef(clCls);
        env->PopLocalFrame(nullptr);
        return 33;
    }
    bool loader_ok = false;
    if (ctx->bootstrap_loader) {
        loader_ok = bLoader && env->IsSameObject(bLoader, ctx->bootstrap_loader);
    } else {
        loader_ok = bLoader && env->IsSameObject(bLoader, ctx->game_loader);
    }
    if (bLoader) env->DeleteLocalRef(bLoader);
    if (!loader_ok) {
        inject_log_phase(3, "BOOTSTRAP_LOAD", 34, "Bootstrap classloader mismatch");
        if (classCls) env->DeleteLocalRef(classCls);
        if (clCls) env->DeleteLocalRef(clCls);
        env->PopLocalFrame(nullptr);
        return 34;
    }

    ctx->bootstrap_class = (jclass)env->NewGlobalRef(bootstrapLocal);
    if (!ctx->bootstrap_class) {
        inject_log_phase(3, "BOOTSTRAP_LOAD", 35, "NewGlobalRef(Bootstrap) failed");
        if (classCls) env->DeleteLocalRef(classCls);
        if (clCls) env->DeleteLocalRef(clCls);
        env->PopLocalFrame(nullptr);
        return 35;
    }
    if (classCls) env->DeleteLocalRef(classCls);
    if (clCls) env->DeleteLocalRef(clCls);
    strategy_out = strategy;
    env->PopLocalFrame(nullptr);
    return 0;
}

// ── Phase 4 - Confirm JAR visibility via Bootstrap.addJar ────────────────────

static int phase4_add_jar(InjectContext* ctx, const std::string& strategy) {
    JNIEnv* env = ctx->env;
    env->PushLocalFrame(16);

    jmethodID addJar = env->GetStaticMethodID(ctx->bootstrap_class, "addJar",
                                              "(Ljava/lang/ClassLoader;Ljava/lang/String;)V");
    if (!addJar || has_exception(env)) {
        std::string e = has_exception(env) ? exception_string(env, false) : "method id null";
        inject_log_phase(4, "JAR_ATTACH", 40,
                         ("Bootstrap.addJar not found: " + e).c_str());
        env->PopLocalFrame(nullptr);
        return 40;
    }
    jstring jarStr = env->NewStringUTF(ctx->jar_path);
    env->CallStaticVoidMethod(ctx->bootstrap_class, addJar, ctx->game_loader, jarStr);
    if (jarStr) env->DeleteLocalRef(jarStr);
    if (has_exception(env)) {
        std::string e = exception_string(env, false);
        inject_log_phase(4, "JAR_ATTACH", 41,
                         ("Bootstrap.addJar failed: " + e).c_str());
        env->PopLocalFrame(nullptr);
        return 41;
    }
    env->PopLocalFrame(nullptr);
    char detail[320];
    snprintf(detail, sizeof(detail), "confirmed=true strategy=%s", strategy.c_str());
    inject_log_phase(4, "JAR_ATTACH", 0, detail);
    return 0;
}

// ── Phase 5 - Load bridge classes + ABI + RegisterNatives ────────────────────

static int load_game_class(JNIEnv* env, jobject loader, jmethodID loadClass,
                           const char* name, jclass* outGlobal,
                           int failRc, const char* phaseName) {
    std::string err;
    jclass local = load_class_through(env, loader, loadClass, name, &err);
    if (!local) {
        char detail[320];
        snprintf(detail, sizeof(detail), "%s load failed: %s", name, err.c_str());
        inject_log_phase(5, phaseName, failRc, detail);
        return failRc;
    }
    jclass classCls = env->FindClass("java/lang/Class");
    jmethodID getCL = (classCls && !has_exception(env))
            ? env->GetMethodID(classCls, "getClassLoader", "()Ljava/lang/ClassLoader;") : nullptr;
    jobject cl = (getCL && !has_exception(env))
            ? env->CallObjectMethod(local, getCL) : nullptr;
    bool same = cl && env->IsSameObject(cl, loader) && !has_exception(env);
    if (cl) env->DeleteLocalRef(cl);
    if (classCls) env->DeleteLocalRef(classCls);
    if (!same) {
        if (has_exception(env)) exception_string(env, false);
        char detail[256];
        snprintf(detail, sizeof(detail), "%s loaded by wrong loader", name);
        env->DeleteLocalRef(local);
        inject_log_phase(5, phaseName, failRc + 1, detail);
        return failRc + 1;
    }
    if (outGlobal) {
        *outGlobal = (jclass)env->NewGlobalRef(local);
        if (!*outGlobal) {
            env->DeleteLocalRef(local);
            inject_log_phase(5, phaseName, failRc + 2, "NewGlobalRef failed");
            return failRc + 2;
        }
    }
    env->DeleteLocalRef(local);
    return 0;
}

static int phase5_load_classes(InjectContext* ctx) {
    JNIEnv* env = ctx->env;
    env->PushLocalFrame(32);

    jclass clCls = env->FindClass("java/lang/ClassLoader");
    jmethodID loadClass = (clCls && !has_exception(env))
            ? env->GetMethodID(clCls, "loadClass", "(Ljava/lang/String;)Ljava/lang/Class;") : nullptr;
    if (has_exception(env)) exception_string(env, false);
    if (!loadClass) {
        inject_log_phase(5, "CLASS_LOAD", 50, "ClassLoader.loadClass missing");
        if (clCls) env->DeleteLocalRef(clCls);
        env->PopLocalFrame(nullptr);
        return 50;
    }

    int rc = load_game_class(env, ctx->game_loader, loadClass, "local.Dispatch",
                             &ctx->dispatch_class, 50, "CLASS_LOAD");
    if (rc) { env->DeleteLocalRef(clCls); env->PopLocalFrame(nullptr); return rc; }

    jmethodID abi = env->GetStaticMethodID(ctx->dispatch_class, "abi", "()I");
    int version = 0;
    if (abi && !has_exception(env)) {
        version = env->CallStaticIntMethod(ctx->dispatch_class, abi);
    }
    if (has_exception(env) || version != 5) {
        std::string e = has_exception(env) ? exception_string(env, false) : "value";
        char detail[200];
        snprintf(detail, sizeof(detail), "Dispatch.abi expected=5 got=%d err=%s",
                 version, e.c_str());
        inject_log_phase(5, "CLASS_LOAD", 51, detail);
        env->DeleteLocalRef(clCls);
        env->PopLocalFrame(nullptr);
        return 51;
    }

    rc = load_game_class(env, ctx->game_loader, loadClass, "local.ClassTransformer",
                         &ctx->transformer_class, 52, "CLASS_LOAD");
    if (rc) { env->DeleteLocalRef(clCls); env->PopLocalFrame(nullptr); return rc; }

    rc = load_game_class(env, ctx->game_loader, loadClass, "local.Bridge",
                         nullptr, 54, "CLASS_LOAD");
    if (rc) { env->DeleteLocalRef(clCls); env->PopLocalFrame(nullptr); return rc; }

    int reg = register_natives(env, ctx->dispatch_class);
    if (has_exception(env)) {
        std::string e = exception_string(env, false);
        char detail[240];
        snprintf(detail, sizeof(detail), "RegisterNatives threw: %s", e.c_str());
        inject_log_phase(5, "CLASS_LOAD", 56, detail);
        env->DeleteLocalRef(clCls);
        env->PopLocalFrame(nullptr);
        return 56;
    }
    if (reg != 0) {
        char detail[160];
        snprintf(detail, sizeof(detail), "RegisterNatives returned rc=%d", reg);
        inject_log_phase(5, "CLASS_LOAD", 55, detail);
        env->DeleteLocalRef(clCls);
        env->PopLocalFrame(nullptr);
        return 55;
    }

    std::string cls = loader_class_name(env, ctx->game_loader);
    char detail[320];
    snprintf(detail, sizeof(detail),
             "classes=Dispatch,ClassTransformer,Bridge loader=%s abi=5 natives=registered",
             cls.c_str());
    env->DeleteLocalRef(clCls);
    env->PopLocalFrame(nullptr);
    inject_log_phase(5, "CLASS_LOAD", 0, detail);
    return 0;
}

// ── Phase 6 - Retransform Window.updateDisplay via JVMTI ─────────────────────

static int phase6_transform_window(InjectContext* ctx) {
    JNIEnv*   env   = ctx->env;
    jvmtiEnv* jvmti = ctx->jvmti;
    env->PushLocalFrame(24);

    g_transformer = ctx->transformer_class;
    g_transform = env->GetStaticMethodID(g_transformer, "transformWindow", "([B)[B");
    if (!g_transform || has_exception(env)) {
        std::string e = has_exception(env) ? exception_string(env, false) : "null";
        g_transformer = nullptr;
        g_transform = nullptr;
        inject_log_phase(6, "WINDOW_TRANSFORM", 60,
                         ("ClassTransformer.transformWindow not found: " + e).c_str());
        env->PopLocalFrame(nullptr);
        return 60;
    }

    jclass windowClass = nullptr;
    for (int attempt = 0; attempt < 20 && !windowClass; ++attempt) {
        windowClass = find_loaded_class(env, jvmti, "Lcom/mojang/blaze3d/platform/Window;");
        if (!windowClass) windowClass = find_loaded_class(env, jvmti, "Lfyk;");
        if (!windowClass) windowClass = find_loaded_class(env, jvmti, "Lnet/minecraft/class_1041;");
        if (!windowClass) std::this_thread::sleep_for(std::chrono::milliseconds(250));
    }
    if (!windowClass) {
        g_transformer = nullptr;
        g_transform = nullptr;
        inject_log_phase(6, "WINDOW_TRANSFORM", 63,
                         "Window class not loaded (named/obfuscated not found)");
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
        env->DeleteLocalRef(windowClass);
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
        env->DeleteLocalRef(windowClass);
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
        char detail[320];
        snprintf(detail, sizeof(detail), "RetransformClasses jvmti_err=%d class=%s hook_rc=%d hook=%s",
                 (int)err, internal.c_str(), g_hook_rc, g_hook_detail);
        inject_log_phase(6, "WINDOW_TRANSFORM", 64, detail);
        env->PopLocalFrame(nullptr);
        return 64;
    }
    if (!g_hook_applied) {
        char detail[320];
        snprintf(detail, sizeof(detail), "hook not applied hook_rc=%d hook_detail=%s class=%s",
                 g_hook_rc, g_hook_detail, internal.c_str());
        inject_log_phase(6, "WINDOW_TRANSFORM", 65, detail);
        env->PopLocalFrame(nullptr);
        return 65;
    }

    env->PopLocalFrame(nullptr);
    char detail[320];
    snprintf(detail, sizeof(detail), "class=%s hook=%s", internal.c_str(), g_hook_detail);
    inject_log_phase(6, "WINDOW_TRANSFORM", 0, detail);
    return 0;
}

// ── Phase 7 - Activate runtime (Manager + Dispatch.active) ───────────────────

static int phase7_activate(InjectContext* ctx) {
    JNIEnv* env = ctx->env;
    int native_rc = activate_runtime(env, ctx->dispatch_class);
    if (has_exception(env)) {
        std::string e = exception_string(env, false);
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

// ── Phase 8 - Bootstrap.start(loader) ────────────────────────────────────────

static int phase8_bootstrap(InjectContext* ctx) {
    JNIEnv* env = ctx->env;
    env->PushLocalFrame(16);

    jmethodID start = env->GetStaticMethodID(ctx->bootstrap_class, "start",
                                             "(Ljava/lang/ClassLoader;)I");
    if (!start || has_exception(env)) {
        std::string e = has_exception(env) ? exception_string(env, false) : "null";
        inject_log_phase(8, "BOOTSTRAP_START", 80,
                         ("Bootstrap.start not found: " + e).c_str());
        env->PopLocalFrame(nullptr);
        return 80;
    }
    jint start_rc = env->CallStaticIntMethod(ctx->bootstrap_class, start, ctx->game_loader);
    if (has_exception(env)) {
        std::string e = exception_string(env, false);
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
                     "bridge armed=1 via=Window.updateDisplay hook");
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
    if ((rc = phase2_find_loader(&ctx))) goto cleanup;

    if ((rc = phase3_load_bootstrap(&ctx, attach_strategy))) goto cleanup;
    {
        char p3detail[360];
        snprintf(p3detail, sizeof(p3detail),
                 "class=local.Bootstrap loader=game attach=%s",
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
        std::string e = exception_string(ctx.env, false);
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
