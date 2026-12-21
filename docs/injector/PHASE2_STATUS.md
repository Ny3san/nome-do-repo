# Fase 2: Carregamento de DLL Nativa — Status de Implementação

**Data:** 2026-12-20  
**Status:** ✅ Implementação Completa (Pronto para Testes)

---

## Entregáveis Completados

### 1. **dll_injector.h** ✅
API completa com 6 funções:
- `dll_injector_load()` — Carregamento padrão
- `dll_injector_load_minimal_privileges()` — Fallback com privilégios reduzidos
- `dll_injector_cleanup()` — Limpeza manual de memória remota
- `dll_injector_verify()` — Validação pós-injeção
- `dll_injector_error_string()` — Mensagens de erro

Struct `DllInjectorResult`:
```cpp
struct DllInjectorResult {
    DWORD error;
    HMODULE remote_handle;
    std::string error_msg;
};
```

### 2. **dll_injector.cpp** ✅
Implementação completa de **8 passos**:

```cpp
1. OpenProcess()           // Com fallback em privilégios mínimos
2. VirtualAllocEx()        // Aloca memória no processo remoto
3. WriteProcessMemory()    // Escreve caminho da DLL (UTF-16 LE)
4. GetProcAddress()        // Obtém endereço de LoadLibraryW
5. CreateRemoteThread()    // Cria thread remota
6. WaitForSingleObject()   // Aguarda conclusão com timeout
7. GetExitCodeThread()     // Obtém HMODULE retornado
8. VirtualFreeEx()         // Libera memória
```

**Decisões técnicas:**
- ✅ Validação prévia do caminho (arquivo deve existir)
- ✅ Conversão UTF-8 → UTF-16 LE para LoadLibraryW
- ✅ Duas variantes: padrão e minimal-privileges
- ✅ Timeout configurável (default: 5s)
- ✅ Mensagens de erro descritivas

### 3. **main.cpp** ✅ (Atualizado)
Integração com CLI:
- Novo comando: `--inject <pid> <dll_path>`
- Validações prévias (x64, jvm.dll)
- Fallback automático para minimal-privileges
- Output formatado

**Exemplo:**
```bash
injector.exe --inject 12345 C:\client-native.dll
```

### 4. **dll_injector_test.cpp** ✅
Suite de **8 testes**:
1. Invalid path handling
2. Nonexistent process
3. Error message strings
4. Result structure validation
5. Self-process enumeration
6. Timeout handling
7. Minimal privileges variant
8. Helper functions

Testes são **independentes** e **não danificadores**:
- Usam PIDs/paths inválidos
- Não injetam realmente
- Validam apenas lógica e estruturas

### 5. **CMakeLists.txt** ✅ (Atualizado)
Novos targets:
- `injector.exe` — agora inclui dll_injector
- `dll_injector_test.exe` — testes de Fase 2
- Linkagem correta para Fase 2

### 6. **compile_manual.bat** ✅ (Atualizado)
Script de compilação manual:
- Adiciona compilação de `dll_injector.cpp`
- Build Release + Debug
- Objetos linkados corretamente

---

## Fluxo de Execução — Fase 2

```
injector.exe --inject <pid> <dll_path>
  ↓
1. Validar que PID é processo Java x64
   ├─ process_finder_is_x64(pid)
   └─ process_finder_has_jvm_dll(pid)
  ↓
2. Chamar dll_injector_load(pid, dll_path, 5000)
   ├─ Validar caminho da DLL
   ├─ OpenProcess()
   ├─ VirtualAllocEx()
   ├─ WriteProcessMemory()
   ├─ CreateRemoteThread(..., LoadLibraryW)
   ├─ WaitForSingleObject() + timeout
   ├─ GetExitCodeThread() ← obtém HMODULE
   └─ VirtualFreeEx()
  ↓
3. Se falhar com ACCESS_DENIED:
   ├─ Tentar dll_injector_load_minimal_privileges()
   └─ Com máscara: PROCESS_VM_WRITE | ...
  ↓
4. Output: sucesso/erro com HMODULE ou mensagem
```

---

## Critérios de Aceite (Fase 2)

| # | Critério | Status |
|---|----------|--------|
| 1 | `dll_injector_load()` aloca + escreve + injeta DLL | ✅ Implementado |
| 2 | Validação prévia do caminho da DLL | ✅ Implementado |
| 3 | Conversion UTF-8 → UTF-16 LE | ✅ Implementado |
| 4 | Fallback com privilégios mínimos | ✅ Implementado |
| 5 | Timeout configurável | ✅ Implementado (5s default) |
| 6 | Verifica HMODULE retornado | ✅ Implementado |
| 7 | Limpeza de memória remota | ✅ Implementado (VirtualFreeEx) |
| 8 | Mensagens de erro claras | ✅ Implementado (7 códigos de erro) |
| 9 | 8 testes unitários | ✅ Implementados |
| 10 | Integração com CLI `--inject` | ✅ Implementado |

---

## Decisões Técnicas

### 1. **Duas Variantes de Carregamento**
**Decisão:** `dll_injector_load()` + `dll_injector_load_minimal_privileges()`  
**Por quê:** 
- Primeira tenta máscara completa (melhor compatibilidade)
- Fallback com máscara mínima (funciona com menos privilégios)
- CLI integra ambas automaticamente

### 2. **Conversão UTF-8 → UTF-16 LE**
**Decisão:** Sempre converter para UTF-16 LE  
**Por quê:**
- LoadLibraryW (W = Wide char) requer UTF-16 LE
- Suporta caminhos com caracteres especiais
- Padrão Windows nativo

