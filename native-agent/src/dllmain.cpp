#include <jni.h>
#include <jvmti.h>
#include <cstring>
#include <mutex>
#include <atomic>
#include <windows.h>
#include <GL/gl.h>
#include <cstdio>
#include "core.hpp"
#include "fabric_inject.h"

static Runtime state;
static std::unique_ptr<modules::Manager> manager;
static bool running;
static std::mutex gate;
static jfieldID active;
static std::atomic<int> entry_path{0}; // 0=none, 1=agent, 2=inject

// Per-frame overlay state owned by the native present() entry point.
static HWND  g_hwnd = nullptr;
static bool  g_hook_seen = false;
static bool  g_auto_opened = false;
static bool  g_open = false;
static bool  g_ui_ready_logged = false;
static bool  g_shift_prev = false;
static bool  g_esc_prev = false;
static ULONGLONG g_fps_window_start = 0;
static int   g_fps_frames = 0;
static int   g_fps = 0;

// Window input capture: the panel is modal for mouse buttons, wheel and
// keyboard messages while it is open. ImGui receives the captured input
// through render.cpp's event queue; MousePos/left button still come from
// GetCursorPos/GetAsyncKeyState in present().
static WNDPROC g_prev_wndproc = nullptr;
static HWND g_subclass_hwnd = nullptr;
static std::atomic<bool> g_overlay_open{false};

static LRESULT CALLBACK overlay_wndproc(HWND hwnd, UINT msg, WPARAM wp, LPARAM lp) {
    if (g_overlay_open.load(std::memory_order_relaxed)) {
        switch (msg) {
            case WM_MOUSEWHEEL: {
                int delta = GET_WHEEL_DELTA_WPARAM(wp);
                if (delta) queueWheel((float)delta / (float)WHEEL_DELTA);
                return 0;
            }
            case WM_MOUSEHWHEEL:
            case WM_LBUTTONDOWN: case WM_LBUTTONUP: case WM_LBUTTONDBLCLK:
            case WM_RBUTTONDOWN: case WM_RBUTTONUP: case WM_RBUTTONDBLCLK:
            case WM_MBUTTONDOWN: case WM_MBUTTONUP: case WM_MBUTTONDBLCLK:
            case WM_XBUTTONDOWN: case WM_XBUTTONUP:
                return 0;
            case WM_KEYDOWN:
                // Ignore OS auto-repeat; ImGui repeats held keys itself.
                if (!(lp & (1 << 30))) queueKey((int)wp, true);
                return 0;
            case WM_KEYUP:
                queueKey((int)wp, false);
                return 0;
            case WM_CHAR:
                if (wp >= 32 && wp != 127 && wp <= 0xFFFF) queueChar((unsigned)wp);
                return 0;
            default:
                break;
        }
    }
    if (msg == WM_KILLFOCUS) queueFocus(false);
    else if (msg == WM_SETFOCUS) queueFocus(true);
    return CallWindowProcW(g_prev_wndproc, hwnd, msg, wp, lp);
}

static void remove_input_hook() {
    if (g_subclass_hwnd && g_prev_wndproc) {
        SetWindowLongPtrW(g_subclass_hwnd, GWLP_WNDPROC, (LONG_PTR)g_prev_wndproc);
    }
    g_subclass_hwnd = nullptr;
    g_prev_wndproc = nullptr;
    g_overlay_open.store(false, std::memory_order_relaxed);
    clearInputQueue();
}

static void ensure_input_hook(HWND hwnd) {
    if (g_subclass_hwnd == hwnd && g_prev_wndproc) return;
    remove_input_hook();
    if (!hwnd) return;
    SetLastError(0);
    LONG_PTR prev = SetWindowLongPtrW(hwnd, GWLP_WNDPROC, (LONG_PTR)overlay_wndproc);
    if (prev != 0) {
        g_prev_wndproc = (WNDPROC)prev;
        g_subclass_hwnd = hwnd;
    }
}

static int report(int code, const char* message) {
    inject_log(code, message);
    return code;
}

static void reset_frame_state() {
    g_hwnd = nullptr;
    g_hook_seen = false;
    g_auto_opened = false;
    g_open = false;
    g_ui_ready_logged = false;
    g_shift_prev = (GetAsyncKeyState(VK_RSHIFT) & 0x8000) != 0;
    g_esc_prev = (GetAsyncKeyState(VK_ESCAPE) & 0x8000) != 0;
    g_fps_window_start = GetTickCount64();
    g_fps_frames = 0;
    g_fps = 0;
    g_overlay_open.store(false, std::memory_order_relaxed);
    clearInputQueue();
}

struct WindowSearch {
    DWORD pid;
    HWND best;
    long long bestScore;
};

static BOOL CALLBACK enum_game_window(HWND hwnd, LPARAM lparam) {
    auto* search = (WindowSearch*)lparam;
    DWORD pid = 0;
    GetWindowThreadProcessId(hwnd, &pid);
    if (pid != search->pid || !IsWindowVisible(hwnd)) return TRUE;
    if (GetWindow(hwnd, GW_OWNER) != nullptr) return TRUE;
    RECT rc{};
    if (!GetClientRect(hwnd, &rc)) return TRUE;
    long w = rc.right - rc.left;
    long h = rc.bottom - rc.top;
    if (w < 64 || h < 64) return TRUE;
    char cls[64] = {0};
    GetClassNameA(hwnd, cls, sizeof(cls));
    long long score = (long long)w * (long long)h;
    if (strstr(cls, "GLFW") || strstr(cls, "LWJGL")) score += 1000000000LL;
    if (score > search->bestScore) {
        search->bestScore = score;
        search->best = hwnd;
    }
    return TRUE;
}

