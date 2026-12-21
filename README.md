# Cliente local experimental

Use um perfil de desenvolvimento separado com Minecraft Java 1.21.11 vanilla e Java 21 x64. Salve seu mundo antes de testar código nativo.

1. Coloque `injector.exe`, `client-native.dll` e `fabric-bridge-1.0.jar` na mesma pasta.
2. Inicie Minecraft 1.21.11 e entre em um mundo local.
3. Execute `injector.exe --find minecraft` para localizar o PID. Depois: `injector.exe --inject <PID> client-native.dll`.
4. Shift direito abre e fecha o painel durante o jogo. Esc fecha a tela. Show FPS controla o contador. Stop runtime desativa as chamadas nativas e libera o contexto ImGui. O código permanece residente e os eventos ficam inativos. Repita a carga para reiniciar a mesma versão. Trocar DLL ou ponte exige fechar o jogo.
5. Consulte %LOCALAPPDATA%\LocalClient\runtime.log para erros da carga. Se a tela estiver vazia, pressione Esc e encerre o perfil antes de alterar arquivos.

## Compilação na raiz

Execute Gradle com JDK 25 e toolchain 21 disponível. O plugin 1.19-SNAPSHOT resolveu Loom 1.19.7 no cache local e ainda não está fixado de forma reproduzível.

    gradlew.bat :fabric-bridge:build

O injector é compilado pelo script `scripts/build-injector.bat` usando MinGW ou LLVM-MinGW.

No terminal MSVC x64 com Ninja, CMake 3.24+ e JAVA_HOME no JDK 21, a configuração prevista é

    cmake --preset windows-x64-release
    cmake --build --preset windows-x64-release
    ctest --preset native-tests

A DLL deste pacote foi construída com LLVM-MinGW 20250613 e ImGui 1.91.9b pelo script build-local.ps1 usando as pastas portáteis na raiz. O caminho MSVC não foi testado. O teste Fixture usa somente uma JVM descartável, sem criação de contexto OpenGL. O pacote não é uma versão de produção.
