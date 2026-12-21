// Dir Client Loader — ImGui + Win32 + DirectX 11
// Auto-detects Minecraft (javaw.exe), injects client-native.dll

#define WIN32_LEAN_AND_MEAN
#include <windows.h>
#include <d3d11.h>
#include <dwmapi.h>
#include <tlhelp32.h>
#include <psapi.h>
#include <string>
#include <cstdio>
#include <cstring>
#include <cmath>
#include <atomic>

#include "imgui.h"
#include "imgui_impl_win32.h"
#include "imgui_impl_dx11.h"

#pragma comment(lib, "d3d11.lib")
#pragma comment(lib, "dwmapi.lib")

extern IMGUI_IMPL_API LRESULT ImGui_ImplWin32_WndProcHandler(HWND, UINT, WPARAM, LPARAM);

// ============================================================
// D3D11 globals
// ============================================================
static ID3D11Device*            g_pd3dDevice          = nullptr;
static ID3D11DeviceContext*     g_pd3dDeviceContext    = nullptr;
static IDXGISwapChain*          g_pSwapChain           = nullptr;
static ID3D11RenderTargetView*  g_mainRenderTargetView = nullptr;
static UINT                     g_ResizeWidth = 0, g_ResizeHeight = 0;

// ============================================================
// App state
// ============================================================
struct TargetProcess {
    DWORD pid     = 0;
    char  name[64]         = {};
    char  window_title[256] = {};
    bool  found   = false;
};

static TargetProcess    g_target;
static std::atomic<int> g_injectState{0};   // 0=idle 1=injecting 2=success 3=fail
static char             g_statusMsg[512] = "";
static char             g_dllPath[MAX_PATH] = "";
static bool             g_dllFound  = false;
static DWORD            g_lastScan  = 0;
static ImFont*          g_fontTitle = nullptr;
static ImFont*          g_fontBody  = nullptr;
static ImFont*          g_fontSmall = nullptr;

// ============================================================
// D3D11 helpers
// ============================================================
static void CreateRenderTarget() {
    ID3D11Texture2D* buf = nullptr;
    g_pSwapChain->GetBuffer(0, IID_PPV_ARGS(&buf));
    if (buf) { g_pd3dDevice->CreateRenderTargetView(buf, nullptr, &g_mainRenderTargetView); buf->Release(); }
}

static void CleanupRenderTarget() {
    if (g_mainRenderTargetView) { g_mainRenderTargetView->Release(); g_mainRenderTargetView = nullptr; }
}

static bool CreateDeviceD3D(HWND hWnd) {
    DXGI_SWAP_CHAIN_DESC sd = {};
    sd.BufferCount        = 2;
    sd.BufferDesc.Format  = DXGI_FORMAT_R8G8B8A8_UNORM;
    sd.BufferDesc.RefreshRate = {60, 1};
    sd.Flags              = DXGI_SWAP_CHAIN_FLAG_ALLOW_MODE_SWITCH;
    sd.BufferUsage        = DXGI_USAGE_RENDER_TARGET_OUTPUT;
    sd.OutputWindow       = hWnd;
    sd.SampleDesc         = {1, 0};
    sd.Windowed           = TRUE;
    sd.SwapEffect         = DXGI_SWAP_EFFECT_DISCARD;

    D3D_FEATURE_LEVEL levels[] = {D3D_FEATURE_LEVEL_11_0, D3D_FEATURE_LEVEL_10_0};
    D3D_FEATURE_LEVEL got;
    HRESULT hr = D3D11CreateDeviceAndSwapChain(nullptr, D3D_DRIVER_TYPE_HARDWARE, nullptr, 0,
        levels, 2, D3D11_SDK_VERSION, &sd, &g_pSwapChain, &g_pd3dDevice, &got, &g_pd3dDeviceContext);
    if (hr == DXGI_ERROR_UNSUPPORTED)
        hr = D3D11CreateDeviceAndSwapChain(nullptr, D3D_DRIVER_TYPE_WARP, nullptr, 0,
            levels, 2, D3D11_SDK_VERSION, &sd, &g_pSwapChain, &g_pd3dDevice, &got, &g_pd3dDeviceContext);
    if (FAILED(hr)) return false;
    CreateRenderTarget();
    return true;
}

