#include <jni.h>
#include <jvmti.h>
#include <cstring>
#include <mutex>
#include <atomic>
#include <windows.h>
#include <cstdio>
#include "core.hpp"
#include "fabric_inject.h"

static Runtime state;
static std::unique_ptr<modules::Manager> manager;
static bool running;
static std::mutex gate;
static jfieldID active;
static std::atomic<int> entry_path{0}; // 0=none, 1=agent, 2=inject

static int report(int code, const char* message) {
    inject_log(code, message);
    return code;
}

static void JNICALL input(JNIEnv*, jclass, jint code) {
    std::lock_guard<std::mutex> lock(gate);
    if (running) sendInput(code);
}

static jint JNICALL tick(JNIEnv*, jclass, jboolean world, jint fps, jlong generation,
                         jboolean focus, jboolean paused, jboolean screen, jint flags) {
    std::lock_guard<std::mutex> lock(gate);
    if (running) profileTick(state, false);
    return running ? state.tick(world, fps, generation, focus, paused, screen, flags) : 0;
}

// [ esp mask, range, colour chest, hopper, shulker, spawner ]
static jintArray JNICALL overlay(JNIEnv* e, jclass) {
    std::lock_guard<std::mutex> lock(gate);
    jint data[6] = {0, 0, 0, 0, 0, 0};
    if (running) {
        data[0] = (jint)state.output.esp;
        data[1] = (jint)state.output.espRange;
        for (int k = 0; k < 4; ++k) data[2 + k] = (jint)state.output.espColor[k];
    }
    jintArray array = e->NewIntArray(6);
    if (array) {
        e->SetIntArrayRegion(array, 0, 6, data);
        if (e->ExceptionCheck()) e->ExceptionClear();
    }
    return array;
}

static jboolean JNICALL frame(JNIEnv*, jclass, jint w, jint h, jdouble x, jdouble y,
                              jboolean down, jboolean open) {
    std::lock_guard<std::mutex> lock(gate);
    return (running && draw(state, w, h, x, y, down, open)) ? JNI_TRUE : JNI_FALSE;
}

static jboolean JNICALL dispatch_uiReady(JNIEnv*, jclass) {
    std::lock_guard<std::mutex> lock(gate);
    return (running && ui_ready()) ? JNI_TRUE : JNI_FALSE;
}

static void JNICALL stop(JNIEnv* e, jclass c) {
    std::lock_guard<std::mutex> lock(gate);
    if (!running) return;
    if (active && e) {
        e->SetStaticBooleanField(c, active, JNI_FALSE);
        if (e->ExceptionCheck()) {
            e->ExceptionDescribe();
            e->ExceptionClear();
        }
    }
    profileTick(state, true);
    if (manager) {
        manager->shutdown();
        manager.reset();
    }
    cleanup();
    state = {};
    running = false;
    report(0, "Stopped, resident");
}

int register_natives(JNIEnv* e, jclass dispatch) {
    std::lock_guard<std::mutex> lock(gate);
    if (!e || !dispatch) return report(60, "RegisterNatives invalid arguments");
    active = e->GetStaticFieldID(dispatch, "active", "Z");
    if (!active || e->ExceptionCheck()) {
        if (e->ExceptionCheck()) { e->ExceptionDescribe(); e->ExceptionClear(); }
        return report(61, "Dispatch.active field missing");
    }
    JNINativeMethod methods[] = {
        {(char*)"input",   (char*)"(I)V",          (void*)input},
        {(char*)"tick",    (char*)"(ZIJZZZI)I",    (void*)tick},
        {(char*)"frame",   (char*)"(IIDDZZ)Z",     (void*)frame},
        {(char*)"stop",    (char*)"()V",           (void*)stop},
        {(char*)"overlay", (char*)"()[I",          (void*)overlay},
        {(char*)"uiReady", (char*)"()Z",           (void*)dispatch_uiReady}
    };
    if (e->RegisterNatives(dispatch, methods, 6) != 0) {
        if (e->ExceptionCheck()) { e->ExceptionDescribe(); e->ExceptionClear(); }
        return report(62, "RegisterNatives failed (signature mismatch)");
    }
    return report(0, "RegisterNatives OK count=6");
}

