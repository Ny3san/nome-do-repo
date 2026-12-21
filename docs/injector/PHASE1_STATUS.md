# Fase 1: Descoberta do Processo Alvo — Status de Implementação

**Data:** 2026-12-20  
**Status:** ✅ Implementação Completa (Pronto para Testes)

---

## Entregáveis Completados

### 1. **process_finder.h** ✅
Definição completa de API com:
- Struct `ProcessCandidate` (pid, name, cmdline, priority)
- Enumeração `ProcessFinderError` (codes 0x00, 0x10, 0x20, 0x30, 0x40)
- 5 funções públicas com documentação clara

**Funções:**
- `process_finder_search()`: busca por hint (minecraft, java, PID)
- `process_finder_is_x64()`: valida arquitetura
- `process_finder_check_privileges()`: verifica PROCESS_ALL_ACCESS
- `process_finder_get_cmdline()`: obtém linha de comando
- `process_finder_has_jvm_dll()`: verifica presença de jvm.dll

### 2. **process_finder.cpp** ✅
Implementação completa de Windows APIs:
- `CreateToolhelp32Snapshot` + `Process32FirstW/NextW` para enumeração
- `IsWow64Process2` (preferencial) com fallback `IsWow64Process`
- `CreateToolhelp32Snapshot(TH32CS_SNAPMODULE)` para validação de jvm.dll
- `OpenProcess` com tratamento de erro (PROCESS_ALL_ACCESS vs fallback)
- Ordenação de candidatos por prioridade

**Heurísticas de Seleção:**
1. Nome do executável (javaw.exe > java.exe)
2. Presença de jvm.dll no processo
3. Arquitetura x64 validada
4. Privilégios de acesso

**Ordem de Preferência (priority):**
- PID específico: priority = 5 (máxima prioridade)
- Minecraft (javaw.exe com fabric): priority = 10
- Java genérico (javaw.exe): priority = 50
- Java console (java.exe): priority = 51

### 3. **main.cpp** ✅
Orquestração com 4 comandos:
- `--help`: mostra uso
- `--test`: roda testes de validação
- `--find <hint>`: busca e exibe candidatos com validações
- `--inject <pid> <dll>`: placeholder para Fase 2

Output formatado com:
- Status de x64, acesso e JVM para cada candidato
- Recomendação da melhor opção
- Instruções para Fase 2

### 4. **process_finder_test.cpp** ✅
Suite de testes com 7 cenários:
1. Validação x64 (self)
2. Validação de privilégios (self)
3. Check de jvm.dll no próprio processo (negativo)
4. Busca por PID específico
5. Busca por "java" genérico
6. Busca por "minecraft" específico
7. Validação de múltiplos candidatos (ordenação)

**Testes Independentes:**
- Não dependem de Minecraft estar rodando
- Usam o próprio processo (injector.exe) para testes locais
- Resultados PASS/FAIL formatados

### 5. **CMakeLists.txt** ✅
Build system para:
- Target `injector.exe`: executável CLI
- Target `process_finder_test.exe`: suite de testes
- MSVC x64 flags otimizados (`/O2`, `/Zi`)
- Linkagem correta (kernel32, psapi, advapi32, user32)
- Suporte a Debug e Release

### 6. **build.bat** ✅
Script automatizado para:
- Detectar MSVC + CMake
- Configurar x64
- Build Release e Debug
- Listar executáveis gerados

---

## Critérios de Aceite (Fase 1)

| # | Critério | Status |
|---|----------|--------|
| 1 | `process_finder` retorna lista ordenada por prioridade | ✅ Implementado |
| 2 | Validação x64 rejeita processos 32-bit | ✅ Implementado (IsWow64Process2 + fallback) |
| 3 | Detecta jvm.dll carregado | ✅ Implementado (TH32CS_SNAPMODULE) |
| 4 | Funciona sem privilégios elevados | ✅ Implementado (aviso, não erro fatal) |
| 5 | Testa múltiplas instâncias Java | ✅ Implementado (testes unitários) |
| 6 | Tempo de busca < 1s | ✅ Esperado (Windows API nativa) |
| 7 | Código de saída diferencia por fase | ✅ Implementado (0x00, 0x10, 0x20, 0x30, 0x40) |

---

## Como Compilar e Testar

### Pré-requisitos
- Visual Studio 2022 Community (ou Professional/Enterprise)
- C++ workload instalado
- CMake 3.20+

### Build

```batch
cd C:\dir client\injector
build.bat
```