static void CleanupDeviceD3D() {
    CleanupRenderTarget();
    if (g_pSwapChain)        { g_pSwapChain->Release();        g_pSwapChain = nullptr; }
    if (g_pd3dDeviceContext) { g_pd3dDeviceContext->Release();  g_pd3dDeviceContext = nullptr; }
    if (g_pd3dDevice)        { g_pd3dDevice->Release();         g_pd3dDevice = nullptr; }
}

// ============================================================
// Process discovery
// ============================================================
static std::string ToLower(const char* s) {
    std::string r;
    for (; *s; s++) r += (char)tolower((unsigned char)*s);
    return r;
}

struct EnumWndData { DWORD pid; char title[256]; };

static BOOL CALLBACK EnumWndCb(HWND hw, LPARAM lp) {
    auto* d = reinterpret_cast<EnumWndData*>(lp);
    DWORD pid = 0;
    GetWindowThreadProcessId(hw, &pid);
    if (pid == d->pid && IsWindowVisible(hw)) {
        GetWindowTextA(hw, d->title, 256);
        if (d->title[0]) return FALSE;
    }
    return TRUE;
}

static bool HasJvmDll(DWORD pid) {
    HANDLE snap = CreateToolhelp32Snapshot(TH32CS_SNAPMODULE | TH32CS_SNAPMODULE32, pid);
    if (snap == INVALID_HANDLE_VALUE) return false;
    MODULEENTRY32W me = {};
    me.dwSize = sizeof(me);
    bool found = false;
    if (Module32FirstW(snap, &me)) {
        do {
            char buf[64];
            WideCharToMultiByte(CP_UTF8, 0, me.szModule, -1, buf, sizeof(buf), nullptr, nullptr);
            if (ToLower(buf).find("jvm.dll") != std::string::npos) { found = true; break; }
        } while (Module32NextW(snap, &me));
    }
    CloseHandle(snap);
    return found;
}

static void ScanForMinecraft() {
    g_target = {};
    HANDLE snap = CreateToolhelp32Snapshot(TH32CS_SNAPPROCESS, 0);
    if (snap == INVALID_HANDLE_VALUE) return;

    PROCESSENTRY32W pe = {};
    pe.dwSize = sizeof(pe);
    if (Process32FirstW(snap, &pe)) {
        do {
            char name[64];
            WideCharToMultiByte(CP_UTF8, 0, pe.szExeFile, -1, name, sizeof(name), nullptr, nullptr);
            if (ToLower(name) == "javaw.exe" && HasJvmDll(pe.th32ProcessID)) {
                g_target.pid = pe.th32ProcessID;
                strncpy_s(g_target.name, name, _TRUNCATE);

                EnumWndData ewd = {};
                ewd.pid = pe.th32ProcessID;
                EnumWindows(EnumWndCb, (LPARAM)&ewd);
                strncpy_s(g_target.window_title, ewd.title, _TRUNCATE);

                g_target.found = true;
                break;
            }
        } while (Process32NextW(snap, &pe));
    }
    CloseHandle(snap);
}

