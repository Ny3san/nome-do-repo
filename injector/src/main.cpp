#include "process_finder.h"
#include "dll_injector.h"
#include <iostream>
#include <iomanip>
#include <cstring>
#include <cctype>
#include <cstdio>
#include <cstdint>
#include <string>
#include <fstream>
#include <algorithm>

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
              << "  --inject <pid> <dll>  Injeta DLL e aguarda UI_READY rc=0 (timeout 15s)\n"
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

        bool is_x64 = process_finder_is_x64(cand.pid);
        bool has_priv = process_finder_check_privileges(cand.pid);
        bool has_jvm = process_finder_has_jvm_dll(cand.pid);

        std::cout << "       x64: " << (is_x64 ? "✓" : "✗")
                  << "  Acesso: " << (has_priv ? "✓" : "△")
                  << "  JVM: " << (has_jvm ? "✓" : "✗") << "\n";
    }

    std::cout << "\n[+] Primeira opção (Priority 0) recomendada: PID "
              << candidates[0].pid << "\n";

    if (error == PF_MULTIPLE_CANDIDATES) {
        std::cout << "[!] Use: injector.exe --inject " << candidates[0].pid
                  << " <dll_path> para injetar na primeira opção\n";
    }
}

static std::wstring runtime_log_path() {
    wchar_t buf[1024];
    DWORD n = GetEnvironmentVariableW(L"LOCALCLIENT_RUNTIME_LOG", buf, 1024);
    if (n > 0 && n < 1024) return std::wstring(buf, n);
    wchar_t base[MAX_PATH];
    DWORD m = GetEnvironmentVariableW(L"LOCALAPPDATA", base, MAX_PATH);
    if (m > 0 && m < MAX_PATH) {
        std::wstring path(base, m);
        path += L"\\LocalClient\\runtime.log";
        return path;
    }
    return L"runtime.log";
}

static std::string wide_to_utf8(const std::wstring& w) {
    if (w.empty()) return {};
    int len = WideCharToMultiByte(CP_UTF8, 0, w.c_str(), (int)w.size(), nullptr, 0, nullptr, nullptr);
    if (len <= 0) return {};
    std::string out((size_t)len, '\0');
    WideCharToMultiByte(CP_UTF8, 0, w.c_str(), (int)w.size(), &out[0], len, nullptr, nullptr);
    return out;
}

static uint64_t file_size_of(const std::wstring& path) {
    WIN32_FILE_ATTRIBUTE_DATA data{};
    if (!GetFileAttributesExW(path.c_str(), GetFileExInfoStandard, &data)) return 0;
    return ((uint64_t)data.nFileSizeHigh << 32) | (uint64_t)data.nFileSizeLow;
}

static bool parse_log_event(const std::string& line, std::string& phase, int& rc) {
    size_t p = line.find("phase=");
    while (p != std::string::npos) {
        size_t s = p + 6;
        size_t e = s;
        while (e < line.size() && (std::isalnum((unsigned char)line[e]) || line[e] == '_')) ++e;
        if (e > s) {
            size_t r = line.find("rc=", e);
            if (r != std::string::npos) {
                // Between phase name and rc= only whitespace is expected.
                bool only_space = true;
                for (size_t i = e; i < r; ++i) {
                    if (!std::isspace((unsigned char)line[i])) { only_space = false; break; }
                }
                if (only_space) {
                    int value = 0;
                    if (sscanf(line.c_str() + r + 3, "%d", &value) == 1) {
                        phase = line.substr(s, e - s);
                        rc = value;
                        return true;
                    }
                }
            }
        }
        p = line.find("phase=", p + 6);
    }
    return false;
}

