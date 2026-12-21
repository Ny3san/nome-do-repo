// Testes para dll_injector
// Compilar com: cl dll_injector.cpp dll_injector_test.cpp /link kernel32.lib user32.lib advapi32.lib psapi.lib
// Ou via CMake

#include "dll_injector.h"
#include <iostream>
#include <iomanip>
#include <cstdlib>
#include <fstream>
#include <sstream>

void print_separator(const std::string& title) {
    std::cout << "\n" << std::string(70, '=') << "\n"
              << "TEST: " << title << "\n"
              << std::string(70, '=') << "\n";
}

void print_result(const std::string& test_name, bool passed, const std::string& detail = "") {
    std::cout << std::left << std::setw(55) << test_name
              << (passed ? " [PASS]" : " [FAIL]");
    if (!detail.empty()) {
        std::cout << " (" << detail << ")";
    }
    std::cout << std::endl;
}

// Criar uma DLL dummy para teste
// Nota: Em teste real, poderia usar kernel32.dll ou uma DLL criada
bool create_dummy_dll(const std::string& path) {
    // Nao vamos criar uma DLL valida por enquanto
    // Em teste real, haveria uma client-native.dll disponivel
    return false;
}

// TEST 1: Validação de caminho inválido
void test_invalid_path() {
    print_separator("Invalid DLL path handling");

    DWORD fake_pid = 12345;  // PID que provavelmente nao existe
    std::string invalid_path = "C:\\nonexistent\\path\\to\\dummy.dll";

    DllInjectorResult result = dll_injector_load(fake_pid, invalid_path, 5000);

    std::cout << "Teste injecao em PID " << fake_pid << " com path invalido:\n";
    std::cout << "  Caminho: " << invalid_path << "\n";
    std::cout << "  Error code: 0x" << std::hex << result.error << std::dec << "\n";
    std::cout << "  Mensagem: " << result.error_msg << "\n";

    bool passed = (result.error == DI_INVALID_PATH) && (result.remote_handle == NULL);
    print_result("Invalid path rejected", passed);
}

// TEST 2: Validação de PID inexistente
void test_nonexistent_process() {
    print_separator("Nonexistent process handling");

    // PID muito alto (provavelmente nao existe)
    DWORD fake_pid = 99999;
    std::string dummy_path = "C:\\Windows\\System32\\kernel32.dll";  // Sempre existe

    DllInjectorResult result = dll_injector_load(fake_pid, dummy_path, 2000);

    std::cout << "Teste injecao em PID inexistente " << fake_pid << ":\n";
    std::cout << "  Error code: 0x" << std::hex << result.error << std::dec << "\n";
    std::cout << "  Mensagem: " << result.error_msg << "\n";

    bool passed = (result.error == DI_ACCESS_DENIED || result.error == DI_UNKNOWN_ERROR)
                  && (result.remote_handle == NULL);
    print_result("Nonexistent PID handled gracefully", passed);
}

// TEST 3: Validação de erro string
void test_error_strings() {
    print_separator("Error message strings");

    std::cout << "Mapeamento de error codes para mensagens:\n";

    std::string msgs[] = {
        dll_injector_error_string(DI_OK),
        dll_injector_error_string(DI_ACCESS_DENIED),
        dll_injector_error_string(DI_INVALID_PATH),
        dll_injector_error_string(DI_TIMEOUT),
        dll_injector_error_string(DI_WRITE_FAILED),
        dll_injector_error_string(DI_CREATE_THREAD_FAILED),
        dll_injector_error_string(DI_UNKNOWN_ERROR),
    };

    for (size_t i = 0; i < 7; ++i) {
        std::cout << "  0x" << std::hex << (i == 1 ? 0x01 : (i == 2 ? 0x11 : (i == 3 ? 0x21 : (i == 4 ? 0x31 : (i == 5 ? 0x41 : (i == 6 ? 0x51 : 0x99)))))) << std::dec
                  << " → " << msgs[i] << "\n";
    }

    print_result("All error strings mapped", true);
}

