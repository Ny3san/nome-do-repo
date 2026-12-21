# Plano de Implementação: Injector Dinâmico para Fabric 0.20.1

**Versão:** 1.0  
**Data:** 2026-12-20  
**Ambiente:** Windows 10/11 x64, Java 21 HotSpot, Fabric Loader 0.20.1

---

## 1. Visão Geral

### Objetivo
Implementar um `injector.exe` autocontido que carrega dinamicamente uma biblioteca nativa (`client-native.dll`) em um processo Java Minecraft alvo, e a partir dela carrega um módulo JAR no `ClassLoader` correto do Fabric, invocando um ponto de entrada Java.

### Fluxo Principal
```
injector.exe
  → Localizar processo Java (process_finder)
  → Validar arquitetura x64 e privilégios
  → Carregar DLL nativa (dll_injector)
  → DLL acessa JVM via JVMTI (jvm_bridge)
  → Descobrir ClassLoader correto (classloader)
  → Anexar JAR ao ClassLoader (jar_loader)
  → Invocar ponto de entrada Java (entrypoint)
  → Reportar resultado
```

---

## 2. Fases de Implementação

### **Fase 1: Descoberta do Processo Alvo** (Semana 1)
**Objetivo:** `injector.exe` localiza o processo Java target com alta confiabilidade.

**Entregáveis:**
- Módulo `process_finder` em C/C++ (Windows native)
- Suporte a seleção por: nome executável, PID, linha de comando
- Validação de arquitetura (x86 vs x64)

**Critérios de Aceite:**
- [ ] `process_finder` retorna lista de PIDs candidatos ordenados por heurística
- [ ] Validação x64 rejeita processos 32-bit com mensagem clara
- [ ] Detecta e lista processos com `jvm.dll` carregado
- [ ] Funciona sem privilégios elevados (retorna aviso se necessário)
- [ ] Testes: Minecraft, VSCode Java, múltiplas instâncias Java simultâneas

**Código de Saída (exit codes):**
- `0x00`: sucesso, PID único encontrado
- `0x10`: erro não recuperável (acesso negado sistema)
- `0x20`: múltiplos candidatos (retornar lista, usuário escolhe)
- `0x30`: nenhum candidato encontrado
- `0x40`: privilégios insuficientes (sugerir elevação)

---

### **Fase 2: Carregamento da Biblioteca Nativa** (Semana 2)
**Objetivo:** `injector.exe` carrega `client-native.dll` no processo alvo via `CreateRemoteThread`.

**Entregáveis:**
- Módulo `dll_injector` com tratamento robusto de erros
- Validação de privilégios (`SeDebugPrivilege`)
- Suporte a caminhos absolutos e relativos

**Critérios de Aceite:**
- [ ] `dll_injector` aloca memória remota, escreve caminho da DLL, cria thread remota
- [ ] Aguarda conclusão com timeout configurável (padrão 5s)
- [ ] Verifica HMODULE retornado (sucesso = `LoadLibraryW` não-nulo)
- [ ] Libera memória remota (`VirtualFreeEx`) em todos os caminhos
- [ ] Fallback: se `PROCESS_ALL_ACCESS` falhar, tenta `PROCESS_VM_WRITE | PROCESS_VM_OPERATION | PROCESS_CREATE_THREAD | PROCESS_QUERY_INFORMATION`
- [ ] Mensagens de erro diferenciam: acesso negado, caminho inválido, timeout, incompatibilidade de arquitetura
- [ ] Testes: injetar DLL com observação via debugger, validar que a DLL não está em memória antes e está após

**Código de Saída:**
- `0x01`: DLL carregada com sucesso
- `0x11`: acesso denied → sugerir elevação ou verificar processo protegido
- `0x21`: caminho inválido ou DLL não encontrada
- `0x31`: timeout na thread remota
- `0x41`: erro de escrita de memória (`WriteProcessMemory`)

---

### **Fase 3: Obtenção da JVM e Ambiente JVMTI** (Semana 2–3)
**Objetivo:** A DLL nativa obtém acesso à JVM e cria um contexto JVMTI funcional.

**Entregáveis:**
- Módulo `jvm_bridge` com `JvmContext` e gerenciamento de threads
- Callback `JVMTI_EVENT_VM_INIT` para detectar inicialização lenta
- Struct `JvmContext { JavaVM*, JNIEnv*, jvmtiEnv* }`

**Critérios de Aceite:**
- [ ] `JNI_GetCreatedJavaVMs` retorna `nVMs > 0` ou aguarda com backoff (50ms × 40 tentativas = 2s máximo)
- [ ] `(*vm)->GetEnv(vm, (void**)&jvmti, JVMTI_VERSION_1_2)` retorna `JNI_OK`
- [ ] Fallback para `JVMTI_VERSION_1_1` se versão 1.2 não disponível
- [ ] `AddCapabilities` solicita: `can_tag_objects`, `can_get_loaded_classes`, `can_get_all_threads`, `can_generate_all_class_hook_events`
- [ ] Thread nativa se anexa à JVM via `AttachCurrentThread` (cria JNIEnv)
- [ ] Detach via `DetachCurrentThread` ao término
- [ ] Funções: `jvm_bridge_init()`, `jvm_bridge_attach_thread()`, `jvm_bridge_detach_thread()`
- [ ] Testes: JVM já inicializada, JVM em inicialização, ambiente JVMTI indisponível

