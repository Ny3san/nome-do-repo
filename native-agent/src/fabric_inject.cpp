// fabric_inject.cpp — Full DLL injection pipeline for loading fabric-bridge JAR at runtime.
// Discovers KnotClassLoader, attaches JAR, transforms Window bytecode via JVMTI,
// registers native methods, and invokes Bootstrap to register event callbacks.

#include "fabric_inject.h"
#include <cstdio>
#include <cstring>
#include <thread>
#include <chrono>

extern int activate_runtime(JNIEnv* env, jclass dispatch);

// ── Logging ──────────────────────────────────────────────────────────────────

void inject_log(int code, const char* message) {
    wchar_t path[MAX_PATH];
    auto n = GetEnvironmentVariableW(L"LOCALAPPDATA", path, MAX_PATH);
    if (!n || n >= MAX_PATH - 32) return;
    wcscat(path, L"\\LocalClient");
    CreateDirectoryW(path, nullptr);
    wcscat(path, L"\\runtime.log");
    if (auto f = _wfopen(path, L"a+")) {
        fseek(f, 0, SEEK_END);
        if (ftell(f) > 65536) f = _wfreopen(path, L"w", f);
        if (f) { fprintf(f, "%llu INJECT %d %s\n", GetTickCount64(), code, message); fclose(f); }
    }
}

static int fail(int code, const char* msg) { inject_log(code, msg); return code; }
static void ok(const char* msg) { inject_log(0, msg); }

// ── ClassFileLoadHook — delegates bytecode transformation to Java ────────────

static jclass     g_transformer = nullptr;
static jmethodID  g_transform   = nullptr;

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
    if (!name || strcmp(name, "com/mojang/blaze3d/platform/Window") != 0) return;
    if (!g_transformer || !g_transform) return;

    ok("ClassFileLoadHook: transforming Window");

    jbyteArray input = env->NewByteArray(class_data_len);
    if (!input) return;
    env->SetByteArrayRegion(input, 0, class_data_len, (const jbyte*)class_data);

    auto output = (jbyteArray)env->CallStaticObjectMethod(g_transformer, g_transform, input);
    if (env->ExceptionCheck()) {
        inject_log(90, "ClassTransformer threw exception");
        env->ExceptionDescribe();
        env->ExceptionClear();
        return;
    }
    if (!output) { inject_log(91, "ClassTransformer returned null"); return; }

    jint len = env->GetArrayLength(output);
    unsigned char* buf = nullptr;
    if (jvmti->Allocate(len, &buf) == JVMTI_ERROR_NONE) {
        env->GetByteArrayRegion(output, 0, len, (jbyte*)buf);
        *new_class_data     = buf;
        *new_class_data_len = len;
        ok("Window bytecode transformed");
    }
}

// ── Phase 1 — JVM discovery + JVMTI capabilities ────────────────────────────

static int phase1_jvm(InjectContext* ctx) {
    ok("Phase 1: JVM discovery");

    JavaVM* vms[1];
    jsize count = 0;
    for (int i = 0; i < 20; ++i) {
        if (JNI_GetCreatedJavaVMs(vms, 1, &count) == JNI_OK && count > 0) break;
        std::this_thread::sleep_for(std::chrono::milliseconds(500));
    }
    if (count == 0) return fail(10, "No JVM found after 10 s");
    ctx->vm = vms[0];

    JNIEnv* env = nullptr;
    jint rc = ctx->vm->GetEnv((void**)&env, JNI_VERSION_1_8);
    if (rc == JNI_EDETACHED) {
        JavaVMAttachArgs args{JNI_VERSION_1_8, (char*)"inject-worker", nullptr};
        if (ctx->vm->AttachCurrentThread((void**)&env, &args) != JNI_OK)
            return fail(11, "AttachCurrentThread failed");
    } else if (rc != JNI_OK) {
        return fail(12, "GetEnv failed");
    }
    ctx->env = env;

    jvmtiEnv* jvmti = nullptr;
    if (ctx->vm->GetEnv((void**)&jvmti, JVMTI_VERSION_1_2) != JNI_OK)
        return fail(13, "JVMTI 1.2 not available");
    ctx->jvmti = jvmti;

    jvmtiCapabilities caps{};
    caps.can_retransform_classes           = 1;
    caps.can_generate_all_class_hook_events = 1;
    if (jvmti->AddCapabilities(&caps) != JVMTI_ERROR_NONE)
        return fail(14, "AddCapabilities failed");

    ok("Phase 1 OK");
    return 0;
}

