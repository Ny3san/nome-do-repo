@echo off
REM Build script para injector (Phase 1)
REM Requer: Visual Studio 2022 Community ou Professional com C++ workload

setlocal enabledelayedexpansion

echo.
echo =========================================
echo INJECTOR BUILD SCRIPT (Phase 1)
echo =========================================
echo.

REM Verificar se CMake está disponível
where cmake >nul 2>&1
if errorlevel 1 (
    echo [!] CMake não encontrado no PATH
    echo [!] Por favor, instale CMake: https://cmake.org/download/
    exit /b 1
)

echo [+] CMake encontrado
cmake --version | findstr /R "version"

REM Criar diretório de build
if not exist build mkdir build
cd build

REM Configurar com CMake (Visual Studio 17 2022, x64)
echo.
echo [*] Configurando com CMake...
cmake .. -G "Visual Studio 17 2022" -A x64
if errorlevel 1 (
    echo [!] Falha ao configurar CMake
    exit /b 1
)

REM Build Release
echo.
echo [*] Compilando configuração Release...
cmake --build . --config Release --parallel 4
if errorlevel 1 (
    echo [!] Falha na compilação Release
    exit /b 1
)

echo.
echo [+] Build Release concluído!

REM Build Debug (opcional)
echo.
echo [*] Compilando configuração Debug...
cmake --build . --config Debug --parallel 4
if errorlevel 1 (
    echo [!] Falha na compilação Debug
    exit /b 1
)

echo.
echo [+] Build Debug concluído!

REM Executáveis gerados
echo.
echo =========================================
echo EXECUTÁVEIS GERADOS:
echo =========================================
dir Release\injector.exe 2>nul && echo [+] Release\injector.exe
dir Debug\injector.exe 2>nul && echo [+] Debug\injector.exe
dir Release\process_finder_test.exe 2>nul && echo [+] Release\process_finder_test.exe
dir Debug\process_finder_test.exe 2>nul && echo [+] Debug\process_finder_test.exe

echo.
echo [+] Build completo!
echo.
echo Para executar testes:
echo   cd Release
echo   injector.exe --test
echo   process_finder_test.exe
echo.

cd ..
endlocal
