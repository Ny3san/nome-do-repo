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

static std::string get_exe_dir() {
    char buf[MAX_PATH];
    DWORD n = GetModuleFileNameA(nullptr, buf, MAX_PATH);
    if (n == 0 || n >= MAX_PATH) return ".";
    std::string path(buf, n);
    size_t pos = path.find_last_of("\\/");
    return (pos != std::string::npos) ? path.substr(0, pos) : ".";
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

void print_header() {
    std::cout << "\n"
              << "=================================================\n"
              << "  Dir Client Injector v2.0\n"
              << "=================================================\n\n";
}

void print_usage() {
    std::cout << "Uso:\n\n"
              << "  injector.exe              Modo automatico: acha Minecraft e injeta\n"
              << "  injector.exe --find       Busca processos Java/Minecraft\n"
              << "  injector.exe --test       Testes de descoberta de processo\n"
              << "  injector.exe --help       Mostra esta ajuda\n\n"
              << "No modo automatico, o injector:\n"
              << "  1. Busca javaw.exe com jvm.dll (Minecraft)\n"
              << "  2. Injeta client-native.dll (do mesmo diretorio)\n"
              << "  3. Aguarda UI_READY rc=0 (timeout 15s)\n\n";
}

int watch_log(DWORD pid, const std::wstring& logPath) {
    const std::string logPathUtf8 = wide_to_utf8(logPath);
    uint64_t offset = file_size_of(logPath);

    DWORD timeout_ms = 15000;
    {
        wchar_t envTimeout[32];
        DWORD n = GetEnvironmentVariableW(L"LOCALCLIENT_READY_TIMEOUT_MS", envTimeout, 32);
        if (n > 0 && n < 32) {
            long parsed = wcstol(envTimeout, nullptr, 10);
            if (parsed > 0 && parsed <= 120000) timeout_ms = (DWORD)parsed;
        }
    }

    std::cout << "[*] Aguardando bootstrap (timeout " << timeout_ms / 1000 << "s)...\n";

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
        std::cout << "    phase=" << phase << " rc=" << rc << "\n";
        if ((phase == "UI_READY" || phase == "INJECT_DONE") && rc == 0) success = true;
        if (rc != 0 && phase != "WINDOW_TRANSFORM") {
            lastErrorPhase = phase;
            lastErrorRc = rc;
            lastErrorLine = line;
        }
    };

    while (!success && (GetTickCount() - startTick) < timeout_ms) {
        uint64_t size = file_size_of(logPath);
        if (size < offset) offset = 0;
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

    std::cout << "\n========================================\n";
    if (success) {
        std::cout << "  SUCESSO - Dir Client ativo!\n";
        std::cout << "  Use Right Shift para abrir o menu.\n";
    } else {
        std::cout << "  FALHA - bootstrap nao completou\n";
        if (havePhase)
            std::cout << "  Ultima fase: " << lastPhase << " rc=" << lastRc << "\n";
        if (!lastErrorPhase.empty())
            std::cout << "  Erro: phase=" << lastErrorPhase << " rc=" << lastErrorRc << "\n";
        std::cout << "  Log: " << logPathUtf8 << "\n";
    }
    std::cout << "========================================\n";

    return success ? 0 : 1;
}

int cmd_auto() {
    std::string dir = get_exe_dir();
    std::string dll_path = dir + "\\client-native.dll";

    DWORD attribs = GetFileAttributesA(dll_path.c_str());
    if (attribs == INVALID_FILE_ATTRIBUTES) {
        std::cout << "[!] client-native.dll nao encontrada em:\n    " << dll_path << "\n";
        std::cout << "[!] Coloque injector.exe na mesma pasta que client-native.dll\n";
        return 1;
    }
    std::cout << "[+] DLL: " << dll_path << "\n";

    std::cout << "[*] Buscando Minecraft (javaw.exe com jvm.dll)...\n";

    auto [error, candidates] = process_finder_search("minecraft", true);

    if (candidates.empty()) {
        auto [err2, cand2] = process_finder_search("java", true);
        if (!cand2.empty()) {
            candidates = std::move(cand2);
            error = err2;
        }
    }

    if (candidates.empty()) {
        std::cout << "\n[!] Minecraft nao encontrado.\n"
                  << "[!] Abra o Minecraft primeiro, entre em um mundo, e rode novamente.\n";
        return 1;
    }

    DWORD pid = candidates[0].pid;
    std::cout << "[+] Encontrado: PID " << pid << " (" << candidates[0].name << ")\n";

    if (!process_finder_is_x64(pid)) {
        std::cout << "[!] Processo nao eh x64.\n";
        return 1;
    }

    const std::wstring logPath = runtime_log_path();

    std::cout << "[*] Injetando DLL...\n";
    DllInjectorResult result = dll_injector_load(pid, dll_path, 5000);
    if (result.error == DI_ACCESS_DENIED) {
        std::cout << "[!] Acesso negado, tentando privilegios minimos...\n";
        result = dll_injector_load_minimal_privileges(pid, dll_path, 5000);
    }

    if (result.error != DI_OK) {
        std::cout << "[!] Falha na injecao: " << result.error_msg << "\n";
        if (result.error == DI_ACCESS_DENIED)
            std::cout << "[!] Tente rodar como Administrador.\n";
        return 1;
    }

    std::cout << "[+] DLL injetada! Aguardando bootstrap...\n\n";
    return watch_log(pid, logPath);
}

void cmd_find() {
    std::cout << "[*] Buscando processos Java...\n\n";

    const char* hints[] = { "minecraft", "java" };
    std::vector<DWORD> seen;
    bool found_any = false;

    for (const char* hint : hints) {
        auto [error, candidates] = process_finder_search(hint, true);
        for (const auto& cand : candidates) {
            if (std::find(seen.begin(), seen.end(), cand.pid) != seen.end()) continue;
            seen.push_back(cand.pid);

            bool is_x64 = process_finder_is_x64(cand.pid);
            bool has_priv = process_finder_check_privileges(cand.pid);
            bool has_jvm = process_finder_has_jvm_dll(cand.pid);

            std::cout << "  PID " << std::setw(6) << cand.pid
                      << "  " << cand.name
                      << "  x64:" << (is_x64 ? "sim" : "nao")
                      << "  acesso:" << (has_priv ? "sim" : "nao")
                      << "  jvm:" << (has_jvm ? "sim" : "nao") << "\n";
            found_any = true;
        }
    }

    if (!found_any)
        std::cout << "  Nenhum processo Java encontrado.\n";
}

void cmd_test() {
    std::cout << "[*] Rodando testes de descoberta de processo...\n";

    std::cout << "\n--- Buscar 'java' ---\n";
    auto [err1, cand1] = process_finder_search("java", true);
    std::cout << "Resultado: 0x" << std::hex << err1 << std::dec << " (" << cand1.size() << " candidatos)\n";

    std::cout << "\n--- Buscar 'minecraft' ---\n";
    auto [err2, cand2] = process_finder_search("minecraft", true);
    std::cout << "Resultado: 0x" << std::hex << err2 << std::dec << " (" << cand2.size() << " candidatos)\n";
    for (const auto& c : cand2)
        std::cout << "  - PID " << c.pid << " (" << c.name << ")\n";

    std::cout << "\n--- Validacao x64 (self) ---\n";
    DWORD my_pid = GetCurrentProcessId();
    std::cout << "PID " << my_pid << " x64: " << (process_finder_is_x64(my_pid) ? "SIM" : "NAO") << "\n";

    std::cout << "\n[+] Testes concluidos.\n";
}

int main(int argc, char* argv[]) {
    print_header();

    if (argc < 2) {
        int rc = cmd_auto();
        std::cout << "\nPressione Enter para fechar...";
        std::cin.get();
        return rc;
    }

    std::string cmd = argv[1];

    if (cmd == "--help" || cmd == "-h") {
        print_usage();
    } else if (cmd == "--find") {
        cmd_find();
    } else if (cmd == "--test") {
        cmd_test();
    } else {
        std::cout << "[!] Comando desconhecido: " << cmd << "\n";
        print_usage();
        return 1;
    }

    return 0;
}
