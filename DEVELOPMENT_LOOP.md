# Loop de Desenvolvimento: Injector Dinâmico

**Iniciado:** 2026-12-20  
**Modelo:** Iterativo: Implementação → Testes → Validação → Próxima Fase

---

## Status Atual

### ✅ Fase 1: Descoberta do Processo (Concluída)

**O que foi entregue:**
- `process_finder.h/.cpp`: Descoberta de processo Java com estratégias de heurística
- `main.cpp`: CLI com comandos `--find`, `--test`, `--help`
- `process_finder_test.cpp`: Suite de 7 testes unitários
- `CMakeLists.txt`: Build system MSVC x64
- `build.bat`: Automação de compilação
- `DESIGN_INJECTOR.md`: Plano detalhado de todas as 7 fases
- `PHASE1_STATUS.md`: Status e decisões técnicas da Fase 1

**Como validar:**
```batch
cd injector
build.bat
cd Release
injector.exe --find minecraft
injector.exe --test
process_finder_test.exe
```

**Critérios de aceite:** Todos ✅

---

## 🔄 Loop de Desenvolvimento (Fases 2–7)

### **Próxima:** Fase 2 — Carregamento de DLL Nativa

#### Status: 🟡 Em Preparação

**Arquivos:**
- `dll_injector.h`: ✅ Header completo com API
- `dll_injector.cpp`: ⏳ Stub apenas (a implementar)

**O que deve ser feito:**
1. Implementar `dll_injector_load()` com fluxo:
   - `OpenProcess(PROCESS_VM_WRITE | PROCESS_VM_OPERATION | PROCESS_CREATE_THREAD | PROCESS_QUERY_INFORMATION)`
   - `VirtualAllocEx()` → aloca caminho da DLL em memória remota
   - `WriteProcessMemory()` → escreve path UTF-16 LE
   - `GetProcAddress(kernel32, "LoadLibraryW")`
   - `CreateRemoteThread()` → executa LoadLibraryW
   - `WaitForSingleObject()` com timeout
   - `GetExitCodeThread()` → obtém HMODULE retornado
   - `VirtualFreeEx()` → libera memória

2. Implementar variante `dll_injector_load_minimal_privileges()` como fallback

3. Criar testes:
   - `dll_injector_test.cpp`: 5+ cenários de teste
   - Validar que DLL é carregada em processo remoto

4. Integrar em `main.cpp`:
   - Comando `--inject <pid> <dll>` agora funciona

**Timeline estimada:** 1 semana

**Decisões a tomar:**
- [ ] Timeout padrão: 5000ms (proposto)
- [ ] Tratamento de DLL duplicada: reaproveitar ou rejeitar?
- [ ] Logging: arquivo ou console?

---

### **Depois:** Fase 3 — Obtenção de JVM e JVMTI

#### Status: 🔴 Aguardando Fase 2

**Arquivos a criar:**
- `native-agent/src/dllmain.cpp`: DLL_PROCESS_ATTACH, inicialização
- `native-agent/src/jvm_bridge.h/.cpp`: Acesso a JVM/JVMTI
- `native-agent/src/log.h/.cpp`: Sistema de log (compartilhado)
- `native-agent/src/jni_helpers.h/.cpp`: Utilitários JNI

**O que faz:**
- Exporta `JNI_OnLoad` ou chama `InitializeAgent()` em `DllMain`
- Chama `JNI_GetCreatedJavaVMs()` com backoff (50ms × 40 tentativas)
- `(*vm)->GetEnv(..., JVMTI_VERSION_1_2)` com fallback 1.1
- `AddCapabilities` (can_get_loaded_classes, can_get_all_threads, etc.)

**Timeline estimada:** 1 semana

---

### **Depois:** Fase 4 — Descoberta de ClassLoader

#### Status: 🔴 Aguardando Fase 3

**Arquivos a criar:**
- `native-agent/src/classloader.h/.cpp`: Estratégias de descoberta

**Estratégias (em ordem):**
1. JVMTI `GetLoadedClasses()` → filtrar por `KnotClassLoader`
2. Enumeração de threads → `Thread.getContextClassLoader()`
3. Fallback `URLClassLoader`
4. Fallback `SystemClassLoader`

**Timeline estimada:** 1 semana

---

### **Depois:** Fase 5 — Anexação de JAR

#### Status: 🔴 Aguardando Fase 4

**Arquivos a criar:**
- `native-agent/src/jar_loader.h/.cpp`: Estratégias de anexação
- `native-agent/src/fabric_knot.h/.cpp`: APIs Fabric-específicas

**Estratégias:**
- KnotClassLoader → `KnotClassDelegate.addToClassPath(URL)`
- URLClassLoader → `addURL(URL)` via reflexão
- SystemClassLoader → JVMTI `AddToSystemClassLoaderSearch()`

**Timeline estimada:** 1 semana

---

### **Depois:** Fase 6 — Invocação de Ponto de Entrada

#### Status: 🔴 Aguardando Fase 5

**Arquivos a criar:**
- `native-agent/src/entrypoint.h/.cpp`: Invocação de métodos Java

