$ErrorActionPreference='Stop'
$env:JAVA_HOME=(Resolve-Path jdk21*).Path
$env:Path="$env:JAVA_HOME\bin;$pwd\llvm-mingw-20250613-ucrt-x86_64\bin;$env:Path"
$i='imgui-1.91.9b'
New-Item -ItemType Directory -Force build/m5-final | Out-Null
clang++ -std=c++17 -shared -static -O0 "-I$env:JAVA_HOME\include" "-I$env:JAVA_HOME\include\win32" "-I$i" Modules.cpp RegisterModules.cpp agent.cpp render.cpp $i/imgui.cpp $i/imgui_draw.cpp $i/imgui_widgets.cpp $i/imgui_tables.cpp $i/backends/imgui_impl_opengl3.cpp -lopengl32 -o build/m5-final/client-native.dll
if ($LASTEXITCODE) { throw "Native build failed" }
clang++ -std=c++17 -static -O2 -DNDEBUG -Wall -Wextra -Werror Modules.cpp RegisterModules.cpp tests.cpp -o build/m5-final/core_tests.exe
if ($LASTEXITCODE) { throw "Core test build failed" }
& .\build\m5-final\core_tests.exe
if ($LASTEXITCODE) { throw "Core tests failed" }
Copy-Item fabric-bridge/build/libs/fabric-bridge-1.0.jar,attach-helper/build/libs/attach-helper.jar,compatibility.json,imgui-1.91.9b/LICENSE.txt build/m5-final/
javac -cp build/m5-final/fabric-bridge-1.0.jar -d build/m5-tests BrightnessTest.java
if ($LASTEXITCODE) { throw "Brightness test compilation failed" }
java -cp "build/m5-tests;build/m5-final/fabric-bridge-1.0.jar" BrightnessTest
if ($LASTEXITCODE) { throw "Brightness test failed" }
