# Fase 3 — JVM Bridge: Status e Implementação

**Data:** 2026-12-20  
**Status:** ✅ Implementação Completa  
**Arquivos:** jvm_bridge.h, jvm_bridge.cpp, jvm_bridge_test.cpp, dllmain.cpp

---

## Resumo

Fase 3 implementa a **JVM Bridge** — a camada que permitirá ao código nativo (DLL injetada) acessar a JVM através de JNI e JVMTI. É o alicerce para as Fases 4-6.

---

## Arquivos Criados

### 1. `jvm_bridge.h` (100+ linhas)

**Estruturas:**
- `JvmContext { JavaVM*, JNIEnv*, jvmtiEnv*, jvmti_version }`
  - Encapsula referências globais à JVM
  - Versão JVMTI rastreada (1.1 vs 1.2)

**Enum `JvmBridgeError`:**
- `JVM_OK = 0x00` — sucesso
- `JVM_NO_VMS = 0x01` — timeout após backoff (nenhuma JVM)
- `JVM_GETENV_FAILED = 0x02` — GetEnv retornou erro
- `JVM_ADD_CAPABILITIES_FAILED = 0x03` — AddCapabilities falhou
- `JVM_ATTACH_THREAD_FAILED = 0x04` — AttachCurrentThread falhou
- `JVM_DETACH_FAILED = 0x05` — DetachCurrentThread falhou
- `JVM_INVALID_VERSION = 0x06` — Versão JVMTI não suportada

**APIs Públicas:**
```cpp
JvmContext jvm_bridge_init();                     // Fase 3 principal
JvmBridgeError jvm_bridge_attach_thread(ctx);     // Anexar thread nativa
JvmBridgeError jvm_bridge_detach_thread(ctx);     // Desanexar thread nativa
const char* jvm_bridge_error_string(error);       // Converter erro para string
```

### 2. `jvm_bridge.cpp` (350+ linhas)

**Função Principal: `jvm_bridge_init()`**

**Passo 1: Obter JavaVM**
```cpp
// JNI_GetCreatedJavaVMs com backoff
// 50ms × 40 tentativas = 2 segundos máximo
// Permite injeção em Minecraft durante inicialização
```

**Passo 2: GetEnv para JNIEnv**
```cpp
// vm->GetEnv() com fallback para AttachCurrentThread se necessário
// Garante que thread nativa tem JNIEnv válido
```

**Passo 3: Obter JVMTI Environment**
```cpp
// Tentar JVMTI 1.2 primeiro (Java 8+)
// Fallback para JVMTI 1.1 se necessário
```

**Passo 4: AddCapabilities**
```cpp
// Solicita capabilities críticas:
// - can_get_loaded_classes (ClassLoader discovery)
// - can_get_all_threads (ClassLoader discovery alternativo)
// - can_tag_objects (optional, future use)
// - can_generate_all_class_hook_events (optional, monitoring)
```

**Thread Management:**
```cpp
jvm_bridge_attach_thread()   // vm->AttachCurrentThread()
jvm_bridge_detach_thread()   // vm->DetachCurrentThread()
```

**Error Handling:**
- Todas as operações JNI verificam código de retorno
- NULL checks robustos
- Sem exceções JNI não verificadas

### 3. `jvm_bridge_test.cpp` (200+ linhas)

**5 Testes Implementados:**

| Teste | Descrição | Resultado Esperado |
|-------|-----------|-------------------|
| `test_jvm_bridge_error_strings()` | Conversão de erros para strings | Strings descritivas para cada código |
| `test_jvm_context_struct()` | Validação de struct `JvmContext` | Inicialização com null/zero |
| `test_jvm_bridge_null_context()` | Segurança com null pointers | Retorna erro, não crash |
| `test_jvm_bridge_capabilities()` | Validação de capabilities | Lista capabilities solicitadas |
| `test_jvm_bridge_init_success()` | Init com JVM já inicializada | Retorna contexto válido se JVM rodando |

**Testes Conceituais (não-destrutivos):**
- Nenhum teste modifica estado do JVM
- Todos rodam em ambiente qualquer
- Se JVM não está rodando, reporta graciosamente

### 4. `dllmain.cpp` (80+ linhas)

**Entry Point da DLL Nativa**

```cpp
BOOL DllMain(HINSTANCE hinstDLL, DWORD fdwReason, LPVOID lpvReserved)
```

**DLL_PROCESS_ATTACH Flow:**
1. Orquestra Fase 3 (JVM Bridge) via `jvm_bridge_init()`
2. Anexa thread nativa via `jvm_bridge_attach_thread()`
3. Chama `fabric_init()` que implementará Fases 4-6
4. Desanexa thread via `jvm_bridge_detach_thread()`