**Código de Saída (retorno em struct):**
- `JVM_OK = 0`: sucesso
- `JVM_NO_VMS = 1`: nenhuma JVM criada (timeout após backoff)
- `JVM_GETENV_FAILED = 2`: `GetEnv` retornou erro
- `JVM_ADD_CAPABILITIES_FAILED = 3`: `AddCapabilities` falhou
- `JVM_ATTACH_THREAD_FAILED = 4`: `AttachCurrentThread` falhou

---

### **Fase 4: Descoberta do ClassLoader** (Semana 3)
**Objetivo:** Localizar `KnotClassLoader` ou fallback para `URLClassLoader`/`SystemClassLoader`.

**Entregáveis:**
- Módulo `classloader` com estratégias de busca escalonadas
- Struct `ClassLoaderHandle { jobject loader; LoaderKind kind; }`
- Enumeração `LoaderKind { KNOT, URL, SYSTEM, UNKNOWN }`

**Estratégias (em ordem de preferência):**

1. **Busca por classe JVMTI (KNOT):**
   - `GetLoadedClasses` → filtrar `Lnet/fabricmc/loader/impl/launch/knot/KnotClassLoader;`
   - Se encontrada, guardar `jclass` e validar com `ClassLoader.loadClass("net.minecraft.client.MinecraftClient")`

2. **Enumeração de threads (KNOT alternativo):**
   - `GetAllThreads` → para cada thread, obter `java.lang.Thread.currentThread()` via JNI
   - Chamar `getContextClassLoader()` → verificar se é `KnotClassLoader` (via getName ou isAssignableFrom)

3. **URLClassLoader direto (URL):**
   - Buscar classe `Ljava/net/URLClassLoader;` já carregada
   - Validar que não está já em sistema ClassLoader

4. **Fallback SystemClassLoader (SYSTEM):**
   - `ClassLoader.getSystemClassLoader()` via JNI
   - Sempre disponível, mas menos preferível

**Critérios de Aceite:**
- [ ] Função `classloader_discover()` retorna `ClassLoaderHandle`
- [ ] Campo `kind` reflete a estratégia usada
- [ ] Sempre executa `ExceptionCheck`/`ExceptionClear` após chamadas JNI reflexivas
- [ ] Se classe âncora `net.minecraft.client.MinecraftClient` não carrega, rejeita candidato
- [ ] Tempo máximo de busca: 5s (com timeout de enumeração)
- [ ] Testes: Minecraft em jogo, Minecraft em splash screen, ambiente de teste com ClassLoader customizado

**Código de Retorno:**
- `LOADER_OK = 0`: encontrado com sucesso
- `LOADER_KNOT_FOUND = 1`: KnotClassLoader localizado
- `LOADER_URL_FOUND = 2`: URLClassLoader (fallback)
- `LOADER_SYSTEM_FOUND = 3`: SystemClassLoader (último recurso)
- `LOADER_NOT_FOUND = 100`: nenhum candidato
- `LOADER_JVMTI_ERROR = 101`: erro JVMTI (GetLoadedClasses, GetAllThreads)
- `LOADER_JNI_EXCEPTION = 102`: exceção Java não capturada

---

### **Fase 5: Anexação do JAR ao ClassLoader** (Semana 4)
**Objetivo:** Adicionar o JAR do módulo ao ClassLoader descoberto.

**Entregáveis:**
- Módulo `jar_loader` com estratégias escalonadas de anexação
- Suporte a reflexão para `URLClassLoader.addURL`
- Validação pós-anexação via `FindClass` da classe de entrada

**Estratégias (por `LoaderKind`):**

| Estratégia | Alvo | Ordem de Tentativa | Thread-Safety |
|------------|------|--------------------|----------------|
| `Fabric addToClassPath` | `KnotClassDelegate.addToClassPath(URL)` | 1 (KNOT) | Sincronizar com EventLoop Fabric |
| `URLClassLoader.addURL` | `URLClassLoader.addURL(URL)` | 2 (URL) | Sincronizar via Class<?>.forName() lock |
| `AddToSystemClassLoaderSearch` | JVMTI | 3 (SYSTEM) | Seguro (JVMTI) |

**Fluxo de Anexação para KNOT:**
1. Localizar classe `KnotClassDelegate` via `FindClass`
2. Obter método `addToClassPath` ou `addURL` via reflexão
3. Construir `java.net.URL` a partir do caminho absoluto do JAR
4. Invocar método em contexto seguro (thread do jogo ou `MinecraftClient.execute(Runnable)`)
5. Validar: `FindClass` da classe de entrada do JAR deve retornar `jclass` válido

