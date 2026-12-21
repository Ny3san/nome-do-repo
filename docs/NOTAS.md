# Notas — Dir Client (para colar numa conversa nova)

Projeto: `C:\dir client`. Cliente nativo (DLL C++17 + ponte Java/ASM) para Minecraft 1.21.11 vanilla, só mundo local privado.
Estado: M0–M7 fechados (ver `RUNBOOK.md`). Pipeline completo: injector.exe → DLL injection → JVMTI 8-phase bootstrap → Window retransform → ImGui overlay.

## 0. Regras para a conversa nova (economizar tokens)
- Não reler arquivos grandes; usar Grep e Read com offset/limit.
- Respostas curtas, sem recapitular o que já está nestas notas.
- Carregar a DLL uma vez por sessão do jogo; para build novo, fechar o Minecraft.
- Antes de baixar/instalar algo (ffmpeg, skills), pedir permissão.

## 1. Git (controle de versão)
- Repositório git na raiz.
- Ignorar: `build/`, `.gradle/`, `fabric-bridge/run/`, `*.zip`, `jdk21*/`, `llvm-mingw*/`, `*.log`, `java.zip`, `llvm.zip`, `imgui.zip`.
- Versionar: fontes `.cpp/.hpp`, `fabric-bridge/src`, `injector/src`, `tests/`, scripts `.ps1`, docs `.md`, `config/`, `modules/`, `ui/`, `third_party/imgui-1.91.9b/`.

## 2. Arquitetura atual
- **Injeção**: `injector.exe --inject <PID> client-native.dll` → LoadLibraryW → DllMain → inject_thread → inject_run() (8 fases: JVM discovery, ClassLoader, JAR attach, class load, ABI check, Window retransform via ASM, runtime activate, Bootstrap.start).
- **Ponte Java**: `fabric-bridge-1.0.jar` standalone (ASM bundled, sem Fabric Loader/API). Classes: Bootstrap, Bridge, Dispatch (ABI 5), ClassTransformer, RuntimeLog.
- **Rendering**: ImGui 1.91.9b via OpenGL 3 backend. WndProc subclass captura input (mouse, teclado, scroll) quando o overlay está aberto.
- **Módulos**: modules/Modules.hpp define a API; modules/RegisterModules.cpp registra módulos de produção.
- **UI**: ui/ClientMenu.hpp (layout principal), ui/ClientUI.hpp (helpers), ui/ProfileUI.hpp (perfis), config/Profiles.hpp, config/Prefs.hpp.

## 3. Arquivos principais
- UI: `ui/ClientMenu.hpp` (layout), `ui/ClientUI.hpp` (helpers, ícones, fontes), `native-agent/src/render.cpp` (contexto ImGui), `ui/ProfileUI.hpp` (perfis).
- Núcleo: `modules/Modules.hpp/.cpp`, `native-agent/src/core.hpp`, `modules/RegisterModules.cpp`.
- Injeção nativa: `native-agent/src/dllmain.cpp`, `native-agent/src/fabric_inject.cpp/.h`.
- Injector: `injector/src/main.cpp`, `injector/src/process_finder.cpp/.h`, `injector/src/dll_injector.cpp/.h`.
- Build: `scripts/build-m7.ps1`, `scripts/verify-package.ps1`. Gradle precisa de JDK 25 (runtime do Minecraft); DLL com LLVM-MinGW.

## 4. Como testar a UI no jogo
1. Compilar a DLL: `.\scripts\build-m7.ps1` (ou clang++ manual com os includes corretos).
2. Iniciar Minecraft 1.21.11 vanilla, entrar num mundo local.
3. `injector.exe --find minecraft` → `injector.exe --inject <PID> client-native.dll`.
4. Shift direito abre/fecha o menu. Esc fecha.

## 5. Bugs conhecidos
- Perda de capacidade (LAN) sobrescreve `desiredEnabled` no perfil salvo; separar preferência de estado real.
- Perfil antigo `m6.json` referencia módulos removidos e agora é rejeitado ("unknown module"): apagar ou migrar.

## 6. Prompt curto para abrir a conversa nova
> Leia `C:\dir client\docs\NOTAS.md`. Seja conciso.