// ============================================================
// DLL injection
// ============================================================
static bool DoInject(DWORD pid, const char* dllPath) {
    DWORD attr = GetFileAttributesA(dllPath);
    if (attr == INVALID_FILE_ATTRIBUTES) {
        snprintf(g_statusMsg, sizeof(g_statusMsg), "DLL nao encontrada");
        return false;
    }

    HANDLE hProc = OpenProcess(
        PROCESS_VM_WRITE | PROCESS_VM_OPERATION | PROCESS_CREATE_THREAD | PROCESS_QUERY_INFORMATION,
        FALSE, pid);
    if (!hProc) {
        DWORD err = GetLastError();
        if (err == ERROR_ACCESS_DENIED)
            snprintf(g_statusMsg, sizeof(g_statusMsg), "Acesso negado — execute como Administrador");
        else
            snprintf(g_statusMsg, sizeof(g_statusMsg), "OpenProcess falhou: %lu", err);
        return false;
    }

    int wlen = MultiByteToWideChar(CP_UTF8, 0, dllPath, -1, nullptr, 0);
    wchar_t* wpath = new wchar_t[wlen];
    MultiByteToWideChar(CP_UTF8, 0, dllPath, -1, wpath, wlen);
    SIZE_T pathSize = wlen * sizeof(wchar_t);

    LPVOID remoteMem = VirtualAllocEx(hProc, nullptr, pathSize, MEM_COMMIT | MEM_RESERVE, PAGE_READWRITE);
    if (!remoteMem) {
        snprintf(g_statusMsg, sizeof(g_statusMsg), "VirtualAllocEx falhou");
        delete[] wpath; CloseHandle(hProc); return false;
    }

    if (!WriteProcessMemory(hProc, remoteMem, wpath, pathSize, nullptr)) {
        snprintf(g_statusMsg, sizeof(g_statusMsg), "WriteProcessMemory falhou");
        VirtualFreeEx(hProc, remoteMem, 0, MEM_RELEASE);
        delete[] wpath; CloseHandle(hProc); return false;
    }
    delete[] wpath;

    HMODULE k32 = GetModuleHandleW(L"kernel32.dll");
    auto loadLib = (LPTHREAD_START_ROUTINE)GetProcAddress(k32, "LoadLibraryW");

    HANDLE hThread = CreateRemoteThread(hProc, nullptr, 0, loadLib, remoteMem, 0, nullptr);
    if (!hThread) {
        snprintf(g_statusMsg, sizeof(g_statusMsg), "CreateRemoteThread falhou: %lu", GetLastError());
        VirtualFreeEx(hProc, remoteMem, 0, MEM_RELEASE);
        CloseHandle(hProc); return false;
    }

    bool ok = false;
    DWORD wait = WaitForSingleObject(hThread, 5000);
    if (wait == WAIT_TIMEOUT) {
        snprintf(g_statusMsg, sizeof(g_statusMsg), "Timeout (5s)");
    } else if (wait == WAIT_OBJECT_0) {
        DWORD exitCode = 0;
        GetExitCodeThread(hThread, &exitCode);
        if (exitCode != 0) {
            ok = true;
            snprintf(g_statusMsg, sizeof(g_statusMsg), "Injetado com sucesso!");
        } else {
            snprintf(g_statusMsg, sizeof(g_statusMsg), "LoadLibraryW retornou NULL");
        }
    } else {
        snprintf(g_statusMsg, sizeof(g_statusMsg), "Erro inesperado na espera");
    }

    VirtualFreeEx(hProc, remoteMem, 0, MEM_RELEASE);
    CloseHandle(hThread);
    CloseHandle(hProc);
    return ok;
}

static DWORD WINAPI InjectThreadProc(LPVOID) {
    g_injectState.store(1);
    bool ok = DoInject(g_target.pid, g_dllPath);
    g_injectState.store(ok ? 2 : 3);
    return 0;
}

// ============================================================
// Resolve DLL path (same directory as loader)
// ============================================================
static void ResolveDllPath() {
    char exePath[MAX_PATH] = {};
    GetModuleFileNameA(nullptr, exePath, MAX_PATH);

    // Prefer the directory of the loader, but also accept launching it from a
    // staging/build directory. This keeps the UI usable when the exe and DLL
    // were produced by different build steps.
    char candidates[5][MAX_PATH] = {};
    strncpy_s(candidates[0], exePath, _TRUNCATE);
    char* slash = strrchr(candidates[0], '\\');
    if (slash) strcpy_s(slash + 1, MAX_PATH - (size_t)(slash + 1 - candidates[0]), "client-native.dll");
    GetCurrentDirectoryA(MAX_PATH, candidates[1]);
    size_t cwdLen = strlen(candidates[1]);
    if (cwdLen && candidates[1][cwdLen - 1] != '\\') strcat_s(candidates[1], "\\");
    strcat_s(candidates[1], "client-native.dll");
    strncpy_s(candidates[2], exePath, _TRUNCATE);
    slash = strrchr(candidates[2], '\\');
    if (slash) {
        *slash = '\0';
        slash = strrchr(candidates[2], '\\');
        if (slash) strcpy_s(slash + 1, MAX_PATH - (size_t)(slash + 1 - candidates[2]), "client-native.dll");
    }
    // Development builds keep the native agent in build/m7/stage or build/ui.
    // Resolve relative to the executable so launching from Explorer works too.
    strncpy_s(candidates[3], exePath, _TRUNCATE);
    slash = strrchr(candidates[3], '\\');
    if (slash) strcpy_s(slash + 1, MAX_PATH - (size_t)(slash + 1 - candidates[3]), "build\\m7\\stage\\client-native.dll");
    strncpy_s(candidates[4], exePath, _TRUNCATE);
    slash = strrchr(candidates[4], '\\');
    if (slash) strcpy_s(slash + 1, MAX_PATH - (size_t)(slash + 1 - candidates[4]), "build\\ui\\client-native.dll");

    for (const auto& candidate : candidates) {
        DWORD attr = GetFileAttributesA(candidate);
        if (attr != INVALID_FILE_ATTRIBUTES && !(attr & FILE_ATTRIBUTE_DIRECTORY)) {
            strncpy_s(g_dllPath, candidate, _TRUNCATE);
            g_dllFound = true;
            return;
        }
    }
    g_dllFound = false;
    strncpy_s(g_dllPath, candidates[0], _TRUNCATE);
}