**Critérios de Aceite:**
- [ ] Função `jar_loader_attach()` tenta estratégias na ordem, faz fallback ao falhar
- [ ] Registra qual estratégia foi bem-sucedida
- [ ] Pós-anexação, valida com `FindClass("com/exemplo/ModEntry")` (configurável)
- [ ] Se validação falha, registra erro mas não reverte (rollback complexo)
- [ ] Detecta e evita adicionar JAR duplicado
- [ ] Timeout configurável para operações reflexivas (padrão 2s)
- [ ] Testes: Fabric com KnotClassLoader, URLClassLoader simples, System ClassLoader

**Código de Retorno:**
- `JAR_OK = 0`: anexado com sucesso
- `JAR_KNOT_ADDED = 1`: estratégia Fabric bem-sucedida
- `JAR_URL_ADDED = 2`: estratégia URLClassLoader bem-sucedida
- `JAR_SYSTEM_ADDED = 3`: estratégia SystemClassLoader bem-sucedida
- `JAR_ALREADY_LOADED = 10`: JAR já estava carregado
- `JAR_VALIDATION_FAILED = 50`: anexado, mas validação `FindClass` falhou
- `JAR_ALL_STRATEGIES_FAILED = 100`: nenhuma estratégia funcionou
- `JAR_INVALID_PATH = 101`: caminho do JAR inválido
- `JAR_REFLECTION_ERROR = 102`: erro ao obter métodos via reflexão
- `JAR_JNI_EXCEPTION = 103`: exceção Java durante anexação

---

### **Fase 6: Invocação do Ponto de Entrada Java** (Semana 4)
**Objetivo:** Invocar método estático Java configurável no módulo carregado.

**Entregáveis:**
- Módulo `entrypoint` com suporte a assinaturas customizáveis
- Struct `EntrypointSpec { className, methodName, signature }`
- Tratamento de exceções JNI

**Fluxo:**
1. `FindClass(className)` → validar `jclass`
2. `GetStaticMethodID(cls, methodName, signature)` → ex.: `"()V"` para `void init()`
3. Se a classe não suporta execução em thread nativa (ex., precisa de thread do cliente):
   - Agendar via `MinecraftClient.execute(Runnable)` usando `InvokeInterface` em `java/lang/Runnable`
4. Senão, chamar `CallStaticVoidMethod` (ou variação por retorno)
5. Verificar `ExceptionOccurred`; se houver, `ExceptionDescribe` → log, `ExceptionClear`

**Critérios de Aceite:**
- [ ] Função `entrypoint_invoke(EntrypointSpec)` suporta assinatura customizável
- [ ] Detecta e relata exceções Java com stack trace (via `ExceptionDescribe`)
- [ ] Suporta métodos sem retorno (`void`) e com retorno (int, boolean, etc.)
- [ ] Thread safety: se chamada de thread nativa, valida contexto JNI
- [ ] Timeout configurável para execução (padrão 10s)
- [ ] Log de sucesso/falha com timestamp
- [ ] Testes: método que lança exceção, método que cria recursos, método rápido/lento

**Código de Retorno:**
- `ENTRY_OK = 0`: método invocado com sucesso
- `ENTRY_CLASS_NOT_FOUND = 1`: `FindClass` falhou
- `ENTRY_METHOD_NOT_FOUND = 2`: `GetStaticMethodID` falhou
- `ENTRY_INVOCATION_FAILED = 3`: `CallStaticVoidMethod` retornou erro
- `ENTRY_EXCEPTION_OCCURRED = 4`: exceção Java lançada (descrição em log)
- `ENTRY_TIMEOUT = 5`: método demorou demais
- `ENTRY_INVALID_SIGNATURE = 6`: assinatura do método não corresponde

---

### **Fase 7: Testes de Integração e Validação** (Semana 5)
**Objetivo:** Validar todo o pipeline end-to-end.

**Cenários:**
1. Injetar em Minecraft em splash screen
2. Injetar em Minecraft em jogo (melhor caso)
3. Múltiplas instâncias Minecraft simultâneas
4. Processo com proteção EDR/endpoint (sem elevação)
5. Processo com privilégios insuficientes

**Critérios de Aceite:**
- [ ] Pipeline completo executa em < 2s (após injeção de DLL)
- [ ] Ponto de entrada é invocado com sucesso
- [ ] Logs registram cada fase com timestamps
- [ ] Exitcode diferencia entre fases (facilita debug)
- [ ] Sem vazamento de recursos (handles, memória)
- [ ] Reversibilidade parcial: injeção não impede próximas injeções

---

## 3. Arquitetura de Módulos