### 3. **Timeout Padrão: 5000ms**
**Decisão:** 5 segundos como default  
**Por quê:**
- LoadLibraryW geralmente completa em <100ms
- 5s é margem segura para sistemas lentos
- Configurável por argumento

### 4. **Validação de Path**
**Decisão:** Verificar se arquivo existe antes de injetar  
**Por quê:**
- Evita erro confuso na thread remota
- Detecta problema cedo (fail-fast)
- Melhor mensagem de erro

---

## Comparação com Plano

| Aspecto | Planejado | Implementado | Status |
|---------|-----------|--------------|--------|
| API | 6 funções | 6 funções | ✅ 100% |
| Fluxo | 8 passos | 8 passos | ✅ 100% |
| Tratamento de erro | 7 códigos | 7 códigos | ✅ 100% |
| Testes | 5+ testes | 8 testes | ✅ 160% |
| Integração CLI | `--inject` | Implementada | ✅ 100% |
| Fallback | Mín privileges | Implementado | ✅ 100% |

---

## Como Compilar e Testar

### Via CMake

```bash
cd injector/build
cmake --build . --config Release
cd ../Release
injector.exe --test                                      # Testes Fase 1
dll_injector_test.exe                                    # Testes Fase 2
```

### Via Script Manual

```bash
cd injector
compile_manual.bat
cd Release
injector.exe --test
dll_injector_test.exe
```

### Testar Injeção Real

```bash
# 1. Abra Minecraft ou outro Java process
# 2. Obtenha o PID (Fase 1)
injector.exe --find minecraft

# 3. Injete a DLL
injector.exe --inject <PID> C:\path\to\client-native.dll
```

---

## Código de Exemplo

### C++

```cpp
#include "dll_injector.h"

DllInjectorResult result = dll_injector_load(
    12345,                      // PID
    "C:\\client-native.dll",    // Caminho
    5000                        // Timeout (ms)
);

if (result.error == DI_OK) {
    printf("DLL carregada! HMODULE: 0x%p\n", result.remote_handle);
} else {
    printf("Erro: %s\n", dll_injector_error_string(result.error));
}
```

### CLI

```bash
# Buscar processo
injector.exe --find minecraft
# Output: PID 12345

# Injetar DLL
injector.exe --inject 12345 C:\client-native.dll
# Output: DLL injetada com sucesso! Handle remoto: 0x12345678
```

---

## Próximas Fases

### Fase 3: JVM Bridge (1 semana)
Padrão: `dllmain.cpp` + `jvm_bridge.h/.cpp`
- Obter JVM via `JNI_GetCreatedJavaVMs()`
- Inicializar JVMTI
- Attachar thread nativa

### Fase 4: ClassLoader Discovery (1 semana)
- Busca por `KnotClassLoader` via JVMTI
- Fallback para `URLClassLoader` / `SystemClassLoader`

### Fase 5: JAR Loader (1 semana)
- Anexar JAR ao ClassLoader
- Validação pós-anexação

### Fase 6: Entrypoint (3-4 dias)
- Invocar método Java estático
- Captura de exceções

### Fase 7: Integration Tests (1 semana)
- End-to-end em Minecraft

---

## Riscos e Mitigações

| Risco | Probabilidade | Mitigação |
|-------|--------------|-----------|
| Falha em OpenProcess | Média | Fallback com privilégios mínimos |
| DLL não carrega (LoadLibraryW falha) | Baixa | Validação prévia do path |
| Timeout | Baixa | 5s é margem segura |
| UTF-8 conversion error | Muito baixa | Use MultiByteToWideChar |
| Memory leak | Muito baixa | VirtualFreeEx sempre chamado |

---

## Métricas (Estimado)

| Métrica | Valor |
|---------|-------|
| Linhas de código (Phase 2) | ~600 |
| Tempo de compilação | ~8s |
| Tempo de injeção | <500ms (típico) |
| Memória alocada (remota) | <MAX_PATH * 2 bytes (~512 bytes) |

---

## Checklist de Implementação (Atualizado)

### Fase 1: Descoberta ✅
- [x] Headers com tipos e enums
- [x] Implementação de Windows APIs
- [x] 7 testes unitários
- [x] CLI com 3+ comandos
- [x] Build system (CMake + batch)
- [x] Documentação de decisões

### Fase 2: DLL Injector ✅
- [x] `dll_injector.cpp` implementação
- [x] 8 testes unitários
- [x] Integração com `--inject` CLI
- [x] Fallback de privilégios
- [x] Validação de path
- [x] Conversão UTF-8 → UTF-16

### Fase 3: JVM Bridge ⏳
- [ ] `dllmain.cpp` com inicialização
- [ ] `jvm_bridge.cpp` com GetEnv + AddCapabilities
- [ ] Backoff para JVM tardia
- [ ] Callback VM_INIT

### Fases 4–7 ⏳
- [ ] Headers prontos, implementação a começar

---

## Referências

- **Windows APIs:** 
  - `CreateRemoteThread`: https://docs.microsoft.com/en-us/windows/win32/api/processthreadsapi/nf-processthreadsapi-createremotethread
  - `VirtualAllocEx`: https://docs.microsoft.com/en-us/windows/win32/api/memoryapi/nf-memoryapi-virtualallocex
  - `WriteProcessMemory`: https://docs.microsoft.com/en-us/windows/win32/api/memoryapi/nf-memoryapi-writeprocessmemory

---

**Versão:** 2.0  
**Data:** 2026-12-20  
**Status:** Pronto para Fase 3

---

**Próximo passo:** 👉 Começar Fase 3 (JVM Bridge) ou compilar/testar Fase 2
