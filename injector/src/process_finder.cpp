#include "process_finder.h"
#include <tlhelp32.h>
#include <psapi.h>
#include <algorithm>
#include <cctype>
#include <cstring>

#pragma comment(lib, "psapi.lib")

// Converte string para lowercase
static std::string to_lower(const std::string& str) {
    std::string lower;
    for (char c : str) {
        lower += std::tolower(static_cast<unsigned char>(c));
    }
    return lower;
}

// Extrai nome do executável do caminho completo
static std::string get_exe_name(const std::string& path) {
    size_t pos = path.find_last_of("\\");
    if (pos != std::string::npos) {
        return path.substr(pos + 1);
    }
    return path;
}

bool process_finder_is_x64(DWORD pid) {
    HANDLE hProcess = OpenProcess(PROCESS_QUERY_INFORMATION, FALSE, pid);
    if (!hProcess) {
        return false;
    }

    BOOL is_wow64 = FALSE;
    // IsWow64Process2 é preferencial (disponível em Windows 7 SP1+)
    typedef BOOL(WINAPI * LPFN_ISWOW64PROCESS2)(HANDLE, USHORT*, USHORT*);
    LPFN_ISWOW64PROCESS2 fnIsWow64Process2 =
        (LPFN_ISWOW64PROCESS2)GetProcAddress(GetModuleHandleW(L"kernel32"), "IsWow64Process2");

    if (fnIsWow64Process2) {
        USHORT process_arch = 0, machine_arch = 0;
        fnIsWow64Process2(hProcess, &process_arch, &machine_arch);
        // IMAGE_FILE_MACHINE_AMD64 = 0x8664 (x64)
        // IMAGE_FILE_MACHINE_I386 = 0x14c (x86)
        is_wow64 = (process_arch == 0x14c);  // se for i386, é 32-bit
    } else {
        // Fallback: IsWow64Process (menos preciso, mas funciona)
        IsWow64Process(hProcess, &is_wow64);
    }

    CloseHandle(hProcess);
    return !is_wow64;  // x64 se NÃO é WOW64
}

bool process_finder_check_privileges(DWORD pid) {
    // Tenta abrir com PROCESS_ALL_ACCESS
    HANDLE hProcess = OpenProcess(PROCESS_ALL_ACCESS, FALSE, pid);
    if (hProcess) {
        CloseHandle(hProcess);
        return true;  // Tem acesso total
    }

    DWORD err = GetLastError();
    // Se falhar com ERROR_ACCESS_DENIED, retorna false (precisa elevação)
    return false;
}

std::string process_finder_get_cmdline(DWORD pid) {
    // Implementação simplificada: retorna vazio por enquanto
    // Em produção, leria via WMI ou NtQueryInformationProcess
    return "";
}

bool process_finder_has_jvm_dll(DWORD pid) {
    HANDLE hSnapshot = CreateToolhelp32Snapshot(TH32CS_SNAPMODULE | TH32CS_SNAPMODULE32, pid);
    if (hSnapshot == INVALID_HANDLE_VALUE) {
        return false;
    }

    MODULEENTRY32W module_entry = { .dwSize = sizeof(MODULEENTRY32W) };
    BOOL found = FALSE;

    if (Module32FirstW(hSnapshot, &module_entry)) {
        do {
            std::string module_name = to_lower(get_exe_name(std::string(
                module_entry.szModule,
                module_entry.szModule + wcslen(module_entry.szModule)
            )));

            // Buscar por jvm.dll (ou jvm.so em Linux, mas aqui é Windows)
            if (module_name.find("jvm.dll") != std::string::npos) {
                found = TRUE;
                break;
            }
        } while (Module32NextW(hSnapshot, &module_entry));
    }

    CloseHandle(hSnapshot);
    return found;
}

std::pair<ProcessFinderError, std::vector<ProcessCandidate>>
process_finder_search(const std::string& hint, bool check_modules) {
    std::vector<ProcessCandidate> candidates;
    std::string hint_lower = to_lower(hint);

    // Criar snapshot de processos
    HANDLE hSnapshot = CreateToolhelp32Snapshot(TH32CS_SNAPPROCESS, 0);
    if (hSnapshot == INVALID_HANDLE_VALUE) {
        return { PF_SNAPSHOT_FAILED, candidates };
    }

    PROCESSENTRY32W proc_entry = { .dwSize = sizeof(PROCESSENTRY32W) };
    BOOL success = Process32FirstW(hSnapshot, &proc_entry);

    while (success) {
        std::string exe_name_lower = to_lower(std::string(
            proc_entry.szExeFile,
            proc_entry.szExeFile + wcslen(proc_entry.szExeFile)
        ));

        // Critério 1: nome do executável
        bool matches = false;
        int priority = 100;  // quanto menor, melhor

        if (hint_lower == "minecraft" && exe_name_lower == "javaw.exe") {
            matches = true;
            priority = 10;  // Minecraft é primeira escolha
        } else if (hint_lower == "java" && exe_name_lower == "javaw.exe") {
            matches = true;
            priority = 50;
        } else if (hint_lower == "java" && exe_name_lower == "java.exe") {
            matches = true;
            priority = 51;
        } else {
            // Tenta parsing de PID se hint for numérico
            try {
                DWORD target_pid = std::stoul(hint_lower);
                if (proc_entry.th32ProcessID == target_pid) {
                    matches = true;
                    priority = 5;  // PID específico tem máxima prioridade
                }
            } catch (...) {
                // hint não é numérico
            }
        }

        if (!matches) {
            success = Process32NextW(hSnapshot, &proc_entry);
            continue;
        }

        // Critério 2: validar x64
        if (!process_finder_is_x64(proc_entry.th32ProcessID)) {
            success = Process32NextW(hSnapshot, &proc_entry);
            continue;
        }

        // Critério 3: validar presença de jvm.dll
        if (check_modules && !process_finder_has_jvm_dll(proc_entry.th32ProcessID)) {
            success = Process32NextW(hSnapshot, &proc_entry);
            continue;
        }

        // Passa em todos os critérios: adicionar
        ProcessCandidate candidate = {
            .pid = proc_entry.th32ProcessID,
            .name = exe_name_lower,
            .cmdline = "",  // Não implementado ainda
            .priority = priority,
        };
        candidates.push_back(candidate);

        success = Process32NextW(hSnapshot, &proc_entry);
    }

    CloseHandle(hSnapshot);

    // Ordenar por prioridade (melhor primeiro)
    std::sort(candidates.begin(), candidates.end(),
        [](const ProcessCandidate& a, const ProcessCandidate& b) {
            return a.priority < b.priority;
        });

    if (candidates.empty()) {
        return { PF_NO_CANDIDATES, candidates };
    }

    if (candidates.size() > 1) {
        return { PF_MULTIPLE_CANDIDATES, candidates };
    }

    // Validar privilégios (aviso, não erro fatal)
    if (!process_finder_check_privileges(candidates[0].pid)) {
        return { PF_PRIVILEGE_WARNING, candidates };  // Mas retorna candidato mesmo assim
    }

    return { PF_OK, candidates };
}