```
injector/
  ├─ src/
  │  ├─ main.cpp                    // Entrada, CLI parsing, orquestração
  │  ├─ process_finder.h/.cpp       // Descoberta de processo alvo
  │  ├─ dll_injector.h/.cpp         // Carregamento de DLL remota
  │  ├─ privilege.h/.cpp            // Verificação e elevação de privilégios
  │  └─ cli.h/.cpp                  // Parser de argumentos
  ├─ CMakeLists.txt

native-agent/
  ├─ src/
  │  ├─ dllmain.cpp                 // DLL_PROCESS_ATTACH, inicialização
  │  ├─ jvm_bridge.h/.cpp           // Obtenção de JVM e JVMTI
  │  ├─ classloader.h/.cpp          // Descoberta de ClassLoader
  │  ├─ jar_loader.h/.cpp           // Anexação de JAR
  │  ├─ entrypoint.h/.cpp           // Invocação do ponto de entrada
  │  ├─ fabric_knot.h/.cpp          // APIs específicas do Fabric
  │  ├─ jni_helpers.h/.cpp          // Utilitários JNI comuns
  │  └─ log.h/.cpp                  // Sistema de log
  ├─ CMakeLists.txt
  └─ include/
     └─ jni.h, jvmti.h              // Headers da JDK (cópias locais)
```

**Fluxo de Responsabilidades:**

- **injector:** CLI, descoberta de processo, injeção de DLL
- **native-agent (DLL):** Inicialização, acesso a JVMTI, orquestração de fases 3–6
- **jvm_bridge:** Gerenciamento de JVM/JVMTI, threads
- **classloader:** Estratégias de busca
- **jar_loader:** Estratégias de anexação, reflexão
- **entrypoint:** Invocação Java
- **fabric_knot:** Isolamento de APIs Fabric internas
- **jni_helpers:** Wraps de erro comuns (ExceptionCheck, FindClass com tratamento, etc.)
- **log:** Escrita em arquivo + console (configurável)

---

## 4. Assinaturas das Funções Principais

### **process_finder**

```cpp
// process_finder.h
#pragma once
#include <windows.h>
#include <vector>
#include <string>

struct ProcessCandidate {
    DWORD pid;
    std::string name;
    std::string cmdline;
    int priority;  // 0 = melhor candidato
};

enum ProcessFinderError {
    PF_OK = 0,
    PF_SNAPSHOT_FAILED = 10,
    PF_NO_CANDIDATES = 30,
    PF_MULTIPLE_CANDIDATES = 20,
    PF_PRIVILEGE_WARNING = 40,
};

// Localiza processo Java alvo
// Entrada: heurística de seleção (ex.: "minecraft", "fabric")
// Retorno: (error_code, vetor de candidatos)
std::pair<ProcessFinderError, std::vector<ProcessCandidate>>
process_finder_search(const std::string& hint, bool check_modules = true);

// Valida arquitetura do processo
// Retorno: true se x64, false se x86 ou erro
bool process_finder_is_x64(DWORD pid);

// Verifica privilégios de acesso
// Retorno: true se tem PROCESS_ALL_ACCESS, false se necessita elevação
bool process_finder_check_privileges(DWORD pid);
```

---

### **dll_injector**

```cpp
// dll_injector.h
#pragma once
#include <windows.h>
#include <string>

enum DllInjectorError {
    DI_OK = 1,
    DI_ACCESS_DENIED = 0x11,
    DI_INVALID_PATH = 0x21,
    DI_TIMEOUT = 0x31,
    DI_WRITE_FAILED = 0x41,
    DI_CREATE_THREAD_FAILED = 0x51,
};

struct DllInjectorResult {
    DllInjectorError error;
    HMODULE remote_handle;  // Handle remoto da DLL (se sucesso)
    std::string error_msg;
};

// Carrega DLL no processo remoto via CreateRemoteThread
// Entrada: pid do processo, caminho absoluto da DLL, timeout em ms
// Retorno: estrutura com código de erro e HMODULE remoto
DllInjectorResult dll_injector_load(
    DWORD pid,
    const std::string& dll_path,
    DWORD timeout_ms = 5000
);

// Libera memória alocada (cleanup)
void dll_injector_cleanup(HANDLE hProcess, LPVOID remote_mem);
```

---

### **jvm_bridge**

```cpp
// jvm_bridge.h
#pragma once
#include <jni.h>
#include <jvmti.h>

struct JvmContext {
    JavaVM* vm;
    JNIEnv* env;
    jvmtiEnv* jvmti;
};

enum JvmBridgeError {
    JVM_OK = 0,
    JVM_NO_VMS = 1,
    JVM_GETENV_FAILED = 2,
    JVM_ADD_CAPABILITIES_FAILED = 3,
    JVM_ATTACH_THREAD_FAILED = 4,
    JVM_DETACH_THREAD_FAILED = 5,
};

// Obtém contexto JVM/JVMTI
// Entrada: timeout em ms para backoff se JVM ainda não inicializada
// Retorno: (error_code, JvmContext)
std::pair<JvmBridgeError, JvmContext> jvm_bridge_init(DWORD timeout_ms = 2000);

// Anexa thread nativa à JVM
// Entrada: JavaVM, nome da thread para debug
// Retorno: (error_code, JNIEnv*)
std::pair<JvmBridgeError, JNIEnv*> jvm_bridge_attach_thread(
    JavaVM* vm,
    const char* thread_name = "NativeAgent"
);

// Desanexa thread nativa da JVM
JvmBridgeError jvm_bridge_detach_thread(JavaVM* vm);

// Callback para VM_INIT (usado internamente)
void jvm_bridge_on_vm_init_callback(jvmtiEnv* jvmti, JNIEnv* jni, jthread thread);
```