static HWND find_game_window() {
    if (g_hwnd && IsWindow(g_hwnd) && IsWindowVisible(g_hwnd)) return g_hwnd;
    WindowSearch search{GetCurrentProcessId(), nullptr, 0};
    EnumWindows(enum_game_window, (LPARAM)&search);
    g_hwnd = search.best;
    return g_hwnd;
}

static void stop_runtime_locked(JNIEnv* e, jclass c) {
    if (!running) return;
    if (active && e) {
        e->SetStaticBooleanField(c, active, JNI_FALSE);
        if (e->ExceptionCheck()) {
            e->ExceptionDescribe();
            e->ExceptionClear();
        }
    }
    remove_input_hook();
    profileTick(state, true);
    if (manager) {
        manager->shutdown();
        manager.reset();
    }
    cleanup();
    state = {};
    running = false;
    reset_frame_state();
    inject_log_event("RUNTIME_STOP", 0, "active=0 stopped=1 imgui=released");
    report(0, "Stopped, resident");
}

static void JNICALL stop(JNIEnv* e, jclass c) {
    std::lock_guard<std::mutex> lock(gate);
    stop_runtime_locked(e, c);
}

/*
 * Native per-frame entry point called from local.Bridge.draw(), which is
 * injected at the head of Window.updateDisplay by the JVMTI/ASM hook.
 * Handles auto-open, Right Shift toggle, Esc close, mouse input, module tick
 * and ImGui rendering. Returns true when the "Stop runtime" button was used.
 */
static jboolean JNICALL present(JNIEnv*, jclass) {
    std::lock_guard<std::mutex> lock(gate);
    if (!running) return JNI_FALSE;

    HWND hwnd = find_game_window();
    if (!hwnd) return JNI_FALSE;

    if (!g_hook_seen) {
        g_hook_seen = true;
        ensure_input_hook(hwnd);
        inject_log_event("WINDOW_HOOK", 0, "entry=updateDisplay renderer=imgui");
    }

    // Right Shift toggles the panel; Esc closes it. Both are edge-triggered so
    // holding the key never flickers the overlay.
    bool shiftDown = (GetAsyncKeyState(VK_RSHIFT) & 0x8000) != 0;
    bool shiftEdge = shiftDown && !g_shift_prev;
    g_shift_prev = shiftDown;
    bool escDown = (GetAsyncKeyState(VK_ESCAPE) & 0x8000) != 0;
    bool escEdge = escDown && !g_esc_prev;
    g_esc_prev = escDown;

    if (!g_auto_opened) {
        g_auto_opened = true;
        g_open = true;
        inject_log_event("AUTO_OPEN", 0, "auto=true renderer=imgui");
        inject_log_event("MENU_OPEN", 0, "auto=true");
    } else if (shiftEdge) {
        g_open = !g_open;
        if (g_open) {
            inject_log_event("SHIFT_OPEN", 0, "key=RightShift");
            inject_log_event("MENU_OPEN", 0, "auto=false");
        } else {
            inject_log_event("SHIFT_CLOSE", 0, "key=RightShift");
            inject_log_event("MENU_CLOSE", 0, "via=shift");
        }
    }
    if (g_open && escEdge) {
        g_open = false;
        inject_log_event("ESC_CLOSE", 0, "key=Escape");
        inject_log_event("MENU_CLOSE", 0, "via=escape");
    }

    ULONGLONG now = GetTickCount64();
    ++g_fps_frames;
    if (now - g_fps_window_start >= 500) {
        ULONGLONG elapsed = now - g_fps_window_start;
        g_fps = elapsed > 0 ? (int)((unsigned long long)g_fps_frames * 1000 / elapsed) : 0;
        g_fps_frames = 0;
        g_fps_window_start = now;
    }

    bool focused = GetForegroundWindow() == hwnd;
    state.tick(true, g_fps, 0, focused, false, false, 1);
    profileTick(state, false);

    g_overlay_open.store(g_open, std::memory_order_relaxed);
    if (!g_open) {
        clearInputQueue();
        return JNI_FALSE;
    }

    RECT rc{};
    if (!GetClientRect(hwnd, &rc)) return JNI_FALSE;
    int cw = (int)(rc.right - rc.left);
    int ch = (int)(rc.bottom - rc.top);
    if (cw <= 0 || ch <= 0) return JNI_FALSE;

    GLint vp[4] = {0, 0, 0, 0};
    glGetIntegerv(GL_VIEWPORT, vp);
    int fw = vp[2] > 0 ? (int)vp[2] : cw;
    int fh = vp[3] > 0 ? (int)vp[3] : ch;

    POINT cursor{};
    GetCursorPos(&cursor);
    ScreenToClient(hwnd, &cursor);
    double mx = (double)cursor.x * (double)fw / (double)cw;
    double my = (double)cursor.y * (double)fh / (double)ch;
    bool mouseDown = focused && (GetAsyncKeyState(VK_LBUTTON) & 0x8000) != 0;

    bool stop_requested = draw(state, fw, fh, mx, my, mouseDown, true);
    if (!g_ui_ready_logged && ui_ready()) {
        g_ui_ready_logged = true;
        inject_log_event("UI_READY", 0, "renderer=imgui hook=Window.updateDisplay");
    }
    return stop_requested ? JNI_TRUE : JNI_FALSE;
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
        {(char*)"present", (char*)"()Z", (void*)present},
        {(char*)"stop",    (char*)"()V", (void*)stop}
    };
    if (e->RegisterNatives(dispatch, methods, 2) != 0) {
        if (e->ExceptionCheck()) { e->ExceptionDescribe(); e->ExceptionClear(); }
        return report(62, "RegisterNatives failed (signature mismatch)");
    }
    return report(0, "RegisterNatives OK count=2");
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
    reset_frame_state();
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
