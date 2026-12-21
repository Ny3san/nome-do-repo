$ErrorActionPreference='Stop'
$root = Split-Path $PSScriptRoot
Set-Location $root
$jdk=(Resolve-Path jdk21*).Path
$env:JAVA_HOME=$jdk
$env:Path="$jdk\bin;$root\llvm-mingw-20250613-ucrt-x86_64\bin;$env:Path"
$i='third_party/imgui-1.91.9b'
$src='native-agent/src'
$out='build/m7'
if (Test-Path $out) { Remove-Item -Recurse -Force $out }
New-Item -ItemType Directory -Force "$out/stage","$out/tests" | Out-Null

# 1. Java: clean JAR (bridge uses Loom remap)
# Gradle/Loom 1.19.7 needs JDK 25+; toolchain 21 is resolved by Gradle itself
$jdk25="$env:APPDATA\.minecraft\runtime\java-runtime-epsilon\windows\java-runtime-epsilon"
if (-not (Test-Path "$jdk25\bin\java.exe")) { throw "JDK 25 for Gradle not found: $jdk25" }
$saved=$env:JAVA_HOME; $env:JAVA_HOME=$jdk25
cmd /c ".\gradlew.bat --offline clean :fabric-bridge:build > $out\gradle.log 2>&1"
$g=$LASTEXITCODE; $env:JAVA_HOME=$saved
if ($g -ne 0) { Get-Content "$out/gradle.log" -Tail 25; throw "Gradle build failed ($g)" }

# 2. Native release DLL (-O2, no debug asserts) + separate symbols
$includes="-I$jdk\include","-I$jdk\include\win32","-I$i","-I$src","-Imodules","-Iconfig","-Iui"
$dll_sources="$src/dllmain.cpp","$src/fabric_inject.cpp","$src/render.cpp","modules/Modules.cpp","modules/RegisterModules.cpp","$i/imgui.cpp","$i/imgui_draw.cpp","$i/imgui_widgets.cpp","$i/imgui_tables.cpp","$i/backends/imgui_impl_opengl3.cpp"
clang++ -std=c++17 -shared -static -O2 -DNDEBUG -g -Wall @includes @dll_sources -lopengl32 -lcomdlg32 -lwindowscodecs -lole32 -luuid -o "$out/client-native-debug.dll"
if ($LASTEXITCODE) { throw "Native build failed" }
llvm-objcopy --only-keep-debug "$out/client-native-debug.dll" "$out/client-native.pdb.sym"
llvm-strip --strip-debug -o "$out/stage/client-native.dll" "$out/client-native-debug.dll"
if ($LASTEXITCODE) { throw "Strip failed" }

# 3. Injector (static, no runtime DLLs)
clang++ -std=c++17 -static -O2 -DNDEBUG -Wall injector/src/main.cpp injector/src/process_finder.cpp injector/src/dll_injector.cpp -lkernel32 -luser32 -ladvapi32 -lpsapi -o "$out/stage/injector.exe"
if ($LASTEXITCODE) { throw "Injector build failed" }

# 4. Tests built from the same sources
$test_includes="-Imodules","-Iconfig","-Iui","-I$src"
clang++ -std=c++17 -static -O2 -DNDEBUG -Wall -Wextra -Werror @test_includes modules/Modules.cpp modules/RegisterModules.cpp tests/tests.cpp -o "$out/tests/core_tests.exe"
if ($LASTEXITCODE) { throw "core tests build failed" }
clang++ -std=c++17 -static -O2 -DNDEBUG @test_includes modules/Modules.cpp modules/RegisterModules.cpp tests/profile_test.cpp -o "$out/tests/profile_tests.exe"
if ($LASTEXITCODE) { throw "profile tests build failed" }
& "$out/tests/core_tests.exe"; if ($LASTEXITCODE) { throw "core tests failed" }
& "$out/tests/profile_tests.exe"; if ($LASTEXITCODE) { throw "profile tests failed" }
$bridge=(Get-ChildItem fabric-bridge/build/libs/fabric-bridge-1.0.jar).FullName
javac -cp $bridge -d "$out/tests" tests/BrightnessTest.java
if ($LASTEXITCODE) { throw "brightness test compile failed" }
java -cp "$out/tests;$bridge" BrightnessTest
if ($LASTEXITCODE) { throw "brightness test failed" }

# 5. Stage fresh artifacts only
Copy-Item $bridge,config/compatibility.json "$out/stage/"
Copy-Item "$i/LICENSE.txt" "$out/stage/ImGui-LICENSE.txt"
Copy-Item docs/RUNBOOK.md "$out/stage/RUNBOOK.md"

# 6. Verify, then hash
& .\scripts\verify-package.ps1 -Stage "$out/stage"
if ($LASTEXITCODE) { throw "Package verification failed" }
Get-ChildItem "$out/stage" -File | Where-Object Name -ne 'SHA256SUMS' | ForEach-Object {
  "{0}  {1}" -f (Get-FileHash $_.FullName -Algorithm SHA256).Hash.ToLower(), $_.Name } | Set-Content "$out/stage/SHA256SUMS" -Encoding ascii
Compress-Archive -Path "$out/stage/*" -DestinationPath "$out/client-m7.zip" -Force
Write-Host "M7 build OK: $out/client-m7.zip"