---

### **classloader**

```cpp
// classloader.h
#pragma once
#include <jni.h>
#include <string>

enum LoaderKind {
    KNOT,
    URL,
    SYSTEM,
    UNKNOWN,
};

struct ClassLoaderHandle {
    jobject loader;      // Referência global do ClassLoader
    LoaderKind kind;
    std::string kind_name;  // ex.: "KnotClassLoader"
};

enum ClassloaderError {
    LOADER_OK = 0,
    LOADER_KNOT_FOUND = 1,
    LOADER_URL_FOUND = 2,
    LOADER_SYSTEM_FOUND = 3,
    LOADER_NOT_FOUND = 100,
    LOADER_JVMTI_ERROR = 101,
    LOADER_JNI_EXCEPTION = 102,
};

// Descobre ClassLoader alvo usando estratégias escalonadas
// Entrada: JNIEnv*, jvmtiEnv*, timeout em ms
// Retorno: (error_code, ClassLoaderHandle)
std::pair<ClassloaderError, ClassLoaderHandle> classloader_discover(
    JNIEnv* env,
    jvmtiEnv* jvmti,
    DWORD timeout_ms = 5000
);

// Libera referência global do ClassLoader
void classloader_release(JNIEnv* env, ClassLoaderHandle& handle);

// Estratégia individual: busca por JVMTI GetLoadedClasses
ClassLoaderHandle classloader_strategy_jvmti_knot(JNIEnv* env, jvmtiEnv* jvmti);

// Estratégia individual: busca por enumeração de threads
ClassLoaderHandle classloader_strategy_thread_enumeration(JNIEnv* env, jvmtiEnv* jvmti);

// Estratégia individual: SystemClassLoader
ClassLoaderHandle classloader_strategy_system(JNIEnv* env);
```

---

### **jar_loader**

```cpp
// jar_loader.h
#pragma once
#include <jni.h>
#include "classloader.h"
#include <string>

enum JarLoaderError {
    JAR_OK = 0,
    JAR_KNOT_ADDED = 1,
    JAR_URL_ADDED = 2,
    JAR_SYSTEM_ADDED = 3,
    JAR_ALREADY_LOADED = 10,
    JAR_VALIDATION_FAILED = 50,
    JAR_ALL_STRATEGIES_FAILED = 100,
    JAR_INVALID_PATH = 101,
    JAR_REFLECTION_ERROR = 102,
    JAR_JNI_EXCEPTION = 103,
};

struct JarLoaderResult {
    JarLoaderError error;
    ClassLoaderHandle used_loader;
    std::string strategy_used;
    std::string error_msg;
};

// Anexa JAR ao ClassLoader descoberto
// Entrada: JNIEnv*, ClassLoaderHandle, caminho absoluto do JAR, classe de validação (ex.: "com/exemplo/ModEntry")
// Retorno: estrutura com erro e estratégia usada
JarLoaderResult jar_loader_attach(
    JNIEnv* env,
    jvmtiEnv* jvmti,
    const ClassLoaderHandle& loader,
    const std::string& jar_path,
    const std::string& validation_class = "net/minecraft/client/MinecraftClient"
);

// Estratégia: anexar via Fabric KnotClassDelegate
JarLoaderError jar_loader_strategy_fabric_knot(
    JNIEnv* env,
    jobject loader,
    const std::string& jar_path
);

// Estratégia: anexar via URLClassLoader.addURL
JarLoaderError jar_loader_strategy_urlclassloader(
    JNIEnv* env,
    jobject loader,
    const std::string& jar_path
);

// Estratégia: anexar via JVMTI AddToSystemClassLoaderSearch
JarLoaderError jar_loader_strategy_jvmti_system(
    jvmtiEnv* jvmti,
    const std::string& jar_path
);

// Validação pós-anexação
bool jar_loader_validate(JNIEnv* env, const std::string& test_class_name);
```

---

### **entrypoint**