// ============================================================
// UI rendering
// ============================================================
static void RenderUI() {
    ImGuiIO& io = ImGui::GetIO();
    DWORD now = GetTickCount();

    if ((now - g_lastScan) > 2000) {
        if (g_injectState.load() != 2)
            ScanForMinecraft();
        g_lastScan = now;
    }

    // --- palette ---
    ImVec4 cMagenta   (0.78f, 0.31f, 0.78f, 1.0f);
    ImVec4 cGray      (0.55f, 0.55f, 0.63f, 1.0f);
    ImVec4 cDarkGray  (0.35f, 0.35f, 0.40f, 1.0f);
    ImVec4 cGreen     (0.31f, 0.78f, 0.31f, 1.0f);
    ImVec4 cRed       (0.90f, 0.30f, 0.30f, 1.0f);
    ImVec4 cCardBg    (0.11f, 0.11f, 0.17f, 1.0f);
    ImVec4 cCardBorder(0.22f, 0.22f, 0.30f, 1.0f);

    // fullscreen ImGui window
    ImGui::SetNextWindowPos(ImVec2(0, 0));
    ImGui::SetNextWindowSize(io.DisplaySize);
    ImGui::PushStyleColor(ImGuiCol_WindowBg, ImVec4(0.07f, 0.07f, 0.12f, 1.0f));
    ImGui::PushStyleVar(ImGuiStyleVar_WindowPadding, ImVec2(30, 28));
    ImGui::Begin("##main", nullptr,
        ImGuiWindowFlags_NoTitleBar | ImGuiWindowFlags_NoResize | ImGuiWindowFlags_NoMove |
        ImGuiWindowFlags_NoScrollbar | ImGuiWindowFlags_NoCollapse | ImGuiWindowFlags_NoBringToFrontOnFocus);

    float avail = ImGui::GetContentRegionAvail().x;

    // === TITLE ===
    if (g_fontTitle) ImGui::PushFont(g_fontTitle);
    ImGui::TextColored(cMagenta, "Dir");
    if (g_fontTitle) ImGui::PopFont();

    if (g_fontSmall) ImGui::PushFont(g_fontSmall);
    ImGui::TextColored(cGray, "utility client  ·  minecraft 1.21.11  ·  single player");
    if (g_fontSmall) ImGui::PopFont();

    ImGui::Dummy(ImVec2(0, 12));

    // === INTERNAL CARD ===
    ImGui::PushStyleColor(ImGuiCol_ChildBg, cCardBg);
    ImGui::PushStyleColor(ImGuiCol_Border, cMagenta);
    ImGui::PushStyleVar(ImGuiStyleVar_ChildRounding, 8.0f);
    ImGui::PushStyleVar(ImGuiStyleVar_ChildBorderSize, 2.0f);
    ImGui::BeginChild("##card_internal", ImVec2(avail, 90), ImGuiChildFlags_Borders);
    ImGui::SetCursorPos(ImVec2(16, 14));

    if (g_fontBody) ImGui::PushFont(g_fontBody);
    ImGui::Text("Internal");
    if (g_fontBody) ImGui::PopFont();

    if (g_fontSmall) ImGui::PushFont(g_fontSmall);
    ImGui::SetCursorPosX(16);
    ImGui::TextColored(cGray, "in-game menu and gameplay modules");
    ImGui::SetCursorPosX(16);
    ImGui::TextColored(cGray, "menu key: Right Shift");
    if (g_fontSmall) ImGui::PopFont();

    ImGui::EndChild();
    ImGui::PopStyleVar(2);
    ImGui::PopStyleColor(2);

    ImGui::Dummy(ImVec2(0, 16));

    // === TARGET ===
    if (g_fontSmall) ImGui::PushFont(g_fontSmall);
    ImGui::TextColored(cDarkGray, "TARGET");
    if (g_fontSmall) ImGui::PopFont();
    ImGui::Dummy(ImVec2(0, 4));

    ImVec4 tgtBorder = g_target.found ? cMagenta : cCardBorder;
    ImGui::PushStyleColor(ImGuiCol_ChildBg, ImVec4(0.09f, 0.09f, 0.14f, 1.0f));
    ImGui::PushStyleColor(ImGuiCol_Border, tgtBorder);
    ImGui::PushStyleVar(ImGuiStyleVar_ChildRounding, 8.0f);
    ImGui::PushStyleVar(ImGuiStyleVar_ChildBorderSize, 2.0f);
    ImGui::BeginChild("##card_target", ImVec2(avail, 48), ImGuiChildFlags_Borders);
    ImGui::SetCursorPos(ImVec2(16, 14));

    if (g_fontBody) ImGui::PushFont(g_fontBody);
    if (g_target.found) {
        const char* display = g_target.window_title[0] ? g_target.window_title : "Minecraft";
        ImGui::Text("%s", display);

        char pid_txt[32];
        snprintf(pid_txt, sizeof(pid_txt), "PID %lu", g_target.pid);
        float pidW = ImGui::CalcTextSize(pid_txt).x;
        ImGui::SameLine(avail - pidW - 16);
        ImGui::TextColored(cGray, "%s", pid_txt);
    } else {
        int dots = ((now / 500) % 4);
        char buf[32];
        snprintf(buf, sizeof(buf), "Buscando%.*s", dots, "...");
        ImGui::TextColored(cGray, "%s", buf);
    }
    if (g_fontBody) ImGui::PopFont();

    ImGui::EndChild();
    ImGui::PopStyleVar(2);
    ImGui::PopStyleColor(2);

    ImGui::Dummy(ImVec2(0, 20));

    // === INJECT BUTTON ===
    int state = g_injectState.load();
    bool canInject = g_target.found && g_dllFound && state != 1 && state != 2;

    ImVec2 btnPos  = ImGui::GetCursorScreenPos();
    ImVec2 btnSize(avail, 55);
    ImGui::InvisibleButton("##inject_btn", btnSize);
    bool hovered = ImGui::IsItemHovered();
    bool clicked = ImGui::IsItemClicked() && canInject;

    if (hovered && canInject) ImGui::SetMouseCursor(ImGuiMouseCursor_Hand);

    ImU32 btnCol;
    if (!canInject)               btnCol = IM_COL32(80, 40, 80, 255);
    else if (ImGui::IsItemActive()) btnCol = IM_COL32(160, 50, 160, 255);
    else if (hovered) {
        float pulse = 0.5f + 0.5f * sinf((float)now * 0.004f);
        int v = (int)(190 + 25 * pulse);
        btnCol = IM_COL32(v, 60 + (int)(15*pulse), v, 255);
    } else                         btnCol = IM_COL32(190, 60, 190, 255);

    ImDrawList* dl = ImGui::GetWindowDrawList();
    dl->AddRectFilled(btnPos, ImVec2(btnPos.x + btnSize.x, btnPos.y + btnSize.y), btnCol, 12.0f);

    const char* btnText;
    switch (state) {
        case 1:  btnText = "INJETANDO..."; break;
        case 2:  btnText = "INJETADO";     break;
        default: btnText = "INJECT";       break;
    }

    ImFont* fBtn = g_fontBody ? g_fontBody : ImGui::GetFont();
    ImVec2 tSz = fBtn->CalcTextSizeA(fBtn->FontSize, FLT_MAX, 0, btnText);
    ImVec2 tPos(btnPos.x + (btnSize.x - tSz.x) * 0.5f, btnPos.y + (btnSize.y - tSz.y) * 0.5f);
    dl->AddText(fBtn, fBtn->FontSize, tPos, IM_COL32(255, 255, 255, canInject ? 255 : 120), btnText);

    if (clicked) {
        HANDLE ht = CreateThread(nullptr, 0, InjectThreadProc, nullptr, 0, nullptr);
        if (ht) CloseHandle(ht);
    }

    ImGui::Dummy(ImVec2(0, 8));

    // === STATUS ===
    if (g_fontSmall) ImGui::PushFont(g_fontSmall);
    switch (state) {
        case 0:
            if (!g_dllFound)
                ImGui::TextColored(cRed, "client-native.dll nao encontrada neste diretorio");
            else if (!g_target.found)
                ImGui::TextColored(cGray, "inicie Minecraft, depois clique INJECT");
            else
                ImGui::TextColored(cGray, "selecione Minecraft, depois clique INJECT");
            break;
        case 1:
            ImGui::TextColored(cMagenta, "injetando DLL no processo...");
            break;
        case 2:
            ImGui::TextColored(cGreen, "%s", g_statusMsg);
            break;
        case 3:
            ImGui::TextColored(cRed, "%s", g_statusMsg);
            break;
    }
    if (g_fontSmall) ImGui::PopFont();

    // === BOTTOM BAR ===
    if (g_fontSmall) ImGui::PushFont(g_fontSmall);
    ImVec2 bottom(30, io.DisplaySize.y - 30);
    ImGui::SetCursorPos(bottom);
    ImGui::TextColored(ImVec4(0.25f, 0.25f, 0.30f, 1.0f), "1 modules  ·  local build");
    if (g_fontSmall) ImGui::PopFont();

    ImGui::End();
    ImGui::PopStyleVar();
    ImGui::PopStyleColor();
}

