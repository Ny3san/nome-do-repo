#include "process_finder.h"
#include "dll_injector.h"
#include <iostream>
#include <iomanip>
#include <cstring>

void print_header() {
    std::cout << "\n"
              << "=================================================\n"
              << "INJECTOR v1.0 - Fabric Dynamic Code Loader\n"
              << "=================================================\n\n";
}

void print_usage() {
    std::cout << "Uso: injector.exe [opções]\n\n"
              << "Opções:\n"
              << "  --help                Mostra esta ajuda\n"
              << "  --test                Roda testes de descoberta de processo\n"
              << "  --find [hint]         Busca processo Java (hint: 'minecraft', 'java', ou PID)\n"
              << "  --inject <pid> <dll>  Injeta DLL em processo (uso futuro)\n"
              << "\n"
              << "Exemplos:\n"
              << "  injector.exe --find minecraft\n"
              << "  injector.exe --find java\n"
              << "  injector.exe --find 12345\n"
              << "  injector.exe --test\n"
              << "\n";
}

void cmd_find(const std::string& hint) {
    std::cout << "\n[*] Buscando processo: '" << hint << "'\n";

    auto [error, candidates] = process_finder_search(hint, true);

    std::cout << "[*] Resultado: ";

    switch (error) {
        case PF_OK:
            std::cout << "PID único encontrado\n";
            break;
        case PF_MULTIPLE_CANDIDATES:
            std::cout << "Múltiplos candidatos\n";
            break;
        case PF_NO_CANDIDATES:
            std::cout << "Nenhum candidato encontrado\n";
            break;
        case PF_PRIVILEGE_WARNING:
            std::cout << "Encontrado, mas privilégios insuficientes (aviso)\n";
            break;
        case PF_SNAPSHOT_FAILED:
            std::cout << "Falha ao criar snapshot de processos\n";
            return;
        default:
            std::cout << "Erro desconhecido (0x" << std::hex << error << std::dec << ")\n";
            return;
    }

    if (candidates.empty()) {
        std::cout << "[!] Nenhum processo candidato.\n";
        return;
    }

    std::cout << "[*] Candidatos encontrados: " << candidates.size() << "\n\n";

    for (size_t i = 0; i < candidates.size(); ++i) {
        const auto& cand = candidates[i];
        std::cout << "  [" << i << "] PID: " << std::setw(6) << cand.pid
                  << "  Name: " << cand.name
                  << "  Priority: " << cand.priority << "\n";

        // Validação adicional
        bool is_x64 = process_finder_is_x64(cand.pid);
        bool has_priv = process_finder_check_privileges(cand.pid);
        bool has_jvm = process_finder_has_jvm_dll(cand.pid);

        std::cout << "       x64: " << (is_x64 ? "✓" : "✗")
                  << "  Acesso: " << (has_priv ? "✓" : "△")
                  << "  JVM: " << (has_jvm ? "✓" : "✗") << "\n";
    }

    std::cout << "\n[+] Primeira opção (Priority 0) recomendada: PID "
              << candidates[0].pid << "\n";

    // Se múltiplos candidatos, avisar
    if (error == PF_MULTIPLE_CANDIDATES) {
        std::cout << "[!] Use: injector.exe --inject " << candidates[0].pid
                  << " <dll_path> para injetar na primeira opção\n";
    }
}