```cpp
// entrypoint.h
#pragma once
#include <jni.h>
#include <string>

struct EntrypointSpec {
    std::string class_name;        // ex.: "com/exemplo/ModEntry"
    std::string method_name;       // ex.: "init"
    std::string signature;         // ex.: "()V"
};

enum EntrypointError {
    ENTRY_OK = 0,
    ENTRY_CLASS_NOT_FOUND = 1,
    ENTRY_METHOD_NOT_FOUND = 2,
    ENTRY_INVOCATION_FAILED = 3,
    ENTRY_EXCEPTION_OCCURRED = 4,
    ENTRY_TIMEOUT = 5,
    ENTRY_INVALID_SIGNATURE = 6,
};

struct EntrypointResult {
    EntrypointError error;
    jobject return_value;      // Para métodos que retornam objeto
    std::string exception_msg; // Se ENTRY_EXCEPTION_OCCURRED
};

// Invoca método estático Java
// Entrada: JNIEnv*, especificação de entrada, timeout em ms
// Retorno: estrutura com código de erro
EntrypointResult entrypoint_invoke(
    JNIEnv* env,
    const EntrypointSpec& spec,
    DWORD timeout_ms = 10000
);

// Versão que agenda execução em thread do cliente (MinecraftClient.execute)
// Useful para métodos que precisam rodar no thread do jogo
EntrypointResult entrypoint_invoke_on_client_thread(
    JNIEnv* env,
    const EntrypointSpec& spec,
    DWORD timeout_ms = 10000
);

// Captura e loga exceção Java
void entrypoint_describe_exception(JNIEnv* env);
```

---

## 5. CMakeLists.txt

### **injector/CMakeLists.txt**

```cmake
cmake_minimum_required(VERSION 3.20)
project(injector)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# MSVC x64 flags
if(MSVC)
    set(CMAKE_CXX_FLAGS_RELEASE "${CMAKE_CXX_FLAGS_RELEASE} /O2 /Ob2 /GL /W4")
    set(CMAKE_CXX_FLAGS_DEBUG "${CMAKE_CXX_FLAGS_DEBUG} /Zi /Od /W4")
    set(CMAKE_EXE_LINKER_FLAGS "${CMAKE_EXE_LINKER_FLAGS} /SUBSYSTEM:CONSOLE")
endif()

# Target x64 apenas
if(NOT CMAKE_SIZEOF_VOID_P EQUAL 8)
    message(FATAL_ERROR "injector requer compilação x64")
endif()

add_executable(injector.exe
    src/main.cpp
    src/process_finder.cpp
    src/dll_injector.cpp
    src/privilege.cpp
    src/cli.cpp
)

target_include_directories(injector.exe PRIVATE ${CMAKE_CURRENT_SOURCE_DIR})

# Linkagem Windows APIs
target_link_libraries(injector.exe
    kernel32.lib
    user32.lib
    advapi32.lib
    psapi.lib
    ntdll.lib
)

# Definições
target_compile_definitions(injector.exe PRIVATE
    _WIN32_WINNT=0x0601
    UNICODE
    _UNICODE
)

# Output
set_target_properties(injector.exe PROPERTIES
    OUTPUT_NAME "injector"
    SUFFIX ".exe"
)
```

### **native-agent/CMakeLists.txt**

```cmake
cmake_minimum_required(VERSION 3.20)
project(native-agent)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# MSVC x64 flags
if(MSVC)
    set(CMAKE_CXX_FLAGS_RELEASE "${CMAKE_CXX_FLAGS_RELEASE} /O2 /Ob2 /GL /W4")
    set(CMAKE_CXX_FLAGS_DEBUG "${CMAKE_CXX_FLAGS_DEBUG} /Zi /Od /W4")
    set(CMAKE_SHARED_LINKER_FLAGS "${CMAKE_SHARED_LINKER_FLAGS} /SUBSYSTEM:WINDOWS")
endif()

# Target x64 apenas
if(NOT CMAKE_SIZEOF_VOID_P EQUAL 8)
    message(FATAL_ERROR "native-agent requer compilação x64")
endif()

# JDK headers (assumir localização em JAVA_HOME)
if(NOT DEFINED JAVA_HOME)
    if(DEFINED ENV{JAVA_HOME})
        set(JAVA_HOME "$ENV{JAVA_HOME}")
    else()
        message(FATAL_ERROR "JAVA_HOME não definido. Configure com: -DJAVA_HOME=C:\\path\\to\\jdk21")
    endif()
endif()

set(JDK_INCLUDE "${JAVA_HOME}/include")
set(JDK_INCLUDE_WIN "${JAVA_HOME}/include/win32")

if(NOT EXISTS "${JDK_INCLUDE}/jni.h")
    message(FATAL_ERROR "jni.h não encontrado em ${JDK_INCLUDE}")
endif()

add_library(client-native SHARED
    src/dllmain.cpp
    src/jvm_bridge.cpp
    src/classloader.cpp
    src/jar_loader.cpp
    src/entrypoint.cpp
    src/fabric_knot.cpp
    src/jni_helpers.cpp
    src/log.cpp
)

target_include_directories(client-native PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}
    ${CMAKE_CURRENT_SOURCE_DIR}/include
    ${JDK_INCLUDE}
    ${JDK_INCLUDE_WIN}
)

# Linkagem Windows APIs + JVM
target_link_libraries(client-native
    kernel32.lib
    user32.lib
    advapi32.lib
    ws2_32.lib
)

# Definições
target_compile_definitions(client-native PRIVATE
    _WIN32_WINNT=0x0601
    UNICODE
    _UNICODE
    JVMTI_VERSION_REQUIRED=JVMTI_VERSION_1_2
)

# Output
set_target_properties(client-native PROPERTIES
    OUTPUT_NAME "client-native"
    SUFFIX ".dll"
    PREFIX ""
)

# Garantir que a DLL é copiada para diretório de saída do injector
add_custom_command(TARGET client-native POST_BUILD
    COMMAND ${CMAKE_COMMAND} -E copy
    $<TARGET_FILE:client-native>
    "${CMAKE_BINARY_DIR}/injector/bin/$<CONFIG>/"
    COMMENT "Copiando DLL para diretório de execução"
)
```