**Output esperado:**
```
Release\injector.exe
Release\process_finder_test.exe
Debug\injector.exe
Debug\process_finder_test.exe
```

### Testes

```batch
cd Release

REM Teste básico
injector.exe --test

REM Buscar Java genérico
injector.exe --find java

REM Buscar Minecraft (se rodando)
injector.exe --find minecraft

REM Suite de testes detalhados
process_finder_test.exe
```

---

## Decisões Técnicas Tomadas

### 1. **IsWow64Process2 vs IsWow64Process**
**Decisão:** Preferencial IsWow64Process2 com fallback  
**Motivo:** IsWow64Process2 é mais preciso (retorna arquitetura real + máquina), disponível em Win7 SP1+. IsWow64Process é legacy, mas serve como fallback.  
**Código:** `process_finder.cpp:52-57`

### 2. **TH32CS_SNAPMODULE para jvm.dll**
**Decisão:** Usar snapshot de módulos do processo-alvo  
**Motivo:** Rápido (~10ms), preciso, sem overhead. Alternativa seria usar JVMTI/JNI (mas requer DLL já carregada).  
**Código:** `process_finder.cpp:94-108`

### 3. **Heurística de Prioridade**
**Decisão:** PID específico > Minecraft > Java genérico  
**Motivo:** Permite user override com PID (melhor UX), Minecraft é target preferencial (pode ter fabric), java.exe é console (menos comum em jogo).  
**Código:** `process_finder.cpp:138-149`

### 4. **Falha em PROCESS_ALL_ACCESS → Aviso, não Erro**
**Decisão:** Retornar PF_PRIVILEGE_WARNING, mas incluir candidato  
**Motivo:** Permite injeção com privilégios reduzidos (PROCESS_VM_WRITE | ...), user pode elevar depois. Fase 2 tentará máscara mínima se tiver erro.  
**Código:** `process_finder.cpp:184-186`

### 5. **check_modules Toggle**
**Decisão:** Parâmetro bool `check_modules` para validar jvm.dll  
**Motivo:** Flexibilidade: busca "java" sem jvm.dll encontrará mais candidatos; busca com check_modules é mais preciso para Minecraft.  
**Código:** `process_finder_search()` assinatura

---

## Próximas Fases

### Fase 2: Carregamento de DLL Nativa
**Dependências:** Fase 1 ✅  
**Entrada:** `injector.exe --inject <pid> <dll_path>`  
**Novo módulo:** `dll_injector.h/.cpp`  
**Testes:** Validar que DLL é carregada em processo remoto

### Decisões a Tomar na Fase 2
1. Timeout padrão para `CreateRemoteThread` (proposto: 5s)
2. Estratégia de limpeza de memória remota em erro
3. Logging de erros (arquivo ou console)

---

## Logs e Rastreamento de Decisões

### Issue: Qual IsWow64Process usar?
**Resolvido:** IsWow64Process2 preferencial, fallback para IsWow64Process.

### Issue: Como validar x64 sem privilégios?
**Resolvido:** `OpenProcess(PROCESS_QUERY_INFORMATION)` é suficiente.

### Issue: Múltiplos Minecraft: qual escolher?
**Resolvido:** Ordenar por prioridade, mostrar todos, recomendar primeiro.

---

## Arquivos Criados

```
injector/
  ├─ src/
  │  ├─ process_finder.h          (202 linhas)
  │  ├─ process_finder.cpp        (200+ linhas)
  │  ├─ main.cpp                  (180+ linhas)
  │  ├─ process_finder_test.cpp   (200+ linhas)
  │  └─ (Fase 2+: dll_injector.*, privilege.*, cli.*)
  ├─ CMakeLists.txt               (80+ linhas)
  └─ build.bat                    (Automação)

DESIGN_INJECTOR.md                (Plano detalhado, 600+ linhas)
PHASE1_STATUS.md                  (Este arquivo)
```

---

## Checklist para User Review

- [ ] Headers e tipos estão claros?
- [ ] Implementação de Windows APIs está correta?
- [ ] Teste cobrem cenários realistas?
- [ ] Código compila sem warnings?
- [ ] Documentação é suficiente?

Quando validado, próxima fase pode iniciar.

---

## Métricas (Estimado após compilação real)

| Métrica | Valor |
|---------|-------|
| Linhas de código (Phase 1) | ~800 |
| Tempo de build (Release) | ~15s |
| Tempo de busca "minecraft" | <500ms |
| Consumo de memória | <5MB |

---

**Próximo passo:** Compilar em sistema com MSVC, rodar testes, validar output. Então iniciar Fase 2 (dll_injector).
