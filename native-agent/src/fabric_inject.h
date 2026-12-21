#pragma once
#include <jni.h>
#include <jvmti.h>
#include <windows.h>

struct InjectContext {
    JavaVM*    vm;
    JNIEnv*    env;
    jvmtiEnv*  jvmti;
    HMODULE    dll;
    jobject    knot_loader;       // global ref: KnotClassLoader instance
    jclass     dispatch_class;    // global ref: local.Dispatch
    jclass     transformer_class; // global ref: local.ClassTransformer
    char       jar_path[MAX_PATH];
};

// Full injection pipeline — called from a worker thread.
// Returns 0 on success; positive error code on failure.
// Logs every step to %LOCALAPPDATA%\LocalClient\runtime.log
int inject_run(HMODULE dll_handle);

// Log helper (also used by dllmain.cpp)
void inject_log(int code, const char* message);

// Defined in dllmain.cpp: registers native methods, creates Manager,
// sets running=true and Dispatch.active=true. Thread-safe (takes gate lock).
int activate_runtime(JNIEnv* env, jclass dispatch_class);