void cmd_inject(const std::string& pid_str, const std::string& dll_path) {
    std::cout << "\n[*] Fase 2: Carregamento de DLL Nativa\n";

    // Parse PID
    DWORD pid = 0;
    try {
        pid = std::stoul(pid_str);
    } catch (...) {
        std::cout << "[!] PID invalido: " << pid_str << "\n";
        return;
    }

    std::cout << "[*] Parametros:\n"
              << "    PID: " << pid << "\n"
              << "    DLL: " << dll_path << "\n";

    // Fase 1: Validar que processo alvo existe e eh x64
    std::cout << "\n[*] Validando processo alvo...\n";

    if (!process_finder_is_x64(pid)) {
        std::cout << "[!] Processo nao eh x64\n";
        return;
    }
    std::cout << "[+] Processo eh x64\n";

    if (!process_finder_has_jvm_dll(pid)) {
        std::cout << "[!] Processo nao tem jvm.dll (nao eh Java?)\n";
        return;
    }
    std::cout << "[+] Processo tem jvm.dll\n";

    // Fase 2: Injetar DLL
    std::cout << "\n[*] Injetando DLL...\n";

    DllInjectorResult result = dll_injector_load(pid, dll_path, 5000);

    std::cout << "[*] Resultado: 0x" << std::hex << result.error << std::dec << "\n"
              << "[*] Mensagem: " << result.error_msg << "\n";

    if (result.error == DI_OK) {
        std::cout << "[+] DLL injetada com sucesso!\n"
                  << "[+] Handle remoto: 0x" << std::hex << (uintptr_t)result.remote_handle << std::dec << "\n";
    } else {
        std::cout << "[!] Falha na injecao\n";

        // Tentar com privilegios minimos como fallback
        if (result.error == DI_ACCESS_DENIED) {
            std::cout << "\n[*] Tentando com privilegios minimos...\n";
            DllInjectorResult result2 = dll_injector_load_minimal_privileges(pid, dll_path, 5000);
            std::cout << "[*] Resultado: 0x" << std::hex << result2.error << std::dec << "\n"
                      << "[*] Mensagem: " << result2.error_msg << "\n";

            if (result2.error == DI_OK) {
                std::cout << "[+] Sucesso com privilegios minimos!\n";
            }
        }
    }
}

void cmd_test() {
    std::cout << "\n[*] Rodando testes de descoberta de processo...\n";

    // TEST 1: Buscar "java"
    std::cout << "\n--- TEST 1: Buscar 'java' ---\n";
    auto [err1, cand1] = process_finder_search("java", true);
    std::cout << "Resultado: 0x" << std::hex << err1 << std::dec << " (" << cand1.size() << " candidatos)\n";

    // TEST 2: Buscar "minecraft"
    std::cout << "\n--- TEST 2: Buscar 'minecraft' ---\n";
    auto [err2, cand2] = process_finder_search("minecraft", true);
    std::cout << "Resultado: 0x" << std::hex << err2 << std::dec << " (" << cand2.size() << " candidatos)\n";
    if (!cand2.empty()) {
        for (const auto& c : cand2) {
            std::cout << "  - PID " << c.pid << " (" << c.name << ")\n";
        }
    }

    // TEST 3: Validação x64 do próprio processo
    std::cout << "\n--- TEST 3: Validação x64 (self) ---\n";
    DWORD my_pid = GetCurrentProcessId();
    bool is_x64 = process_finder_is_x64(my_pid);
    std::cout << "Processo PID " << my_pid << " é x64: " << (is_x64 ? "SIM" : "NÃO") << "\n";

    // TEST 4: Busca por PID específico
    std::cout << "\n--- TEST 4: Buscar por PID específico ---\n";
    auto [err4, cand4] = process_finder_search(std::to_string(my_pid), false);
    std::cout << "Resultado buscando PID " << my_pid << ": 0x" << std::hex << err4 << std::dec
              << " (" << cand4.size() << " candidatos)\n";

    std::cout << "\n[+] Testes concluídos.\n";
}

int main(int argc, char* argv[]) {
    print_header();

    if (argc < 2) {
        print_usage();
        return 0;
    }

    std::string cmd = argv[1];

    if (cmd == "--help" || cmd == "-h") {
        print_usage();
        return 0;
    }
    else if (cmd == "--test") {
        cmd_test();
        return 0;
    }
    else if (cmd == "--find") {
        if (argc < 3) {
            std::cout << "[!] Faltou argumento: injector.exe --find <hint>\n";
            return 1;
        }
        cmd_find(argv[2]);
        return 0;
    }
    else if (cmd == "--inject") {
        if (argc < 4) {
            std::cout << "[!] Faltou argumento: injector.exe --inject <pid> <dll_path>\n";
            std::cout << "\nExemplo:\n"
                      << "  injector.exe --inject 12345 C:\\client-native.dll\n";
            return 1;
        }
        cmd_inject(argv[2], argv[3]);
        return 0;
    }
    else {
        std::cout << "[!] Comando desconhecido: " << cmd << "\n";
        print_usage();
        return 1;
    }
}
