#include <windows.h>

// DLL Entry Point - Versão MINIMA
BOOL WINAPI DllMain(HINSTANCE hinstDLL, DWORD fdwReason, LPVOID lpvReserved) {
    if (fdwReason == DLL_PROCESS_ATTACH) {
        // Pop-up simples
        MessageBoxA(NULL,
            "Minecraft Module Loaded!\n\n"
            "DLL injetada com sucesso em Minecraft",
            "Injector v1.0",
            MB_OK);
    }
    return TRUE;
}
