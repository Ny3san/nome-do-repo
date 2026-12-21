#pragma once
#include <jni.h>
#include <jvmti.h>
#include <windows.h>

struct InjectContext {
    JavaVM*    vm = nullptr;
    JNIEnv*    env = nullptr;
    jvmtiEnv*  jvmti = nullptr;
    HMODULE    dll = nullptr;
    jobject    game_loader = nullptr;       // global ref: ClassLoader that loaded Minecraft/Window
    jobject    bootstrap_loader = nullptr;  // global ref: only set when a temp URLClassLoader loaded Bootstrap
    jclass     bootstrap_class = nullptr;   // global ref: local.Bootstrap
    jclass     dispatch_class = nullptr;    // global ref: local.Dispatch
    jclass     transformer_class = nullptr; // global ref: local.ClassTransformer
    bool       attached_thread = false;
    char       jar_path[MAX_PATH] = {0};
};

// Full injection pipeline - called from a worker thread.
// Returns 0 on success; positive error code on failure.
// Logs every step to %LOCALAPPDATA%\LocalClient\runtime.log
int inject_run(HMODULE dll_handle);

// Structured logging helpers (also used by dllmain.cpp)
void inject_log(int code, const char* message);
void inject_log_phase(int phase_num, const char* phase_name, int rc, const char* detail);
void inject_log_event(const char* phase_name, int rc, const char* detail);

// Defined in dllmain.cpp: registers native methods and validates Dispatch ABI.
int register_natives(JNIEnv* env, jclass dispatch_class);

// Defined in dllmain.cpp: creates Manager, sets running=true and Dispatch.active=true.
int activate_runtime(JNIEnv* env, jclass dispatch_class);