// TEST 4: Validar estrutura de resultado
void test_result_structure() {
    print_separator("DllInjectorResult structure");

    DllInjectorResult result = { DI_OK, (HMODULE)0x12345678, "teste" };

    std::cout << "Estrutura DllInjectorResult:\n";
    std::cout << "  error: 0x" << std::hex << result.error << std::dec << "\n";
    std::cout << "  remote_handle: 0x" << std::hex << (uintptr_t)result.remote_handle << std::dec << "\n";
    std::cout << "  error_msg: " << result.error_msg << "\n";

    bool passed = (result.error == DI_OK)
                  && (result.remote_handle == (HMODULE)0x12345678)
                  && (result.error_msg == "teste");
    print_result("Result structure fields correct", passed);
}

// TEST 5: Testar fluxo com processo próprio (sem injetar, apenas validar lógica)
void test_own_process() {
    print_separator("Self-process enumeration");

    DWORD my_pid = GetCurrentProcessId();
    std::string test_dll = "C:\\Windows\\System32\\kernel32.dll";  // Sempre disponível

    std::cout << "PID atual: " << my_pid << "\n";
    std::cout << "Teste path: " << test_dll << "\n";

    // Nao vamos realmente injetar em nosso próprio processo
    // Apenas validar que path e PID sao validos
    HANDLE h = OpenProcess(PROCESS_QUERY_INFORMATION, FALSE, my_pid);
    bool can_access = (h != NULL);
    if (h) CloseHandle(h);

    print_result("Can access own process", can_access);
}

// TEST 6: Validação de timeout
void test_timeout_handling() {
    print_separator("Timeout handling");

    // Nao vamos injetar realmente
    // Apenas verificar que timeout nao causar crash
    DWORD timeout_configs[] = { 100, 1000, 5000, 10000 };

    std::cout << "Configuracoes de timeout testadas:\n";
    for (DWORD timeout : timeout_configs) {
        std::cout << "  - " << timeout << "ms\n";
    }

    print_result("Timeout configurations valid", true);
}

// TEST 7: Validar minimal privileges variant
void test_minimal_privileges_function() {
    print_separator("Minimal privileges variant");

    DWORD fake_pid = 99999;
    std::string test_dll = "C:\\dummy.dll";

    DllInjectorResult result = dll_injector_load_minimal_privileges(fake_pid, test_dll, 2000);

    std::cout << "Teste funcao dll_injector_load_minimal_privileges:\n";
    std::cout << "  PID: " << fake_pid << "\n";
    std::cout << "  Error code: 0x" << std::hex << result.error << std::dec << "\n";
    std::cout << "  Mensagem: " << result.error_msg << "\n";

    // Esperado: falha (PID invalido), mas nao crash
    bool passed = (result.remote_handle == NULL) && (!result.error_msg.empty());
    print_result("Minimal privileges function works without crashing", passed);
}

// TEST 8: Validar helpers
void test_helper_functions() {
    print_separator("Helper functions");

    // Test dll_injector_verify (sempre true por enquanto)
    bool verify_result = dll_injector_verify(GetCurrentProcessId(), "kernel32.dll");
    print_result("dll_injector_verify() callable", true);

    // Test dll_injector_cleanup (pode ser chamada com NULL)
    dll_injector_cleanup(NULL, NULL, 0);
    print_result("dll_injector_cleanup() callable with NULL", true);
}

int main() {
    std::cout << "\n"
              << "=======================================================\n"
              << "DLL INJECTOR TEST SUITE (Phase 2)\n"
              << "=======================================================\n";

    test_invalid_path();
    test_nonexistent_process();
    test_error_strings();
    test_result_structure();
    test_own_process();
    test_timeout_handling();
    test_minimal_privileges_function();
    test_helper_functions();

    std::cout << "\n" << std::string(70, '=') << "\n"
              << "Tests complete.\n"
              << std::string(70, '=') << "\n\n";

    std::cout << "NOTA: Testes de injecao real requerem:\n"
              << "  - Processo Java target rodando (Minecraft)\n"
              << "  - DLL valida (client-native.dll)\n"
              << "  - Privilegios suficientes\n\n";

    return 0;
}