---

## 6. Riscos Técnicos e Mitigações

| # | Risco | Severidade | Mitigação |
|---|-------|-----------|-----------|
| R1 | Políticas EDR/antivírus bloqueiam injeção de DLL | Alto | Código-fonte claro e documentado (pesquisa); testar em ambiente controlado sem EDR; considerar assinatura de código como POC futuro. |
| R2 | Processo com proteção (CFG, DEP, ASLR) falha em execução remota | Alto | Verificar com `IsProcessorFeaturePresent`; documentar requisitos; testar com Minecraft que tem proteções padrão. |
| R3 | Java 21 mudou APIs JVMTI internas | Médio | Usar versões públicas de JVMTI (1.2, 1.1); fallback documentado; testes com múltiplas versões Java (11, 17, 21). |
| R4 | Fabric 0.20.1 muda `KnotClassLoader` layout ou APIs | Médio | Isolamento em `fabric_knot.cpp`; fallback para `URLClassLoader`; verificar versão em tempo de execução. |
| R5 | Race condition: JAR anexado mas ClassLoader não inicializa | Médio | Aguardar VM_INIT callback antes de anexar; validação com `FindClass` pós-anexação; timeout configurável. |
| R6 | Privilégios insuficientes (sem PROCESS_ALL_ACCESS) | Médio | Validação prévia; fallback para máscara mínima (`PROCESS_VM_WRITE | ...`); avisar usuário; sugerir elevação. |
| R7 | Múltiplas injeções simultâneas causam deadlock JNI | Médio | Usar mutex em `jvm_bridge_attach_thread`; evitar nested `AttachCurrentThread`; documentar sequência de operações. |
| R8 | Vazamento de memória: handles/referencias globais não liberados | Médio | Auditoria de código com AddressSanitizer; destrutor explícito em estruturas; `DeleteGlobalRef` em cleanup. |
| R9 | Exceção Java não capturada causa crash da JVM | Alto | Sempre `ExceptionCheck` após JNI; `ExceptionDescribe` antes de `ExceptionClear`; timeout em operações reflexivas. |
| R10 | Ponto de entrada não encontrado ou assinatura mismatch | Médio | Validação de assinatura em CLI; mensagem de erro clara; suportar múltiplas assinaturas (void, int, etc.). |
| R11 | Thread nativa do CreateRemoteThread não consegue chamar JNI complexo | Médio | Usar `MinecraftClient.execute(Runnable)` para operações que exigem thread do cliente; documentar diferenças. |
| R12 | Timeout na injeção causa estado inconsistente | Médio | Timeout configurável; limpeza de memória remota em caso de timeout; logging detalhado; retry lógica (opcional). |

---

## 7. Fluxo de Chamadas de API — Ordem Crítica

### **Fase: Carregamento de DLL**
```
1. OpenProcess(pid, PROCESS_QUERY_INFORMATION | PROCESS_VM_WRITE | ...)
2. VirtualAllocEx(hProcess, NULL, len, MEM_COMMIT | MEM_RESERVE, PAGE_READWRITE)
   ↓ Se falha: ERROR_ACCESS_DENIED → sugerir elevação
3. WriteProcessMemory(hProcess, lpRemoteAddress, dllPath_utf16, len, ...)
   ↓ Se falha: ERROR_PARTIAL_COPY → validar caminho
4. GetProcAddress(GetModuleHandleW("kernel32.dll"), "LoadLibraryW")
5. CreateRemoteThread(hProcess, NULL, 0, (LPTHREAD_START_ROUTINE)loadLibAddr, lpRemoteAddress, 0, &dwThreadId)
   ↓ Se falha: ERROR_NOT_ENOUGH_MEMORY → verificar privilégios
6. WaitForSingleObject(hThread, timeout_ms)
7. GetExitCodeThread(hThread, &hModule)
   ↓ hModule != 0 → sucesso
8. VirtualFreeEx(hProcess, lpRemoteAddress, 0, MEM_RELEASE)
9. CloseHandle(hThread)
10. CloseHandle(hProcess)
```

