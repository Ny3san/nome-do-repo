#pragma once

#include <windows.h>
#include <vector>
#include <string>

// Resultado da descoberta de processo
struct ProcessCandidate {
    DWORD pid;
    std::string name;
    std::string cmdline;
    int priority;  // 0 = melhor candidato
};

// Códigos de erro
enum ProcessFinderError {
    PF_OK                   = 0x00,  // Sucesso, PID único
    PF_SNAPSHOT_FAILED      = 0x10,  // Falha ao criar snapshot de processos
    PF_NO_CANDIDATES        = 0x30,  // Nenhum processo candidato encontrado
    PF_MULTIPLE_CANDIDATES  = 0x20,  // Múltiplos candidatos (retornar lista)
    PF_PRIVILEGE_WARNING    = 0x40,  // Privilégios insuficientes (aviso, mas tenta mesmo assim)
};

// Localiza processo Java alvo
// hint: "minecraft" = busca javaw.exe com fabric-loader
//       "java"      = qualquer processo com jvm.dll
//       pid         = busca por PID específico (se passado como "123")
// check_modules: validar presença de jvm.dll no processo
// Retorno: (error_code, vetor de candidatos)
std::pair<ProcessFinderError, std::vector<ProcessCandidate>>
process_finder_search(const std::string& hint, bool check_modules = true);

// Valida arquitetura do processo (x64 vs x86)
// Retorno: true se x64, false se x86 ou erro
bool process_finder_is_x64(DWORD pid);

// Verifica se tem privilégios de acesso ao processo
// Retorno: true se PROCESS_ALL_ACCESS disponível, false se necessita elevação
bool process_finder_check_privileges(DWORD pid);

// Obtém linha de comando do processo (via ReadProcessMemory do PEB)
// Retorno: linha de comando ou string vazia em caso de erro
std::string process_finder_get_cmdline(DWORD pid);

// Verifica se processo tem jvm.dll carregado
// Retorno: true se jvm.dll está presente
bool process_finder_has_jvm_dll(DWORD pid);
