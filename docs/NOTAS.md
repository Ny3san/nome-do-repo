# Notas — Dir Client (para colar numa conversa nova)

Projeto: `C:\dir client`. Cliente nativo (DLL C++17 + ponte Fabric) para Minecraft 1.21.11, só mundo local privado.
Estado: M0–M7 fechados (ver `M7.md`, `RUNBOOK.md`). Em andamento: nova UI estilo referência (ClickGUI).

## 0. Regras para a conversa nova (economizar tokens)
- Não reler arquivos grandes; usar Grep e Read com offset/limit.
- Respostas curtas, sem recapitular o que já está nestas notas.
- Carregar a DLL uma vez por sessão do jogo; para build novo, fechar o Minecraft.
- Antes de baixar/instalar algo (ffmpeg, skills), pedir permissão.

## 1. Git (controle de versão)
- A pasta ainda NÃO é repositório. Fazer `git init`, criar `.gitignore` e primeiro commit.
- Ignorar: `build/`, `.gradle/`, `fabric-bridge/run/`, `*.zip`, `jdk21*/`, `llvm-mingw*/`, `*.log`, `java.zip`, `llvm.zip`, `imgui.zip`.
- Versionar: fontes `.cpp/.hpp`, `fabric-bridge/src`, `attach-helper/src`, `tests/`, scripts `.ps1`, docs `.md`, `vendor/`, `imgui-1.91.9b/` (ou submódulo).

## 2. Bugs para arrumar
- **Cliques em Stop/Save/Load não respondem**; a navegação lateral responde. Há log temporário `[ui] click` em `ClientMenu.hpp` (função `menu` e `pill`). Ver se `listHot`/`click` chegam certos e se as coordenadas do mouse (`m`) batem com o desenho. Remover os logs depois.
- Nome do perfil virou `defaul` uma vez (tecla Escape/Delete caindo no campo de texto?). Investigar `sendInput` em `render.cpp` (códigos negativos desconhecidos viram Delete).
- Perda de capacidade (LAN) sobrescreve `desiredEnabled` no perfil salvo; separar preferência de estado real.
- Perfil antigo `m6.json` referencia módulos removidos e agora é rejeitado (“unknown module”): apagar ou migrar.

## 3. UI igual à referência
- Referência: imagens do chat (1006×588) e o vídeo `C:\Users\user\Downloads\[LT2] Mechanical Client Teeser_1080p60.mp4`, **somente do trecho 00:00:18 a 00:00:36**.
- Instalar ffmpeg (pedir permissão), extrair frames só desse trecho: `ffmpeg -ss 00:00:18 -to 00:00:36 -i <video> -vf fps=2 frames/%03d.png`, e medir cores/medidas dos frames.
- Remover da UI tudo que é placeholder: `LOCALCLIENT_UI_DEMO` e `demoItems()` em `ClientMenu.hpp`, textos de exemplo. Manter só estado vazio “No modules registered”.
- Ajustes visuais pendentes: ícones (agora 1.2×, conferir), fonte (Segoe UI no lugar da Inter da referência; tentar embutir uma fonte parecida se o usuário permitir download), avatar do perfil, brilho/gradiente de fundo, partículas sutis, animações do vídeo (hover, toggle, troca de aba).
- Sem shaders GLSL próprios: gradientes são por vértice (`ShadeVertsLinearColorGradientKeepAlpha`). Shader real exigiria backend próprio; decidir se vale.
- Marca: nome “Dir Client” e logo próprio (não copiar a marca da referência).

## 4. Arquivos principais
- UI: `ClientMenu.hpp` (layout), `ClientUI.hpp` (helpers, ícones, fontes), `render.cpp` (contexto ImGui), `ProfileUI.hpp` (perfis).
- Núcleo: `Modules.hpp/.cpp`, `core.hpp`, `RegisterModules.cpp` (registro de produção, vazio), `tests/SampleModules.hpp` (fixtures de teste).
- Build: `build-m7.ps1`, `verify-package.ps1`. Gradle precisa de JDK 25 (runtime do Minecraft); DLL com LLVM-MinGW.

## 5. Como testar a UI no jogo
1. Compilar a DLL (clang++ com `render.cpp agent.cpp Modules.cpp RegisterModules.cpp` + ImGui) para `build/ui/client-native.dll`.
2. `.\gradlew.bat --offline -I build\m7.init.gradle :fabric-bridge:runClient` com `JAVA_HOME` = runtime java 25 do Minecraft.
3. `java -jar build\m7\stage\attach-helper.jar <PID> <caminho da DLL>`.
4. Shift direito (segurar ~1 s) abre/fecha o menu.

## 6. Skills sugeridas
- Procurar com `SearchSkills`/`SearchPlugins` skills de economia de tokens (as chamadas “caveman” e “ponutail” precisam ser confirmadas pelo nome exato). Instalar só com a permissão do usuário.

## 7. Prompt curto para abrir a conversa nova
> Leia `C:\dir client\NOTAS.md`. Faça nesta ordem: git init + .gitignore + commit; corrigir o clique em Stop/Save/Load; instalar ffmpeg (peça permissão) e extrair frames de 00:00:18–00:00:36 do vídeo; remover placeholders; ajustar a UI para ficar igual à referência. Seja conciso.