int cmd_inject(const std::string& pid_str, const std::string& dll_path) {
    std::cout << "\n[*] Fase 2: Carregamento de DLL Nativa\n";

    DWORD pid = 0;
    try {
        pid = std::stoul(pid_str);
    } catch (...) {
        std::cout << "[!] PID invalido: " << pid_str << "\n";
        return 1;
    }

    std::cout << "[*] Parametros:\n"
              << "    PID: " << pid << "\n"
              << "    DLL: " << dll_path << "\n";

    std::cout << "\n[*] Validando processo alvo...\n";
    if (!process_finder_is_x64(pid)) {
        std::cout << "[!] Processo nao eh x64\n";
        return 1;
    }
    std::cout << "[+] Processo eh x64\n";
    if (!process_finder_has_jvm_dll(pid)) {
        std::cout << "[!] Processo nao tem jvm.dll (nao eh Java?)\n";
        return 1;
    }
    std::cout << "[+] Processo tem jvm.dll\n";

    const std::wstring logPath = runtime_log_path();
    const std::string logPathUtf8 = wide_to_utf8(logPath);
    uint64_t offset = file_size_of(logPath);

    std::cout << "\n[*] Injetando DLL...\n";
    DllInjectorResult result = dll_injector_load(pid, dll_path, 5000);
    if (result.error == DI_ACCESS_DENIED) {
        std::cout << "[!] Acesso negado; tentando com privilegios minimos...\n";
        DllInjectorResult result2 = dll_injector_load_minimal_privileges(pid, dll_path, 5000);
        result = result2;
    }

    std::cout << "[*] Resultado: 0x" << std::hex << result.error << std::dec << "\n"
              << "[*] Mensagem: " << result.error_msg << "\n";
    if (result.error != DI_OK) {
        std::cout << "\n========== RESUMO DA INJECAO ==========\n"
                  << "PID: " << pid << "\n"
                  << "Status da injecao DLL: FALHA (0x" << std::hex << result.error << std::dec << ")\n"
                  << "Ultima fase: (nenhuma - DLL nao carregada)\n"
                  << "Codigo rc: n/a\n"
                  << "Log: " << logPathUtf8 << "\n";
        return 1;
    }
    std::cout << "[+] DLL injetada com sucesso! Handle remoto: 0x"
              << std::hex << (uintptr_t)result.remote_handle << std::dec << "\n";

    DWORD timeout_ms = 15000;
    {
        wchar_t envTimeout[32];
        DWORD n = GetEnvironmentVariableW(L"LOCALCLIENT_READY_TIMEOUT_MS", envTimeout, 32);
        if (n > 0 && n < 32) {
            long parsed = wcstol(envTimeout, nullptr, 10);
            if (parsed > 0 && parsed <= 120000) timeout_ms = (DWORD)parsed;
        }
    }

    std::cout << "[*] Aguardando UI_READY rc=0 em runtime.log (timeout " << timeout_ms << " ms)...\n";

    const DWORD startTick = GetTickCount();
    std::string pending;
    std::string lastPhase;
    int lastRc = 0;
    bool havePhase = false;
    bool success = false;
    std::string lastErrorPhase;
    int lastErrorRc = 0;
    std::string lastErrorLine;

    auto process_line = [&](const std::string& line) {
        std::string phase;
        int rc = 0;
        if (!parse_log_event(line, phase, rc)) return;
        lastPhase = phase;
        lastRc = rc;
        havePhase = true;
        std::cout << "[log] phase=" << phase << " rc=" << rc << "\n";
        if (phase == "UI_READY" && rc == 0) success = true;
        if (rc != 0 && phase != "WINDOW_TRANSFORM") {
            lastErrorPhase = phase;
            lastErrorRc = rc;
            lastErrorLine = line;
        }
    };

    while (!success && (GetTickCount() - startTick) < timeout_ms) {
        uint64_t size = file_size_of(logPath);
        if (size < offset) offset = 0; // log rotated/truncated
        if (size > offset) {
            FILE* f = _wfopen(logPath.c_str(), L"rb");
            if (f) {
                _fseeki64(f, (__int64)offset, SEEK_SET);
                std::string chunk((size_t)(size - offset), '\0');
                size_t got = fread(&chunk[0], 1, chunk.size(), f);
                fclose(f);
                chunk.resize(got);
                offset += got;
                pending += chunk;
                size_t nl;
                while ((nl = pending.find('\n')) != std::string::npos) {
                    std::string line = pending.substr(0, nl);
                    pending.erase(0, nl + 1);
                    if (!line.empty() && line.back() == '\r') line.pop_back();
                    process_line(line);
                }
            }
        }
        if (success) break;
        Sleep(150);
    }
    if (!pending.empty() && !success) {
        if (pending.back() == '\r') pending.pop_back();
        process_line(pending);
    }

    std::cout << "\n========== RESUMO DA INJECAO ==========\n"
              << "PID: " << pid << "\n"
              << "Status da injecao DLL: OK (handle 0x"
              << std::hex << (uintptr_t)result.remote_handle << std::dec << ")\n"
              << "Status da UI: " << (success ? "SUCESSO - UI_READY rc=0" : "FALHA - UI_READY rc=0 nao atingido") << "\n"
              << "Ultima fase: " << (havePhase ? lastPhase : std::string("(nenhuma)")) << "\n"
              << "Codigo rc: " << (havePhase ? std::to_string(lastRc) : std::string("n/a")) << "\n";
    if (!success && !lastErrorPhase.empty()) {
        std::cout << "Ultimo erro: phase=" << lastErrorPhase << " rc=" << lastErrorRc << "\n";
        std::cout << "Linha do log: " << lastErrorLine << "\n";
    }
    std::cout << "Log: " << logPathUtf8 << "\n"
              << "=======================================\n";

    if (!success) {
        std::cout << "[!] Falha: UI_READY rc=0 nao foi atingido em " << timeout_ms << " ms.\n";
        return 1;
    }
    std::cout << "[+] Sucesso: ponte Java carregada e painel pronto (UI_READY rc=0).\n";
    return 0;
}

void cmd_test() {
    std::cout << "\n[*] Rodando testes de descoberta de processo...\n";

    std::cout << "\n--- TEST 1: Buscar 'java' ---\n";
    auto [err1, cand1] = process_finder_search("java", true);
    std::cout << "Resultado: 0x" << std::hex << err1 << std::dec << " (" << cand1.size() << " candidatos)\n";

    std::cout << "\n--- TEST 2: Buscar 'minecraft' ---\n";
    auto [err2, cand2] = process_finder_search("minecraft", true);
    std::cout << "Resultado: 0x" << std::hex << err2 << std::dec << " (" << cand2.size() << " candidatos)\n";
    if (!cand2.empty()) {
        for (const auto& c : cand2) {
            std::cout << "  - PID " << c.pid << " (" << c.name << ")\n";
        }
    }

    std::cout << "\n--- TEST 3: Validação x64 (self) ---\n";
    DWORD my_pid = GetCurrentProcessId();
    bool is_x64 = process_finder_is_x64(my_pid);
    std::cout << "Processo PID " << my_pid << " é x64: " << (is_x64 ? "SIM" : "NÃO") << "\n";

    std::cout << "\n--- TEST 4: Busca por PID específico ---\n";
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
        return cmd_inject(argv[2], argv[3]);
    }
    else {
        std::cout << "[!] Comando desconhecido: " << cmd << "\n";
        print_usage();
        return 1;
    }
}
