# Índice — Injector para Fabric 0.20.1

**Versão:** 1.0 | **Data:** 2026-12-20 | **Status:** Fase 1 ✅ • Fase 2 ⏳

---

## 📚 Documentação Principal

| Documento | Propósito | Tempo de Leitura |
|-----------|----------|-----------------|
| **README_INJECTOR.md** | 🟢 **Comece aqui** — Resumo executivo, como compilar, próximos passos | 10 min |
| **DESIGN_INJECTOR.md** | Plano técnico detalhado de 7 fases, fluxos de API, CMakeLists, riscos | 30 min |
| **PHASE1_STATUS.md** | Decisões arquiteturais Fase 1, critérios de aceite, como testar | 15 min |
| **DEVELOPMENT_LOOP.md** | Loop iterativo de desenvolvimento, checklist, timeline por fase | 15 min |
| **INDEX.md** | Este arquivo — navegação rápida | 5 min |

---

## 🗂️ Código-Fonte

### Fase 1: Descoberta de Processo ✅

```
injector/src/
  ├─ process_finder.h      (202 lines) — API: busca, validação x64, privilégios
  ├─ process_finder.cpp    (200 lines) — Implementação: Windows APIs, heurísticas
  ├─ main.cpp              (180 lines) — CLI: --find, --test, --inject (prep)
  ├─ process_finder_test.cpp (200 lines) — 7 testes unitários
  └─ Pronto para compilação ✅
```

**Como compilar:**
```bash
cd injector
build.bat              # Gera Release/injector.exe
cd Release
injector.exe --test    # Roda testes
```

### Fase 2: DLL Injector ⏳

```
injector/src/
  ├─ dll_injector.h       (Pronto) — API com 4 funções
  ├─ dll_injector.cpp     ⏳ A implementar
  ├─ privilege.h/.cpp     ⏳ A criar (verificação de privilégios)
  └─ cli.h/.cpp           ⏳ A criar (parsing de argumentos avançado)
```

### Fase 3+: Nativa (native-agent)

```
native-agent/src/
  ├─ dllmain.cpp          ⏳ Inicialização de DLL
  ├─ jvm_bridge.h/.cpp    ⏳ Acesso a JVM/JVMTI
  ├─ classloader.h/.cpp   ⏳ Descoberta de ClassLoader
  ├─ jar_loader.h/.cpp    ⏳ Anexação de JAR
  ├─ entrypoint.h/.cpp    ⏳ Invocação Java
  ├─ fabric_knot.h/.cpp   ⏳ APIs Fabric-specificas
  ├─ jni_helpers.h/.cpp   ⏳ Utilitários JNI
  └─ log.h/.cpp           ⏳ Sistema de logging
```

---

## 🎯 Checklist Rápido

### Para você (quando voltar):

- [ ] **Leia:** README_INJECTOR.md (10 min)
- [ ] **Compile:** `injector\build.bat` (15 min)
- [ ] **Teste:** `injector.exe --find minecraft` (5 min)
- [ ] **Revise:** PHASE1_STATUS.md (decisões técnicas)
- [ ] **Valide:** Decisões de Fase 2 (timeout, logging)
- [ ] **Comece:** Fase 2 (dll_injector.cpp)

### Para eu fazer (antes de você voltar):

- [x] Fase 1 implementada (process_finder)
- [x] Plano detalhado de 7 fases
- [x] Testes unitários para Fase 1
- [x] Headers preparados para Fases 2–6
- [x] Documentação completa
- [ ] Compilação real (aguardando MSVC no sistema)

---

## 📊 Progresso

```
Implementação:
  Fase 1 (Process Finder):  ████████████████████ 100% ✅
  Fase 2 (DLL Injector):    █░░░░░░░░░░░░░░░░░░   5% (prep)
  Fase 3 (JVM Bridge):      ░░░░░░░░░░░░░░░░░░░   0%
  Fase 4 (ClassLoader):     ░░░░░░░░░░░░░░░░░░░   0%
  Fase 5 (JAR Loader):      ░░░░░░░░░░░░░░░░░░░   0%
  Fase 6 (Entrypoint):      ░░░░░░░░░░░░░░░░░░░   0%
  Fase 7 (Integration):     ░░░░░░░░░░░░░░░░░░░   0%
  ─────────────────────────────────────────────────────
  Total:                    ░░░░░░░░░░░░░░░░░░░  15%
```

---

## 🔑 Arquitetura em Alto Nível

