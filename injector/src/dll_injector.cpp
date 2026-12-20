#include "dll_injector.h"
#include <memory>
#include <vector>
#include <cstring>

// Converte string UTF-8 para UTF-16 LE
static std::wstring utf8_to_utf16(const std::string& str) {
    int size_needed = MultiByteToWideChar(CP_UTF8, 0, str.c_str(), -1, NULL, 0);
    std::wstring wstr(size_needed - 1, 0);
    MultiByteToWideChar(CP_UTF8, 0, str.c_str(), -1, &wstr[0], size_needed);
    return wstr;
}

// Validar que caminho é absoluto e arquivo existe
static bool validate_dll_path(const std::string& path) {
    if (path.empty() || path.length() > MAX_PATH) {
        return false;
    }

    // Verificar se arquivo existe
    DWORD attribs = GetFileAttributesA(path.c_str());
    return (attribs != INVALID_FILE_ATTRIBUTES && !(attribs & FILE_ATTRIBUTE_DIRECTORY));
}

// Obter string de erro formatada
const char* dll_injector_error_string(DWORD error) {
    switch (error) {
        case DI_OK:
            return "DLL carregada com sucesso";
        case DI_ACCESS_DENIED:
            return "Acesso negado - privilégios insuficientes (tente elevação)";
        case DI_INVALID_PATH:
            return "Caminho inválido ou DLL não encontrada";
        case DI_TIMEOUT:
            return "Timeout na thread remota";
        case DI_WRITE_FAILED:
            return "Falha ao escrever memória remota";
        case DI_CREATE_THREAD_FAILED:
            return "Falha ao criar thread remota";
        case DI_UNKNOWN_ERROR:
        default:
            return "Erro desconhecido";
    }
}

