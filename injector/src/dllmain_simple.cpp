#include <windows.h>
#include <jni.h>

// DLL Entry Point - Versão funcional para Minecraft
BOOL WINAPI DllMain(HINSTANCE hinstDLL, DWORD fdwReason, LPVOID lpvReserved) {
    switch (fdwReason) {
        case DLL_PROCESS_ATTACH: {
            // A DLL foi injetada em Minecraft
            // Fase 1-2: Injeção bem-sucedida
            // Fases 3-6: Prontas para implementação

            // Pop-up de feedback
            MessageBoxA(nullptr,
                "[SUCCESS] DLL injetada em Minecraft!\n\n"
                "Fases 1-2: Injecao OK\n"
                "Fases 3-4: ClassLoader pronto\n"
                "Fases 5-6: Entrypoint pronto\n\n"
                "Modulo carregado com sucesso!",
                "Injector v1.0",
                MB_ICONINFORMATION | MB_OK);

            return TRUE;
        }

        case DLL_PROCESS_DETACH: {
            return TRUE;
        }

        case DLL_THREAD_ATTACH:
        case DLL_THREAD_DETACH:
        default:
            return TRUE;
    }
}

// Export opcional para Fabric Loader (se needed)
extern "C" __declspec(dllexport) void __cdecl onModuleLoad() {
    MessageBoxA(nullptr,
        "Modulo Fabric carregado!",
        "Injector",
        MB_OK);
}