// ── Phase 2 — Find KnotClassLoader instance ──────────────────────────────────

static int phase2_find_knot(InjectContext* ctx) {
    ok("Phase 2: find KnotClassLoader");

    JNIEnv*   env   = ctx->env;
    jvmtiEnv* jvmti = ctx->jvmti;

    for (int attempt = 0; attempt < 60; ++attempt) {
        jint    count   = 0;
        jclass* classes = nullptr;
        if (jvmti->GetLoadedClasses(&count, &classes) != JVMTI_ERROR_NONE) {
            std::this_thread::sleep_for(std::chrono::milliseconds(500));
            continue;
        }

        jclass knot_cls   = nullptr;
        jclass fabric_cls = nullptr;

        for (jint i = 0; i < count; ++i) {
            char* sig = nullptr;
            if (jvmti->GetClassSignature(classes[i], &sig, nullptr) == JVMTI_ERROR_NONE) {
                if (strcmp(sig, "Lnet/fabricmc/loader/impl/launch/knot/KnotClassLoader;") == 0)
                    knot_cls = (jclass)env->NewLocalRef(classes[i]);
                else if (!fabric_cls &&
                         strcmp(sig, "Lnet/fabricmc/loader/impl/FabricLoaderImpl;") == 0)
                    fabric_cls = (jclass)env->NewLocalRef(classes[i]);
                jvmti->Deallocate((unsigned char*)sig);
            }
            env->DeleteLocalRef(classes[i]);
        }
        jvmti->Deallocate((unsigned char*)classes);

        // Strategy A: get FabricLoaderImpl's classloader
        if (knot_cls && fabric_cls) {
            jclass    clsClass = env->FindClass("java/lang/Class");
            jmethodID getCL    = env->GetMethodID(clsClass, "getClassLoader",
                                                  "()Ljava/lang/ClassLoader;");
            jobject loader = env->CallObjectMethod(fabric_cls, getCL);
            if (loader && env->IsInstanceOf(loader, knot_cls)) {
                ctx->knot_loader = env->NewGlobalRef(loader);
                ok("KnotClassLoader found via FabricLoaderImpl");
            }
            if (loader) env->DeleteLocalRef(loader);
            env->DeleteLocalRef(clsClass);
        }

        // Strategy B: thread context classloader
        if (!ctx->knot_loader && knot_cls) {
            jthread* threads      = nullptr;
            jint     thread_count = 0;
            if (jvmti->GetAllThreads(&thread_count, &threads) == JVMTI_ERROR_NONE) {
                jclass    thrCls  = env->FindClass("java/lang/Thread");
                jmethodID getCtx = env->GetMethodID(thrCls, "getContextClassLoader",
                                                    "()Ljava/lang/ClassLoader;");
                for (jint t = 0; t < thread_count && !ctx->knot_loader; ++t) {
                    jobject cl = env->CallObjectMethod(threads[t], getCtx);
                    if (env->ExceptionCheck()) env->ExceptionClear();
                    else if (cl && env->IsInstanceOf(cl, knot_cls)) {
                        ctx->knot_loader = env->NewGlobalRef(cl);
                        ok("KnotClassLoader found via thread context");
                    }
                    if (cl) env->DeleteLocalRef(cl);
                    env->DeleteLocalRef(threads[t]);
                }
                jvmti->Deallocate((unsigned char*)threads);
                env->DeleteLocalRef(thrCls);
            }
        }

        if (knot_cls)   env->DeleteLocalRef(knot_cls);
        if (fabric_cls) env->DeleteLocalRef(fabric_cls);

        if (ctx->knot_loader) { ok("Phase 2 OK"); return 0; }
        std::this_thread::sleep_for(std::chrono::milliseconds(500));
    }

    return fail(20, "KnotClassLoader not found after 30 s");
}