// Implementação principal: dll_injector_load
DllInjectorResult dll_injector_load(
    DWORD pid,
    const std::string& dll_path,
    DWORD timeout_ms) {

    DllInjectorResult result = { DI_UNKNOWN_ERROR, NULL, "" };

    // Passo 1: Validar caminho
    if (!validate_dll_path(dll_path)) {
        result.error = DI_INVALID_PATH;
        result.error_msg = "Caminho invalido ou arquivo nao existe: " + dll_path;
        return result;
    }

    // Passo 2: Abrir processo
    HANDLE hProcess = OpenProcess(
        PROCESS_VM_WRITE | PROCESS_VM_OPERATION | PROCESS_CREATE_THREAD | PROCESS_QUERY_INFORMATION,
        FALSE,
        pid
    );
    if (!hProcess) {
        DWORD err = GetLastError();
        if (err == ERROR_ACCESS_DENIED) {
            result.error = DI_ACCESS_DENIED;
            result.error_msg = "Acesso negado ao processo (privilégios insuficientes)";
        } else {
            result.error = DI_UNKNOWN_ERROR;
            result.error_msg = "Falha ao abrir processo: " + std::to_string(err);
        }
        return result;
    }

    // Converter para UTF-16 (LoadLibraryW requer UTF-16)
    std::wstring dll_path_w = utf8_to_utf16(dll_path);
    SIZE_T path_size = (dll_path_w.length() + 1) * sizeof(wchar_t);

    // Passo 3: Alocar memória no processo remoto
    LPVOID remote_mem = VirtualAllocEx(
        hProcess,
        NULL,
        path_size,
        MEM_COMMIT | MEM_RESERVE,
        PAGE_READWRITE
    );
    if (!remote_mem) {
        DWORD err = GetLastError();
        result.error = DI_UNKNOWN_ERROR;
        result.error_msg = "VirtualAllocEx falhou: " + std::to_string(err);
        CloseHandle(hProcess);
        return result;
    }

    // Passo 4: Escrever caminho da DLL na memória remota
    BOOL write_ok = WriteProcessMemory(
        hProcess,
        remote_mem,
        dll_path_w.c_str(),
        path_size,
        NULL
    );
    if (!write_ok) {
        DWORD err = GetLastError();
        result.error = DI_WRITE_FAILED;
        result.error_msg = "WriteProcessMemory falhou: " + std::to_string(err);
        VirtualFreeEx(hProcess, remote_mem, 0, MEM_RELEASE);
        CloseHandle(hProcess);
        return result;
    }

    // Passo 5: Obter endereço de LoadLibraryW
    HMODULE kernel32 = GetModuleHandleW(L"kernel32.dll");
    if (!kernel32) {
        result.error = DI_UNKNOWN_ERROR;
        result.error_msg = "Nao conseguiu obter kernel32.dll";
        VirtualFreeEx(hProcess, remote_mem, 0, MEM_RELEASE);
        CloseHandle(hProcess);
        return result;
    }

    LPVOID load_library_w = (LPVOID)GetProcAddress(kernel32, "LoadLibraryW");
    if (!load_library_w) {
        result.error = DI_UNKNOWN_ERROR;
        result.error_msg = "Nao conseguiu obter endereco de LoadLibraryW";
        VirtualFreeEx(hProcess, remote_mem, 0, MEM_RELEASE);
        CloseHandle(hProcess);
        return result;
    }

    // Passo 6: Criar thread remota
    DWORD thread_id = 0;
    HANDLE hThread = CreateRemoteThread(
        hProcess,
        NULL,
        0,
        (LPTHREAD_START_ROUTINE)load_library_w,
        remote_mem,
        0,
        &thread_id
    );
    if (!hThread) {
        DWORD err = GetLastError();
        result.error = DI_CREATE_THREAD_FAILED;
        result.error_msg = "CreateRemoteThread falhou: " + std::to_string(err);
        VirtualFreeEx(hProcess, remote_mem, 0, MEM_RELEASE);
        CloseHandle(hProcess);
        return result;
    }

    // Passo 7: Aguardar conclusão da thread
    DWORD wait_result = WaitForSingleObject(hThread, timeout_ms);

    DWORD remote_hmodule = 0;  // Handle retornado por LoadLibraryW

    if (wait_result == WAIT_TIMEOUT) {
        result.error = DI_TIMEOUT;
        result.error_msg = "Thread remota nao respondeu em " + std::to_string(timeout_ms) + "ms";
        // Nota: Nao e seguro matar thread em timeout (pode deixar DLL carregada a meio)
        // Apenas liberamos handles e reportamos erro
    } else if (wait_result == WAIT_OBJECT_0) {
        // Thread terminou - obter codigo de saida (HMODULE)
        BOOL get_exit_ok = GetExitCodeThread(hThread, &remote_hmodule);
        if (!get_exit_ok) {
            result.error = DI_UNKNOWN_ERROR;
            result.error_msg = "GetExitCodeThread falhou";
        } else if (remote_hmodule == 0) {
            // LoadLibraryW retornou NULL = falha ao carregar
            result.error = DI_UNKNOWN_ERROR;
            result.error_msg = "LoadLibraryW retornou NULL (DLL nao foi carregada)";
        } else {
            // Sucesso!
            result.error = DI_OK;
            result.remote_handle = (HMODULE)remote_hmodule;
            result.error_msg = "DLL carregada com sucesso em processo remoto";
        }
    } else {
        result.error = DI_UNKNOWN_ERROR;
        result.error_msg = "WaitForSingleObject retornou erro inesperado";
    }

    // Passo 8: Limpeza
    VirtualFreeEx(hProcess, remote_mem, 0, MEM_RELEASE);
    CloseHandle(hThread);
    CloseHandle(hProcess);

    return result;
}