### **Fase: Obtenção de JVMTI**
```
1. Loop: JNI_GetCreatedJavaVMs(&vmBuf, 1, &nVMs)
   ↓ Se nVMs == 0: Sleep(50ms) + retry (máx 40×)
2. (*vm)->GetEnv(vm, (void**)&jvmti, JVMTI_VERSION_1_2)
   ↓ Se JNI_EVERSION: retry com JVMTI_VERSION_1_1
3. jvmtiCapabilities capa = { .can_get_loaded_classes = 1, ... }
   (*jvmti)->AddCapabilities(jvmti, &capa)
4. (*vm)->AttachCurrentThread(vm, (void**)&env, NULL)
5. [Operações JNI com env/jvmti]
6. (*vm)->DetachCurrentThread(vm)
```

### **Fase: Descoberta de ClassLoader**
```
1. (*jvmti)->GetLoadedClasses(jvmti, &classCount, &classes)
   ↓ ExceptionCheck(env) → se erro, ExceptionClear(env) + fallback
2. Loop classCount:
   - (*jvmti)->GetClassSignature(jvmti, classes[i], &sig, ...)
   - Se sig == "Lnet/fabricmc/loader/impl/launch/knot/KnotClassLoader;":
     → Guardar classes[i] como candidato KNOT
3. Se KNOT encontrado:
   - FindClass(env, "Lnet/fabricmc/loader/impl/launch/knot/KnotClassLoader;")
   - Validar com ClassLoader.loadClass("net/minecraft/client/MinecraftClient")
4. Se falha, tentar URLClassLoader:
   - FindClass(env, "Ljava/net/URLClassLoader;")
5. Se tudo falha, fallback SystemClassLoader
```

### **Fase: Anexação de JAR**
```
1. Construir java.net.URL:
   - FindClass(env, "java/net/URL")
   - GetMethodID(env, URL_cls, "<init>", "(Ljava/lang/String;)V")
   - NewStringUTF(env, "file:///C:/path/to/jar.jar")
   - NewObject(env, URL_cls, URL_init, str)
2. Chamar addURL(URL) ou addToClassPath(URL):
   - GetMethodID(env, loader_cls, "addURL", "(Ljava/net/URL;)V")
   - CallVoidMethod(env, loader_obj, addURL_mid, url_obj)
   - ExceptionCheck(env) → se erro, ExceptionDescribe + ExceptionClear
3. Validar:
   - FindClass(env, "net/minecraft/client/MinecraftClient")
   - Se sucesso: retornar JAR_OK
   - Se falha: retornar JAR_VALIDATION_FAILED (JAR foi anexado, mas classe não carrega)
```

---

## 8. Checklist de Implementação

- [ ] **Semana 1:** `process_finder` localiza Minecraft x64, múltiplas instâncias, sem privilégios
- [ ] **Semana 2:** `dll_injector` injeta DLL com timeout/retry, mensagens de erro claras
- [ ] **Semana 2–3:** `jvm_bridge` obtém JVM/JVMTI, gerencia threads, suporta backoff
- [ ] **Semana 3:** `classloader` descobrem KnotClassLoader com 95%+ confiabilidade
- [ ] **Semana 4:** `jar_loader` anexa JAR com fallback para URLClassLoader
- [ ] **Semana 4:** `entrypoint` invoca método Java, captura exceções
- [ ] **Semana 4–5:** Testes integrados em Minecraft, múltiplas cenários
- [ ] **Semana 5:** Documentação, logs configuráveis, cleanup de recursos

---

## 9. Validação e Testes

### **Testes Unitários (por módulo)**
- `process_finder`: múltiplas instâncias, x86 vs x64, sem privilégios
- `dll_injector`: timeout, caminho inválido, sucesso
- `jvm_bridge`: JVM inicializada, inicializando, sem JVMTI
- `classloader`: KnotClassLoader, URLClassLoader, fallback SystemClassLoader
- `jar_loader`: estratégias escalonadas, validação pós-anexação
- `entrypoint`: assinatura mismatch, exceção Java, timeout

### **Testes de Integração**
- Injetar em Minecraft em splash screen
- Injetar em Minecraft em jogo (melhor caso)
- Verificar que módulo Java é carregado e ponto de entrada é invocado
- Logs registram cada fase
- Sem vazamento de recursos

### **Testes de Stress**
- Múltiplas injeções simultâneas
- Injeção com 100+ mods já carregados
- Processo com proteção DEP/ASLR ativo
- Sem privilégios elevados

---

## 10. Referências Externas

- MSDN: `CreateRemoteThread`, `VirtualAllocEx`, `WriteProcessMemory`
- JNI Specification: https://docs.oracle.com/javase/21/docs/specs/jni/
- JVMTI Specification: https://docs.oracle.com/javase/21/docs/specs/jvmti.html
- Fabric Loader Source: https://github.com/FabricMC/fabric-loader (versão 0.20.1)
- Java Instrumentation: https://docs.oracle.com/javase/21/docs/api/java.instrument/java/lang/instrument/package-summary.html