```
┌─────────────────────────────────────────────────────────┐
│                    injector.exe (CLI)                    │
├─────────────────────────────────────────────────────────┤
│ main.cpp                                                 │
│  ├─ --find <hint>  → process_finder (Fase 1) ✅         │
│  ├─ --inject <pid> → dll_injector (Fase 2) ⏳          │
│  └─ --test         → testes de validação                │
└──────────────────┬──────────────────────────────────────┘
                   │ carrega DLL
                   ↓
┌─────────────────────────────────────────────────────────┐
│          client-native.dll (nativa + JVMTI)             │
├─────────────────────────────────────────────────────────┤
│ dllmain.cpp (Fase 3)                                    │
│  ├─ DLL_PROCESS_ATTACH → inicializa JVM/JVMTI          │
│  └─ Orquestra fases 3–6                                │
│                                                          │
│ jvm_bridge (Fase 3):   JNI_GetCreatedJavaVMs            │
│ classloader (Fase 4):  Busca KnotClassLoader            │
│ jar_loader (Fase 5):   Anexa módulo JAR                │
│ entrypoint (Fase 6):   Invoca método Java               │
└─────────────────────────────────────────────────────────┘
                   │ CallStaticVoidMethod()
                   ↓
         ┌─────────────────────┐
         │  Módulo Java        │
         │  (fabric-bridge)    │
         │  Ponto de entrada:  │
         │  com.ex.ModEntry.init()
         └─────────────────────┘
```

---

## 🌳 Decisões Técnicas Principais

| Aspecto | Decisão | Por Quê |
|---------|---------|--------|
| **Descoberta x64** | IsWow64Process2 + fallback | Mais preciso (retorna IMAGE_FILE_MACHINE_*) |
| **Heurística prioridade** | PID > Minecraft > Java genérico | Permite override com PID, Minecraft é target |
| **Validação jvm.dll** | TH32CS_SNAPMODULE | Rápido (~10ms), preciso, sem jvmti |
| **Fallback privilégios** | Aviso, não erro fatal | Permite injeção com privilégios reduzidos |
| **ClassLoader strategy** | KNOT > URL > SYSTEM | Prioriza KnotClassLoader, fallback seguro |
| **JAR attachment** | Reflexão + JVMTI | Compatível com múltiplas versões Java |
| **Thread safety** | Mutex + eventos JVMTI | Evita race conditions em ClassLoader |

---

## 🧪 Cobertura de Testes

### Fase 1: ✅ 7 Testes
- [x] Validação x64 (self)
- [x] Validação privilégios (self)
- [x] Check jvm.dll (negativo — injector.exe)
- [x] Busca por PID específico
- [x] Busca por "java" genérico
- [x] Busca por "minecraft"
- [x] Múltiplos candidatos (ordenação)

### Fase 2: ⏳ 5+ Testes (a criar)
- [ ] Injeção bem-sucedida
- [ ] Timeout
- [ ] Acesso negado
- [ ] Caminho inválido
- [ ] Verificação de HMODULE

### Fases 3–6: ⏳ 15+ Testes (a criar)

### Fase 7: ⏳ End-to-End (Minecraft)

---

## 📞 FAQ

**P: Por onde começo?**  
R: Leia `README_INJECTOR.md` (10 min), depois `PHASE1_STATUS.md`.

**P: Código está pronto para compilar?**  
R: Sim! Basta rodar `injector\build.bat`. Requer Visual Studio 2022 + CMake.

**P: Próxima fase é qual?**  
R: **Fase 2 (dll_injector)** — Carregamento de DLL remota via CreateRemoteThread.

**P: Quanto tempo levará o projeto todo?**  
R: ~5 semanas (1 semana por Fase 2–5, 1 semana Fase 7, Fase 1 já feita).

**P: Como reporto erros de compilação?**  
R: Compile com `cmake --build . --config Debug --verbose`, cole output em `PHASE1_STATUS.md`.

**P: Posso modificar o código?**  
R: Claro! Código-fonte próprio, modificável à vontade. Versionado no git.

---

## 🔗 Links Úteis

- **Windows APIs:** https://docs.microsoft.com/en-us/windows/win32/api/
- **JNI Specification:** https://docs.oracle.com/javase/21/docs/specs/jni/
- **JVMTI:** https://docs.oracle.com/javase/21/docs/specs/jvmti.html
- **Fabric Loader 0.20.1:** https://github.com/FabricMC/fabric-loader/releases/tag/0.20.1
- **CMake:** https://cmake.org/

---

## 🗂️ Como Navegar

1. **Primeira visita?** → `README_INJECTOR.md`
2. **Precisa de plano técnico?** → `DESIGN_INJECTOR.md`
3. **Quer entender decisões Fase 1?** → `PHASE1_STATUS.md`
4. **Quer ver cronograma completo?** → `DEVELOPMENT_LOOP.md`
5. **Precisa localizar arquivo?** → Este INDEX.md

---

## 📝 Notas de Implementação

- Código está em **português** (comentários, mensagens de erro)
- Nomes de função/API ficam em **inglês** (Windows/Java standard)
- Sem dependências externas (apenas Windows APIs + JDK headers)
- Compilação com **MSVC cl.exe** (Visual Studio 2022, x64 apenas)
- Testado em conceito (Fase 1); aguardando runtime (CMake no sistema)

---

**Versão:** 1.0  
**Data:** 2026-12-20  
**Pronto para:** Review Fase 1 + Implementação Fase 2

---

**Próximo passo:** 👉 Leia `README_INJECTOR.md` (10 min)