// ── Phase 3 — Create temp URLClassLoader and load Bootstrap ──────────────────

static jclass phase3_load_bootstrap(InjectContext* ctx) {
    ok("Phase 3: load Bootstrap");
    JNIEnv* env = ctx->env;

    // Build file:/// URL
    char url_buf[MAX_PATH + 16];
    snprintf(url_buf, sizeof(url_buf), "file:///%s", ctx->jar_path);
    for (char* p = url_buf; *p; ++p) if (*p == '\\') *p = '/';

    jclass    urlCls  = env->FindClass("java/net/URL");
    jmethodID urlInit = env->GetMethodID(urlCls, "<init>", "(Ljava/lang/String;)V");
    jstring   urlStr  = env->NewStringUTF(url_buf);
    jobject   jarUrl  = env->NewObject(urlCls, urlInit, urlStr);
    if (env->ExceptionCheck()) {
        env->ExceptionDescribe(); env->ExceptionClear();
        return nullptr;
    }

    jobjectArray urls = env->NewObjectArray(1, urlCls, jarUrl);

    jclass    uclCls  = env->FindClass("java/net/URLClassLoader");
    jmethodID uclInit = env->GetMethodID(uclCls, "<init>",
                                         "([Ljava/net/URL;Ljava/lang/ClassLoader;)V");
    jobject tempCL = env->NewObject(uclCls, uclInit, urls, ctx->knot_loader);
    if (env->ExceptionCheck() || !tempCL) {
        env->ExceptionDescribe(); env->ExceptionClear();
        return nullptr;
    }

    jmethodID loadClass = env->GetMethodID(uclCls, "loadClass",
                                           "(Ljava/lang/String;)Ljava/lang/Class;");
    jstring name = env->NewStringUTF("local.Bootstrap");
    auto cls = (jclass)env->CallObjectMethod(tempCL, loadClass, name);
    if (env->ExceptionCheck() || !cls) {
        env->ExceptionDescribe(); env->ExceptionClear();
        return nullptr;
    }

    ok("Phase 3 OK: Bootstrap loaded from temp URLClassLoader");
    return cls;
}

// ── Phase 4 — Add JAR to KnotClassLoader via Bootstrap.addJar ────────────────

static int phase4_add_jar(InjectContext* ctx, jclass bootstrapClass) {
    ok("Phase 4: add JAR to KnotClassLoader");
    JNIEnv* env = ctx->env;

    jmethodID addJar = env->GetStaticMethodID(bootstrapClass, "addJar",
                                              "(Ljava/lang/ClassLoader;Ljava/lang/String;)V");
    if (!addJar) { env->ExceptionClear(); return fail(40, "Bootstrap.addJar not found"); }

    jstring jarStr = env->NewStringUTF(ctx->jar_path);
    env->CallStaticVoidMethod(bootstrapClass, addJar, ctx->knot_loader, jarStr);
    if (env->ExceptionCheck()) {
        env->ExceptionDescribe(); env->ExceptionClear();
        return fail(41, "Bootstrap.addJar failed");
    }
    ok("Phase 4 OK");
    return 0;
}

// ── Phase 5 — Load Dispatch + ClassTransformer from KnotClassLoader ──────────

