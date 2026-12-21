# Cliente local — Runbook (M7 release candidate)

Uso exclusivo em mundos locais privados, em um perfil de desenvolvimento seu. Não use em servidores de terceiros.

## Requisitos
Windows x64 · Java 21 x64 · Minecraft 1.21.11 · Fabric Loader 0.20.1 · Fabric API 0.141.7+1.21.11 (ver `compatibility.json`).

## Instalação
1. Verifique os hashes: `Get-FileHash <arquivo> -Algorithm SHA256` e compare com `SHA256SUMS`.
2. Copie `fabric-bridge-1.0.jar` e a Fabric API para a pasta `mods` do perfil de teste.
3. Inicie o perfil com os argumentos de JVM `-XX:+EnableDynamicAgentLoading` e entre em um mundo.
4. Em outro terminal, com o JDK 21: `java -jar attach-helper.jar` lista os PIDs candidatos (confira PID e linha de comando). Depois: `java -jar attach-helper.jar <PID> <caminho absoluto de client-native.dll>`.

## Uso
- **Shift direito** abre/fecha o painel. Esc fecha a tela.
- Perfis ficam em `%LOCALAPPDATA%\LocalClient\profiles\<id>.json` (com `.json.bak`). As alterações são gravadas automaticamente. Arquivo corrompido é recuperado pelo backup; versão futura do esquema nunca é sobrescrita.
- Brilho e Auto Sprint só funcionam em mundo local privado (não em LAN ou servidor).
- **Edit HUD**: arraste os blocos; **Reset** restaura as posições; **Done** sai.

## Parada
**Stop runtime** desativa módulos, restaura o brilho original e libera o ImGui. A DLL fica residente até fechar o jogo. Reiniciar a mesma compilação é permitido depois de um Stop concluído; trocar DLL ou ponte exige reiniciar o jogo.

## Diagnóstico
- Log nativo: `%LOCALAPPDATA%\LocalClient\runtime.log` (estágio e erro da carga; `Running ABI 4` indica sucesso).
- Falhas comuns: `Invalid ABI option` / `Bridge ABI mismatch` → DLL e JAR de compilações diferentes; carga negada → faltou `-XX:+EnableDynamicAgentLoading`; nada acontece → ponte não está em `mods`.
- `client-native.pdb.sym` (artefato de desenvolvedor, não distribuído com o pacote) contém símbolos para depurar falhas nativas.

## Limitações conhecidas
Compilada com LLVM-MinGW (caminho MSVC/CMake não testado). Perfil gráfico validado apenas no hardware de desenvolvimento. Sem assinatura de código.