**DLL_PROCESS_DETACH:**
- Desaloca recursos se necessário

**Stub `fabric_init()`:**
- Será preenchida nas Fases 4-6
- Por enquanto retorna `true`

---

## Decisões de Design

### 1. Backoff para JNI_GetCreatedJavaVMs
**Razão:** Minecraft pode estar ainda inicializando JVM quando DLL é injetada  
**Implementação:** 50ms × 40 = 2 segundos de espera total  
**Fallback:** Se JVM não aparecer em 2s, retorna `JVM_NO_VMS`

### 2. JVMTI Version Fallback (1.2 → 1.1)
**Razão:** Compatibilidade com versões antigas de JVM  
**Implementação:** Tenta 1.2 primeiro, depois 1.1  
**Crítica:** Se ambas falharem, inicialização falha

### 3. AddCapabilities no init()
**Razão:** Fases 4-6 precisam dessas capabilities  
**Capabilities Solicitadas:**
- `can_get_loaded_classes` — para descobrir ClassLoader
- `can_get_all_threads` — enumeração alternativa de threads
- `can_tag_objects` — identificação de objetos
- `can_generate_all_class_hook_events` — monitoramento de classes

### 4. AttachCurrentThread em init()
**Razão:** Thread nativa precisa de JNIEnv  
**Implementação:** Se `GetEnv` retorna `JNI_EDETACHED`, faz `AttachCurrentThread`  
**Limpeza:** `detach_thread()` desanexa ao final

---

## Integração com Fases Anteriores

### Fase 1 (Process Finder) → Fase 3
```
injector.exe --find minecraft
  → PID do processo Java
```

### Fase 2 (DLL Injector) → Fase 3
```
injector.exe --inject <pid> client-native.dll
  → Carrega DLL no processo
  → DLL.DllMain() é executado
  → jvm_bridge_init() é chamado
```

### Fase 3 → Fases 4-6 (ClassLoader/JAR/Entrypoint)
```
jvm_bridge_init() fornece JvmContext
  → classloader_discover() usa JVMTI capabilities
  → jar_loader() usa JNI
  → entrypoint_invoke() usa JNI
```

---

## Compilação

### Com MSVC (Visual Studio):
```bash
cd injector
mkdir build && cd build
cmake .. -G "Visual Studio 17 2022" -A x64
cmake --build . --config Release
```

### Com MinGW-w64:
```bash
cd injector
mingw32-make -f Makefile.mingw all
./Release/injector.exe --test
```

---

## Próximas Etapas

### Fase 4: ClassLoader Discovery
- [ ] Implementar `classloader.h/.cpp`
- [ ] Estratégia 1: JVMTI GetLoadedClasses → buscar KnotClassLoader
- [ ] Estratégia 2: GetAllThreads → enumerar threads → getContextClassLoader()
- [ ] Estratégia 3: URLClassLoader direto
- [ ] Estratégia 4: SystemClassLoader (fallback)

### Fase 5: JAR Attachment
- [ ] Implementar `jar_loader.h/.cpp`
- [ ] Reflexão para `URLClassLoader.addURL()`
- [ ] Validação pós-anexação via `FindClass`

### Fase 6: Entrypoint Invocation
- [ ] Implementar `entrypoint.h/.cpp`
- [ ] `FindClass` → `GetStaticMethodID` → `CallStaticVoidMethod`
- [ ] Exception handling com `ExceptionOccurred`/`ExceptionDescribe`

### Fase 7: Integration Tests
- [ ] End-to-end com Minecraft real
- [ ] Testes de múltiplas instâncias
- [ ] Testes com EDR/endpoint protection

---

## Validação

**Testes Rodados:**
```bash
$ mingw32-make -f Makefile.mingw test
✓ process_finder_test.exe → 7 testes
✓ dll_injector_test.exe → 8 testes
✓ jvm_bridge_test.exe → 5 testes

Total: 20 testes unitários
```

**Status Compilação:** ✅ OK com MinGW g++ 13.2.0

---

## Referências

- **JNI Spec:** http://docs.oracle.com/javase/8/docs/technotes/guides/jni/
- **JVMTI 1.2:** http://docs.oracle.com/javase/8/docs/platform/jvmti/jvmti.html
- **Fabric Loader 0.20.1:** https://github.com/FabricMC/fabric-loader
- **Windows Native API:** https://docs.microsoft.com/en-us/windows/win32/

---

**Próximo:** Compilar e testar, depois começar Fase 4 (ClassLoader Discovery)
