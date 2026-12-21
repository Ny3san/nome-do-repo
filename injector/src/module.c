#include <windows.h>

// Pure C - DLL Entry Point
BOOL WINAPI DllMain(HINSTANCE hinstDLL, DWORD fdwReason, LPVOID lpvReserved) {
    switch (fdwReason) {
        case DLL_PROCESS_ATTACH:
            MessageBoxA(0, "Modulo injetado com sucesso!", "Injector", MB_OK | MB_ICONINFORMATION);
            break;
    }
    return TRUE;
}