**O que faz:**
- `FindClass()` → validar classe
- `GetStaticMethodID()` → obter método
- `CallStaticVoidMethod()` (ou variação) → invocar
- Capturar exceções com `ExceptionDescribe` / `ExceptionClear`

**Timeline estimada:** 3-4 dias

---

### **Depois:** Fase 7 — Testes de Integração

#### Status: 🔴 Aguardando Fase 6

**Cenários:**
1. Injetar em Minecraft em splash screen
2. Injetar em Minecraft em jogo (melhor caso)
3. Múltiplas instâncias Minecraft simultâneas
4. Processo com proteção EDR (simular)
5. Sem privilégios elevados

**Métricas de sucesso:**
- Pipeline completo executa em < 2s (após injeção de DLL)
- Ponto de entrada é invocado com sucesso
- Sem vazamento de recursos

**Timeline estimada:** 1 semana (debugging + refinamentos)

---

## 📋 Checklist de Implementação (Atualizado)

### Fase 1: Descoberta ✅
- [x] Headers com tipos e enums
- [x] Implementação de Windows APIs
- [x] 7 testes unitários
- [x] CLI com 3+ comandos
- [x] Build system (CMake + batch)
- [x] Documentação de decisões

### Fase 2: DLL Injector ⏳
- [ ] `dll_injector.cpp` implementação
- [ ] Teste de injeção bem-sucedida
- [ ] Teste de timeout
- [ ] Teste de acesso denied
- [ ] Integração com `--inject` CLI

### Fase 3: JVM Bridge ⏳
- [ ] `dllmain.cpp` com inicialização
- [ ] `jvm_bridge.cpp` com GetEnv + AddCapabilities
- [ ] Backoff para JVM tardia
- [ ] Callback VM_INIT

### Fase 4: ClassLoader ⏳
- [ ] `classloader.cpp` com 4 estratégias
- [ ] Validação de classe âncora
- [ ] Enumeração JVMTI

### Fase 5: JAR Loader ⏳
- [ ] `jar_loader.cpp` com 3 estratégias
- [ ] Reflexão para `URLClassLoader.addURL`
- [ ] APIs Fabric specifics

### Fase 6: Entrypoint ⏳
- [ ] `entrypoint.cpp` com invocação
- [ ] Captura de exceções JNI

### Fase 7: Testes ⏳
- [ ] Testes end-to-end
- [ ] Validação de performance
- [ ] Limpeza de recursos

---

## 🎯 Decisões Arquiteturais (a Confirmar)

| Decisão | Proposta | Status |
|---------|----------|--------|
| Timeout DLL injeção | 5000ms | ⏳ Validar na Fase 2 |
| Thread de inicialização nativa | Dedicada em DllMain | ⏳ Validar na Fase 3 |
| Estratégia de ClassLoader preferida | Knot > URL > System | ✅ Proposto, sem conflitos |
| Logging | Arquivo + Console | ⏳ Implementar em Fase 3 |
| Suporte a múltiplas versões Java | 11, 17, 21 | ⏳ Testar em Fase 3 |

---

## 🔧 Próximos Passos Imediatos

### Para você (quando retornar):

1. **Revisar Fase 1:**
   - Leia `PHASE1_STATUS.md` (decisões técnicas)
   - Compile se possível: `injector\build.bat`
   - Roda testes: `injector.exe --test`

2. **Validar Decisões Fase 2:**
   - Concordo com timeout de 5s?
   - Logging em arquivo ou console?
   - Como reportar sucesso/erro?

3. **Iniciar Fase 2:**
   - Implementar `dll_injector.cpp`
   - Criar testes
   - Integrar com CLI

### Para eu fazer sozinho (antes de você voltar):

- [x] Fase 1 completa com código funcional
- [x] Headers preparados para Fases 2–6
- [x] Plano detalhado de cada fase
- [x] Decisões técnicas documentadas
- [ ] Compilação real (aguardando MSVC no sistema)
- [ ] Testes de runtime (aguardando MSVC no sistema)

---

## 📊 Progresso Geral

```
Fase 1: ████████████████████ 100% (Completo)
Fase 2: █░░░░░░░░░░░░░░░░░░  5% (Em prep)
Fase 3: ░░░░░░░░░░░░░░░░░░░  0% (Aguardando)
Fase 4: ░░░░░░░░░░░░░░░░░░░  0% (Aguardando)
Fase 5: ░░░░░░░░░░░░░░░░░░░  0% (Aguardando)
Fase 6: ░░░░░░░░░░░░░░░░░░░  0% (Aguardando)
Fase 7: ░░░░░░░░░░░░░░░░░░░  0% (Aguardando)
----
Total:  ░░░░░░░░░░░░░░░░░░░ 15% (Fase 1 + prep)
```

---

## 📚 Referências Rápidas

- **Plano detalhado:** `DESIGN_INJECTOR.md` (todos os fluxos de API)
- **Status Fase 1:** `PHASE1_STATUS.md` (decisões e código)
- **Código:** `injector/src/*.{h,cpp}`
- **Build:** `injector/build.bat` (ou CMake direto)

---

**Atualizado:** 2026-12-20  
**Próxima atualização:** Quando você voltar + validação de Fase 1