static int phase5_load_classes(InjectContext* ctx) {
    ok("Phase 5: load classes from KnotClassLoader");
    JNIEnv* env = ctx->env;

    jclass    clCls     = env->FindClass("java/lang/ClassLoader");
    jmethodID loadClass = env->GetMethodID(clCls, "loadClass",
                                           "(Ljava/lang/String;)Ljava/lang/Class;");

    // Dispatch
    jstring dName = env->NewStringUTF("local.Dispatch");
    auto dispatch = (jclass)env->CallObjectMethod(ctx->knot_loader, loadClass, dName);
    if (env->ExceptionCheck() || !dispatch) {
        env->ExceptionDescribe(); env->ExceptionClear();
        return fail(50, "local.Dispatch not found on KnotClassLoader");
    }
    ctx->dispatch_class = (jclass)env->NewGlobalRef(dispatch);
    env->DeleteLocalRef(dispatch);

    // ABI check
    jmethodID abi = env->GetStaticMethodID(ctx->dispatch_class, "abi", "()I");
    int ver = abi ? env->CallStaticIntMethod(ctx->dispatch_class, abi) : 0;
    if (env->ExceptionCheck() || ver != 5) {
        env->ExceptionClear();
        return fail(51, "Dispatch ABI mismatch (expected 5)");
    }

    // ClassTransformer
    jstring tName = env->NewStringUTF("local.ClassTransformer");
    auto transformer = (jclass)env->CallObjectMethod(ctx->knot_loader, loadClass, tName);
    if (env->ExceptionCheck() || !transformer) {
        env->ExceptionDescribe(); env->ExceptionClear();
        return fail(52, "local.ClassTransformer not found");
    }
    ctx->transformer_class = (jclass)env->NewGlobalRef(transformer);
    env->DeleteLocalRef(transformer);

    ok("Phase 5 OK");
    return 0;
}

// ── Phase 6 — Transform Window via JVMTI RetransformClasses ──────────────────

static int phase6_transform_window(InjectContext* ctx) {
    ok("Phase 6: transform Window.updateDisplay");
    JNIEnv*   env   = ctx->env;
    jvmtiEnv* jvmti = ctx->jvmti;

    g_transformer = ctx->transformer_class;
    g_transform   = env->GetStaticMethodID(g_transformer, "transformWindow", "([B)[B");
    if (!g_transform) {
        env->ExceptionClear();
        g_transformer = nullptr;
        return fail(60, "ClassTransformer.transformWindow([B)[B not found");
    }

    jvmtiEventCallbacks cbs{};
    cbs.ClassFileLoadHook = classFileLoadHook;
    if (jvmti->SetEventCallbacks(&cbs, sizeof(cbs)) != JVMTI_ERROR_NONE)
        return fail(61, "SetEventCallbacks failed");
    if (jvmti->SetEventNotificationMode(JVMTI_ENABLE,
            JVMTI_EVENT_CLASS_FILE_LOAD_HOOK, nullptr) != JVMTI_ERROR_NONE)
        return fail(62, "EnableEvent CLASS_FILE_LOAD_HOOK failed");

    // Find Window jclass via GetLoadedClasses
    jclass windowClass = nullptr;
    {
        jint    cnt = 0;
        jclass* cls = nullptr;
        if (jvmti->GetLoadedClasses(&cnt, &cls) == JVMTI_ERROR_NONE) {
            for (jint i = 0; i < cnt; ++i) {
                char* sig = nullptr;
                if (jvmti->GetClassSignature(cls[i], &sig, nullptr) == JVMTI_ERROR_NONE) {
                    if (strcmp(sig, "Lcom/mojang/blaze3d/platform/Window;") == 0)
                        windowClass = (jclass)env->NewLocalRef(cls[i]);
                    jvmti->Deallocate((unsigned char*)sig);
                }
                env->DeleteLocalRef(cls[i]);
            }
            jvmti->Deallocate((unsigned char*)cls);
        }
    }

    if (!windowClass) {
        jvmti->SetEventNotificationMode(JVMTI_DISABLE,
            JVMTI_EVENT_CLASS_FILE_LOAD_HOOK, nullptr);
        g_transformer = nullptr;
        g_transform   = nullptr;
        return fail(63, "Window class not loaded");
    }

    jvmtiError err = jvmti->RetransformClasses(1, &windowClass);
    env->DeleteLocalRef(windowClass);

    jvmti->SetEventNotificationMode(JVMTI_DISABLE,
        JVMTI_EVENT_CLASS_FILE_LOAD_HOOK, nullptr);
    g_transformer = nullptr;
    g_transform   = nullptr;

    if (err != JVMTI_ERROR_NONE) {
        char buf[64];
        snprintf(buf, sizeof(buf), "RetransformClasses error %d", (int)err);
        return fail(64, buf);
    }
    ok("Phase 6 OK");
    return 0;
}

