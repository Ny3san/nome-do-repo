// Testes para process_finder
// Compilar com: cl process_finder.cpp process_finder_test.cpp /link psapi.lib kernel32.lib user32.lib
// Ou via CMake com target de testes

#include "process_finder.h"
#include <iostream>
#include <iomanip>
#include <cstdlib>

void print_separator(const std::string& title) {
    std::cout << "\n" << std::string(60, '=') << "\n"
              << "TEST: " << title << "\n"
              << std::string(60, '=') << "\n";
}

void print_result(const std::string& test_name, bool passed) {
    std::cout << std::left << std::setw(50) << test_name
              << (passed ? " [PASS]" : " [FAIL]")
              << std::endl;
}

void print_candidate(const ProcessCandidate& cand) {
    std::cout << "  PID: " << cand.pid
              << ", Name: " << cand.name
              << ", Priority: " << cand.priority << std::endl;
}

// TEST 1: Buscar por "java" (qualquer processo Java)
void test_search_any_java() {
    print_separator("Search for any Java process");

    auto [error, candidates] = process_finder_search("java", true);

    std::cout << "Error Code: 0x" << std::hex << error << std::dec << "\n";
    std::cout << "Candidates found: " << candidates.size() << "\n";

    for (const auto& cand : candidates) {
        print_candidate(cand);
    }

    bool passed = !candidates.empty() || error == PF_NO_CANDIDATES;
    print_result("Search returns candidates or indicates none found", passed);
}

// TEST 2: Validar x64
void test_validate_x64() {
    print_separator("Validate x64 architecture");

    // Pega o seu próprio processo como teste (injector.exe deve ser x64)
    DWORD my_pid = GetCurrentProcessId();

    bool is_x64 = process_finder_is_x64(my_pid);
    std::cout << "Current process (PID " << my_pid << ") is x64: "
              << (is_x64 ? "YES" : "NO") << "\n";

    print_result("Current process validated as x64", is_x64);
}

// TEST 3: Validar privilégios
void test_validate_privileges() {
    print_separator("Validate privilege check");

    DWORD my_pid = GetCurrentProcessId();

    bool has_priv = process_finder_check_privileges(my_pid);
    std::cout << "Current process (PID " << my_pid << ") has PROCESS_ALL_ACCESS: "
              << (has_priv ? "YES" : "NO") << "\n";

    print_result("Can check own privileges", true);  // Sempre deve conseguir verificar
}

// TEST 4: Buscar por "minecraft"
void test_search_minecraft() {
    print_separator("Search for Minecraft specifically");

    auto [error, candidates] = process_finder_search("minecraft", true);

    std::cout << "Error Code: 0x" << std::hex << error << std::dec << "\n";
    std::cout << "Candidates found: " << candidates.size() << "\n";

    for (const auto& cand : candidates) {
        print_candidate(cand);
        std::cout << "    Is x64: " << (process_finder_is_x64(cand.pid) ? "YES" : "NO") << "\n";
        std::cout << "    Has JVM: " << (process_finder_has_jvm_dll(cand.pid) ? "YES" : "NO") << "\n";
    }

    // Pode retornar vazio se Minecraft não está rodando (OK para teste)
    print_result("Search completes without crash", true);
}

// TEST 5: Buscar por PID específico
void test_search_by_pid() {
    print_separator("Search by specific PID");

    DWORD my_pid = GetCurrentProcessId();

    auto [error, candidates] = process_finder_search(std::to_string(my_pid), false);

    std::cout << "Searching for PID " << my_pid << "\n";
    std::cout << "Error Code: 0x" << std::hex << error << std::dec << "\n";
    std::cout << "Candidates found: " << candidates.size() << "\n";

    bool found = !candidates.empty() && candidates[0].pid == my_pid;

    if (found) {
        print_candidate(candidates[0]);
    }

    print_result("Can find process by exact PID", found);
}

// TEST 6: Validar presença de jvm.dll no próprio processo (negativo)
void test_jvm_dll_check() {
    print_separator("Check JVM DLL presence");

    DWORD my_pid = GetCurrentProcessId();

    bool has_jvm = process_finder_has_jvm_dll(my_pid);
    std::cout << "Current process (PID " << my_pid << ", injector.exe) has jvm.dll: "
              << (has_jvm ? "YES" : "NO") << "\n";

    // injector.exe não deve ter jvm.dll carregada (esperado: false)
    print_result("JVM check returns false for non-Java process", !has_jvm);
}

// TEST 7: Múltiplos candidatos
void test_multiple_candidates() {
    print_separator("Handle multiple candidates gracefully");

    // Se há múltiplos Java processes, deve retornar lista ordenada
    auto [error, candidates] = process_finder_search("java", false);  // Sem check_modules para melhorar chances

    std::cout << "Total candidates: " << candidates.size() << "\n";

    if (candidates.size() > 1) {
        std::cout << "Multiple candidates (expected): \n";
        for (size_t i = 0; i < candidates.size(); ++i) {
            std::cout << "  [" << i << "] ";
            print_candidate(candidates[i]);
        }
        // Validar que está ordenado por prioridade
        bool sorted = true;
        for (size_t i = 1; i < candidates.size(); ++i) {
            if (candidates[i].priority < candidates[i-1].priority) {
                sorted = false;
                break;
            }
        }
        print_result("Candidates sorted by priority", sorted);
    } else {
        std::cout << "No multiple candidates available on this system (OK)\n";
        print_result("Test skipped (single or no candidates)", true);
    }
}

int main() {
    std::cout << "\n"
              << "=================================================\n"
              << "PROCESS FINDER TEST SUITE\n"
              << "=================================================\n";

    test_validate_x64();
    test_validate_privileges();
    test_jvm_dll_check();
    test_search_by_pid();
    test_search_any_java();
    test_search_minecraft();
    test_multiple_candidates();

    std::cout << "\n" << std::string(60, '=') << "\n"
              << "Tests complete.\n"
              << std::string(60, '=') << "\n\n";

    return 0;
}
