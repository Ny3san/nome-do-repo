#pragma once

#include <windows.h>
#include <string>

// Resultado da injeção de DLL
struct DllInjectorResult {
    DWORD error;
    HMODULE remote_handle;  // Handle remoto da DLL (se sucesso)
    std::string error_msg;  // Mensagem de erro descritiva
};

// Códigos de erro
enum DllInjectorError {
    DI_OK                    = 0x01,  // DLL carregada com sucesso
    DI_ACCESS_DENIED         = 0x11,  // Acesso negado (precisa elevação)
    DI_INVALID_PATH          = 0x21,  // Caminho inválido ou DLL não encontrada
    DI_TIMEOUT               = 0x31,  // Timeout na thread remota
    DI_WRITE_FAILED          = 0x41,  // Falha em WriteProcessMemory
    DI_CREATE_THREAD_FAILED  = 0x51,  // Falha em CreateRemoteThread
    DI_UNKNOWN_ERROR         = 0x99,  // Erro desconhecido
};

// Carrega DLL no processo remoto via CreateRemoteThread + LoadLibraryW
// pid: PID do processo alvo
// dll_path: caminho absoluto da DLL (UTF-8 ou UTF-16, será convertido)
// timeout_ms: timeout em milissegundos para aguardar conclusão
// Retorno: estrutura com código de erro e handle remoto (se sucesso)
//
// Fluxo:
//   1. OpenProcess(pid) com PROCESS_VM_WRITE | PROCESS_VM_OPERATION | ...
//   2. VirtualAllocEx + WriteProcessMemory (caminho da DLL)
//   3. GetProcAddress(kernel32.LoadLibraryW)
//   4. CreateRemoteThread(..., LoadLibraryW, remote_dll_path)
//   5. WaitForSingleObject + GetExitCodeThread
//   6. VirtualFreeEx + cleanup
DllInjectorResult dll_injector_load(
    DWORD pid,
    const std::string& dll_path,
    DWORD timeout_ms = 5000
);

// Versão com privilégios mínimos (fallback se PROCESS_ALL_ACCESS falhar)
// Tenta máscara mínima: PROCESS_VM_WRITE | PROCESS_VM_OPERATION | PROCESS_CREATE_THREAD | PROCESS_QUERY_INFORMATION
DllInjectorResult dll_injector_load_minimal_privileges(
    DWORD pid,
    const std::string& dll_path,
    DWORD timeout_ms = 5000
);

// Libera memória alocada em processo remoto (cleanup)
// Chamado automaticamente em dll_injector_load, mas pode ser usado manualmente
void dll_injector_cleanup(HANDLE hProcess, LPVOID remote_mem, SIZE_T size);

// Valida que a DLL foi carregada com sucesso
// Pode usar: GetModuleHandle no processo remoto ou verificação via JVMTI (later)
// Retorno: true se DLL está presente
bool dll_injector_verify(DWORD pid, const std::string& dll_name);

// Descriptores de erro (para logging)
const char* dll_injector_error_string(DWORD error);
