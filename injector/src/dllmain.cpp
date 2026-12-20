#include <windows.h>

// Entry point da DLL nativa — versão simples para teste
BOOL WINAPI DllMain(HINSTANCE hinstDLL, DWORD fdwReason, LPVOID lpvReserved) {
    switch (fdwReason) {
        case DLL_PROCESS_ATTACH: {
            // A DLL foi injetada no processo Minecraft
            // TODO: Fases 3-6 serão integradas aqui
            // Por enquanto, apenas retornar sucesso para validar injeção

            // Próximo: Chamar jvm_bridge_init() aqui
            // Depois: classloader_discover()
            // Depois: jar_loader_attach()
            // Depois: entrypoint_invoke()

            return TRUE;
        }

        case DLL_PROCESS_DETACH: {
            // Limpeza
            return TRUE;
        }

        case DLL_THREAD_ATTACH:
        case DLL_THREAD_DETACH:
        default:
            return TRUE;
    }
}