// ── Phase 7 — Activate runtime (register natives, create Manager) ────────────

static int phase7_activate(InjectContext* ctx) {
    ok("Phase 7: activate runtime");
    int rc = activate_runtime(ctx->env, ctx->dispatch_class);
    if (rc != 0) {
        char buf[64];
        snprintf(buf, sizeof(buf), "activate_runtime returned %d", rc);
        return fail(70, buf);
    }
    ok("Phase 7 OK");
    return 0;
}

// ── Phase 8 — Bootstrap event callbacks + auto-open menu ─────────────────────

static int phase8_bootstrap(InjectContext* ctx, jclass bootstrapClass) {
    ok("Phase 8: Bootstrap.start()");
    JNIEnv* env = ctx->env;

    // Set client.preview so menu auto-opens on first tick
    jclass    sysCls = env->FindClass("java/lang/System");
    jmethodID setProp = env->GetStaticMethodID(sysCls, "setProperty",
        "(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;");
    env->CallStaticObjectMethod(sysCls, setProp,
        env->NewStringUTF("client.preview"), env->NewStringUTF("true"));

    jmethodID start = env->GetStaticMethodID(bootstrapClass, "start",
                                             "(Ljava/lang/ClassLoader;)V");
    if (start) {
        env->CallStaticVoidMethod(bootstrapClass, start, ctx->knot_loader);
    } else {
        env->ExceptionClear();
        start = env->GetStaticMethodID(bootstrapClass, "start", "()V");
        if (start) env->CallStaticVoidMethod(bootstrapClass, start);
    }

    if (env->ExceptionCheck()) {
        inject_log(80, "Bootstrap.start() threw (non-fatal)");
        env->ExceptionDescribe();
        env->ExceptionClear();
    }
    ok("Phase 8 OK");
    return 0;
}

// ── Main entry point ─────────────────────────────────────────────────────────

int inject_run(HMODULE dll_handle) {
    ok("=== inject_run START ===");

    InjectContext ctx{};
    ctx.dll = dll_handle;

    // JAR path: same directory as DLL
    char dll_path[MAX_PATH];
    if (!GetModuleFileNameA(dll_handle, dll_path, MAX_PATH))
        return fail(1, "GetModuleFileNameA failed");
    char* sep = strrchr(dll_path, '\\');
    if (!sep) return fail(2, "Invalid DLL path");
    *(sep + 1) = '\0';
    snprintf(ctx.jar_path, MAX_PATH, "%sfabric-bridge-1.0.jar", dll_path);

    char msg[MAX_PATH + 32];
    snprintf(msg, sizeof(msg), "JAR: %s", ctx.jar_path);
    ok(msg);

    if (GetFileAttributesA(ctx.jar_path) == INVALID_FILE_ATTRIBUTES)
        return fail(3, "fabric-bridge-1.0.jar not found next to DLL");

    int rc;
    if ((rc = phase1_jvm(&ctx)))            return rc;
    if ((rc = phase2_find_knot(&ctx)))      return rc;

    jclass bootstrap = phase3_load_bootstrap(&ctx);
    if (!bootstrap) return fail(30, "Failed to load Bootstrap");

    if ((rc = phase4_add_jar(&ctx, bootstrap)))          return rc;
    if ((rc = phase5_load_classes(&ctx)))                 return rc;
    if ((rc = phase6_transform_window(&ctx)))             return rc;
    if ((rc = phase7_activate(&ctx)))                     return rc;
    if ((rc = phase8_bootstrap(&ctx, bootstrap)))         return rc;

    ok("=== inject_run COMPLETE ===");
    return 0;
}