int activate_runtime(JNIEnv* e, jclass dispatch) {
    std::lock_guard<std::mutex> lock(gate);
    if (running) return report(2, "Already active");
    if (!e || !dispatch) return report(3, "Invalid activate arguments");
    jmethodID abi = e->GetStaticMethodID(dispatch, "abi", "()I");
    int version = 0;
    if (abi && !e->ExceptionCheck()) version = e->CallStaticIntMethod(dispatch, abi);
    if (e->ExceptionCheck()) { e->ExceptionDescribe(); e->ExceptionClear(); }
    if (version != 5) return report(5, "Dispatch ABI mismatch (expected 5)");
    if (!active) {
        active = e->GetStaticFieldID(dispatch, "active", "Z");
        if (!active || e->ExceptionCheck()) {
            if (e->ExceptionCheck()) { e->ExceptionDescribe(); e->ExceptionClear(); }
            return report(6, "Dispatch.active field missing");
        }
    }
    try {
        manager = std::make_unique<modules::Manager>();
        modules::registerModules(*manager);
        state.manager = manager.get();
    } catch (...) {
        manager.reset();
        return report(7, "Invalid module catalog");
    }
    running = true;
    e->SetStaticBooleanField(dispatch, active, JNI_TRUE);
    if (e->ExceptionCheck()) {
        e->ExceptionDescribe();
        e->ExceptionClear();
        manager->shutdown();
        manager.reset();
        state = {};
        running = false;
        return report(8, "Failed to set Dispatch.active=true");
    }
    return report(0, "Running ABI 5 running=1 active=1");
}

extern "C" JNIEXPORT jint JNICALL Agent_OnAttach(JavaVM* vm, char* opts, void*) {
    entry_path.store(1);
    if (!opts || strcmp(opts, "abi=5")) return report(1, "Invalid ABI option");
    { std::lock_guard<std::mutex> lock(gate); if (running) return report(2, "Already active"); }
    JNIEnv* e = nullptr;
    jvmtiEnv* ti = nullptr;
    if (vm->GetEnv((void**)&e, JNI_VERSION_1_8) || vm->GetEnv((void**)&ti, JVMTI_VERSION_1_2))
        return report(3, "Missing JNI or JVMTI");
    jint count = 0;
    jclass* list = nullptr;
    jclass bridge = nullptr;
    int matches = 0;
    if (!ti->GetLoadedClasses(&count, &list)) {
        for (int i = 0; i < count; ++i) {
            char* sig = nullptr;
            if (!ti->GetClassSignature(list[i], &sig, nullptr)) {
                if (!strcmp(sig, "Llocal/Dispatch;")) {
                    if (!bridge) bridge = (jclass)e->NewLocalRef(list[i]);
                    ++matches;
                }
                ti->Deallocate((unsigned char*)sig);
            }
            e->DeleteLocalRef(list[i]);
        }
        ti->Deallocate((unsigned char*)list);
    }
    ti->DisposeEnvironment();
    if (matches != 1 || !bridge) return report(4, "Expected exactly one Dispatch");
    int reg = register_natives(e, bridge);
    if (reg != 0) {
        e->DeleteLocalRef(bridge);
        return reg;
    }
    int rc = activate_runtime(e, bridge);
    e->DeleteLocalRef(bridge);
    return rc;
}

static DWORD WINAPI inject_thread(LPVOID param) {
    Sleep(500);
    if (entry_path.load() == 0) {
        entry_path.store(2);
        inject_run((HMODULE)param);
    }
    return 0;
}

extern "C" BOOL APIENTRY DllMain(HMODULE dll, DWORD reason, LPVOID) {
    if (reason == DLL_PROCESS_ATTACH) {
        DisableThreadLibraryCalls(dll);
        CreateThread(nullptr, 0, inject_thread, dll, 0, nullptr);
    }
    return TRUE;
}
