# Cliente local experimental

Use um perfil de desenvolvimento separado com Minecraft Java 1.21.11, Java 21 x64, Fabric Loader 0.20.1 e Fabric API 0.141.7+1.21.11. A integração gráfica ainda não foi validada no jogo. Salve seu mundo antes de testar código nativo.

1. Copie apenas fabric-bridge-1.0.jar para mods junto com Fabric API.
2. Inicie esse perfil com os argumentos de JVM -Dclient.development=true -XX:+EnableDynamicAgentLoading e entre em um mundo local.
3. Na pasta dist, use o Java do JDK 21. Execute java -jar attach-helper.jar para listar PIDs candidatos. Confira o PID do perfil de teste e execute java -jar attach-helper.jar PID client-native.dll substituindo PID pelo número.
4. Shift direito abre e fecha o painel durante o jogo. Esc fecha a tela. Show FPS controla o contador. Stop runtime desativa as chamadas nativas e libera o contexto ImGui. O código permanece residente e os eventos Fabric ficam inativos. Repita a carga para reiniciar a mesma versão. Trocar DLL ou ponte exige fechar o jogo.
5. Consulte %LOCALAPPDATA%\LocalClient\runtime.log para erros da carga. Falhas do helper aparecem no terminal. Se a tela estiver vazia, pressione Esc e encerre o perfil antes de alterar arquivos.

## Compilação na raiz

Execute Gradle com JDK 25 e toolchain 21 disponível. O plugin 1.19-SNAPSHOT resolveu Loom 1.19.7 no cache local e ainda não está fixado de forma reproduzível.

    gradlew.bat :fabric-bridge:build :attach-helper:jar

No terminal MSVC x64 com Ninja, CMake 3.24+ e JAVA_HOME no JDK 21, a configuração prevista é

    cmake --preset windows-x64-release
    cmake --build --preset windows-x64-release
    ctest --preset native-tests

A DLL deste pacote foi construída com LLVM-MinGW 20250613 e ImGui 1.91.9b pelo script build-local.ps1 usando as pastas portáteis na raiz. O caminho MSVC não foi testado. O teste Fixture usa somente uma JVM descartável, sem criação de contexto OpenGL. O pacote não é uma versão de produção.