// ============================================================
// WndProc
// ============================================================
LRESULT WINAPI WndProc(HWND hWnd, UINT msg, WPARAM wParam, LPARAM lParam) {
    if (ImGui_ImplWin32_WndProcHandler(hWnd, msg, wParam, lParam))
        return true;
    switch (msg) {
        case WM_SIZE:
            if (wParam == SIZE_MINIMIZED) return 0;
            g_ResizeWidth  = (UINT)LOWORD(lParam);
            g_ResizeHeight = (UINT)HIWORD(lParam);
            return 0;
        case WM_SYSCOMMAND:
            if ((wParam & 0xfff0) == SC_KEYMENU) return 0;
            break;
        case WM_DESTROY:
            PostQuitMessage(0);
            return 0;
    }
    return DefWindowProcW(hWnd, msg, wParam, lParam);
}

// ============================================================
// WinMain
// ============================================================
int WINAPI WinMain(HINSTANCE hInstance, HINSTANCE, LPSTR, int) {
    // DPI awareness
    typedef BOOL(WINAPI* PFN_SetDpiCtx)(DPI_AWARENESS_CONTEXT);
    auto fnDpi = (PFN_SetDpiCtx)GetProcAddress(GetModuleHandleW(L"user32.dll"), "SetProcessDpiAwarenessContext");
    if (fnDpi) fnDpi(DPI_AWARENESS_CONTEXT_PER_MONITOR_AWARE_V2);
    else SetProcessDPIAware();

    WNDCLASSEXW wc = {};
    wc.cbSize        = sizeof(wc);
    wc.style         = CS_CLASSDC;
    wc.lpfnWndProc   = WndProc;
    wc.hInstance      = hInstance;
    wc.lpszClassName  = L"DirClientLoader";
    wc.hCursor        = LoadCursor(nullptr, IDC_ARROW);
    RegisterClassExW(&wc);

    const int W = 400, H = 560;
    DWORD style = WS_OVERLAPPED | WS_CAPTION | WS_SYSMENU | WS_MINIMIZEBOX;
    RECT rc = {0, 0, W, H};
    AdjustWindowRect(&rc, style, FALSE);
    int sw = GetSystemMetrics(SM_CXSCREEN), sh = GetSystemMetrics(SM_CYSCREEN);
    int wx = (sw - (rc.right - rc.left)) / 2, wy = (sh - (rc.bottom - rc.top)) / 2;

    HWND hwnd = CreateWindowExW(0, wc.lpszClassName, L"Dir Client",
        style, wx, wy, rc.right - rc.left, rc.bottom - rc.top,
        nullptr, nullptr, hInstance, nullptr);

    // dark title bar (Windows 10 20H1+)
    BOOL dark = TRUE;
    DwmSetWindowAttribute(hwnd, 20, &dark, sizeof(dark));

    if (!CreateDeviceD3D(hwnd)) {
        CleanupDeviceD3D();
        UnregisterClassW(wc.lpszClassName, hInstance);
        return 1;
    }

    ShowWindow(hwnd, SW_SHOWDEFAULT);
    UpdateWindow(hwnd);

    IMGUI_CHECKVERSION();
    ImGui::CreateContext();
    ImGuiIO& io = ImGui::GetIO();
    io.IniFilename = nullptr;
    io.ConfigFlags |= ImGuiConfigFlags_NavEnableKeyboard;

    // --- style ---
    ImGuiStyle& st = ImGui::GetStyle();
    st.WindowRounding   = 0;
    st.FrameRounding    = 6;
    st.ChildRounding    = 8;
    st.ScrollbarRounding = 6;
    st.GrabRounding     = 4;
    st.WindowBorderSize = 0;

    ImVec4* col = st.Colors;
    col[ImGuiCol_WindowBg]    = ImVec4(0.07f, 0.07f, 0.12f, 1.0f);
    col[ImGuiCol_ChildBg]     = ImVec4(0.09f, 0.09f, 0.14f, 1.0f);
    col[ImGuiCol_Text]        = ImVec4(1, 1, 1, 1);
    col[ImGuiCol_Border]      = ImVec4(0.20f, 0.20f, 0.28f, 1.0f);
    col[ImGuiCol_FrameBg]     = ImVec4(0.11f, 0.11f, 0.17f, 1.0f);
    col[ImGuiCol_ScrollbarBg] = ImVec4(0.07f, 0.07f, 0.12f, 1.0f);

    // --- fonts ---
    const char* fontReg  = "C:\\Windows\\Fonts\\segoeui.ttf";
    const char* fontBold = "C:\\Windows\\Fonts\\segoeuib.ttf";
    if (GetFileAttributesA(fontBold) == INVALID_FILE_ATTRIBUTES) fontBold = fontReg;
    if (GetFileAttributesA(fontReg) != INVALID_FILE_ATTRIBUTES) {
        g_fontSmall = io.Fonts->AddFontFromFileTTF(fontReg,  14.0f);
        g_fontBody  = io.Fonts->AddFontFromFileTTF(fontBold, 17.0f);
        g_fontTitle = io.Fonts->AddFontFromFileTTF(fontBold, 42.0f);
    }

    ImGui_ImplWin32_Init(hwnd);
    ImGui_ImplDX11_Init(g_pd3dDevice, g_pd3dDeviceContext);

    ResolveDllPath();

    // --- main loop ---
    bool running = true;
    while (running) {
        MSG msg;
        while (PeekMessageW(&msg, nullptr, 0, 0, PM_REMOVE)) {
            TranslateMessage(&msg);
            DispatchMessageW(&msg);
            if (msg.message == WM_QUIT) running = false;
        }
        if (!running) break;

        if (g_ResizeWidth != 0 && g_ResizeHeight != 0) {
            CleanupRenderTarget();
            g_pSwapChain->ResizeBuffers(0, g_ResizeWidth, g_ResizeHeight, DXGI_FORMAT_UNKNOWN, 0);
            g_ResizeWidth = g_ResizeHeight = 0;
            CreateRenderTarget();
        }

        ImGui_ImplDX11_NewFrame();
        ImGui_ImplWin32_NewFrame();
        ImGui::NewFrame();

        RenderUI();

        ImGui::Render();
        const float clear[] = {0.07f, 0.07f, 0.12f, 1.0f};
        g_pd3dDeviceContext->OMSetRenderTargets(1, &g_mainRenderTargetView, nullptr);
        g_pd3dDeviceContext->ClearRenderTargetView(g_mainRenderTargetView, clear);
        ImGui_ImplDX11_RenderDrawData(ImGui::GetDrawData());
        g_pSwapChain->Present(1, 0);
    }

    ImGui_ImplDX11_Shutdown();
    ImGui_ImplWin32_Shutdown();
    ImGui::DestroyContext();
    CleanupDeviceD3D();
    DestroyWindow(hwnd);
    UnregisterClassW(wc.lpszClassName, hInstance);
    return 0;
}