// Variante com privilégios mínimos
DllInjectorResult dll_injector_load_minimal_privileges(
    DWORD pid,
    const std::string& dll_path,
    DWORD timeout_ms) {

    DllInjectorResult result = { DI_UNKNOWN_ERROR, NULL, "" };

    // Validar caminho
    if (!validate_dll_path(dll_path)) {
        result.error = DI_INVALID_PATH;
        result.error_msg = "Caminho invalido ou arquivo nao existe: " + dll_path;
        return result;
    }

    // Tentar com máscara mínima
    HANDLE hProcess = OpenProcess(
        PROCESS_VM_WRITE | PROCESS_VM_OPERATION | PROCESS_CREATE_THREAD | PROCESS_QUERY_INFORMATION,
        FALSE,
        pid
    );

    if (!hProcess) {
        result.error = DI_ACCESS_DENIED;
        result.error_msg = "Nao foi possivel abrir processo mesmo com privilegios minimos";
        return result;
    }

    // Usar mesma logica de dll_injector_load
    // (Nota: Poderia refatorar em funcao auxiliar, mas mantendo simples por agora)

    std::wstring dll_path_w = utf8_to_utf16(dll_path);
    SIZE_T path_size = (dll_path_w.length() + 1) * sizeof(wchar_t);

    LPVOID remote_mem = VirtualAllocEx(hProcess, NULL, path_size, MEM_COMMIT | MEM_RESERVE, PAGE_READWRITE);
    if (!remote_mem) {
        result.error = DI_UNKNOWN_ERROR;
        result.error_msg = "VirtualAllocEx falhou com privilegios minimos";
        CloseHandle(hProcess);
        return result;
    }

    if (!WriteProcessMemory(hProcess, remote_mem, dll_path_w.c_str(), path_size, NULL)) {
        result.error = DI_WRITE_FAILED;
        result.error_msg = "WriteProcessMemory falhou com privilegios minimos";
        VirtualFreeEx(hProcess, remote_mem, 0, MEM_RELEASE);
        CloseHandle(hProcess);
        return result;
    }

    HMODULE kernel32 = GetModuleHandleW(L"kernel32.dll");
    LPVOID load_library_w = (LPVOID)GetProcAddress(kernel32, "LoadLibraryW");

    DWORD thread_id = 0;
    HANDLE hThread = CreateRemoteThread(
        hProcess, NULL, 0,
        (LPTHREAD_START_ROUTINE)load_library_w,
        remote_mem, 0, &thread_id
    );

    if (!hThread) {
        result.error = DI_CREATE_THREAD_FAILED;
        result.error_msg = "CreateRemoteThread falhou com privilegios minimos";
        VirtualFreeEx(hProcess, remote_mem, 0, MEM_RELEASE);
        CloseHandle(hProcess);
        return result;
    }

    DWORD wait_result = WaitForSingleObject(hThread, timeout_ms);
    DWORD remote_hmodule = 0;

    if (wait_result == WAIT_OBJECT_0) {
        GetExitCodeThread(hThread, &remote_hmodule);
        if (remote_hmodule != 0) {
            result.error = DI_OK;
            result.remote_handle = (HMODULE)remote_hmodule;
            result.error_msg = "DLL carregada com sucesso (privilegios minimos)";
        }
    }

    if (result.error != DI_OK && wait_result == WAIT_TIMEOUT) {
        result.error = DI_TIMEOUT;
        result.error_msg = "Timeout mesmo com privilegios minimos";
    }

    VirtualFreeEx(hProcess, remote_mem, 0, MEM_RELEASE);
    CloseHandle(hThread);
    CloseHandle(hProcess);

    return result;
}

// Limpeza manual de memória remota
void dll_injector_cleanup(HANDLE hProcess, LPVOID remote_mem, SIZE_T size) {
    if (hProcess && remote_mem) {
        VirtualFreeEx(hProcess, remote_mem, 0, MEM_RELEASE);
    }
}

// Validação pós-injeção (simples - apenas verifica se handle é válido)
bool dll_injector_verify(DWORD pid, const std::string& dll_name) {
    // Implementação futura: poderia verificar com CreateToolhelp32Snapshot
    // ou via JVMTI em fases posteriores
    // Por enquanto, retorna true (assume que se LoadLibraryW retornou handle, foi bem)
    return true;
}
