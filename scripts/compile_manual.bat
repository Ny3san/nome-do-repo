@echo off
REM Compilação manual sem CMake - direto com cl.exe
REM Requer: Visual Studio 2022 Community ou Professional

setlocal enabledelayedexpansion

echo.
echo =========================================
echo COMPILACAO MANUAL - INJECTOR (Phase 1)
echo =========================================
echo.

REM Detectar Visual Studio 2022
set "VS_PATH="
for /d %%D in ("C:\Program Files\Microsoft Visual Studio\2022\*") do (
    if exist "%%D\VC\Tools\MSVC" (
        for /d %%M in ("%%D\VC\Tools\MSVC\*") do (
            if exist "%%M\bin\Hostx64\x64\cl.exe" (
                set "VS_PATH=%%D"
                set "CL_PATH=%%M\bin\Hostx64\x64"
                goto found_vs
            )
        )
    )
)

:found_vs
if "!VS_PATH!"=="" (
    echo [!] Visual Studio 2022 Community nao encontrado
    echo [!] Por favor instale: https://visualstudio.microsoft.com/vs/
    echo.
    echo Instalacao rapida:
    echo   1. Baixe Visual Studio Community
    echo   2. Selecione "Desktop development with C++"
    echo   3. Instale
    exit /b 1
)

echo [+] Visual Studio encontrado: !VS_PATH!
echo [+] Compilador: !CL_PATH!\cl.exe
echo.

REM Setup do compilador
call "!VS_PATH!\VC\Auxiliary\Build\vcvars64.bat"

REM Criar output directory
if not exist Release mkdir Release
if not exist Debug mkdir Debug

REM =========================================
REM BUILD RELEASE
REM =========================================
echo [*] Compilando configuracao RELEASE...
cd /d src

set CL_FLAGS=/O2 /Ob2 /GL /W4 /WX /nologo /EHsc /std:c++17
set LINK_FLAGS=/SUBSYSTEM:CONSOLE /LTCG

REM process_finder.obj
echo   - compilando process_finder.cpp...
cl.exe %CL_FLAGS% /c process_finder.cpp /Fo..\Release\ 2>&1
if errorlevel 1 (
    echo [!] Erro ao compilar process_finder.cpp
    exit /b 1
)

REM dll_injector.obj
echo   - compilando dll_injector.cpp...
cl.exe %CL_FLAGS% /c dll_injector.cpp /Fo..\Release\ 2>&1
if errorlevel 1 (
    echo [!] Erro ao compilar dll_injector.cpp
    exit /b 1
)

REM main.obj
echo   - compilando main.cpp...
cl.exe %CL_FLAGS% /c main.cpp /Fo..\Release\ 2>&1
if errorlevel 1 (
    echo [!] Erro ao compilar main.cpp
    exit /b 1
)

REM Linker - injector.exe
echo   - linkando injector.exe...
link.exe %LINK_FLAGS% /OUT:..\Release\injector.exe ^
    ..\Release\process_finder.obj ^
    ..\Release\dll_injector.obj ^
    ..\Release\main.obj ^
    kernel32.lib user32.lib advapi32.lib psapi.lib ^
    2>&1
if errorlevel 1 (
    echo [!] Erro ao linkar injector.exe
    exit /b 1
)

echo [+] injector.exe compilado com sucesso!

REM process_finder_test.obj
echo   - compilando process_finder_test.cpp...
cl.exe %CL_FLAGS% /c process_finder_test.cpp /Fo..\Release\ 2>&1
if errorlevel 1 (
    echo [!] Erro ao compilar process_finder_test.cpp
    exit /b 1
)

REM Linker - process_finder_test.exe
echo   - linkando process_finder_test.exe...
link.exe %LINK_FLAGS% /OUT:..\Release\process_finder_test.exe ^
    ..\Release\process_finder.obj ^
    ..\Release\process_finder_test.obj ^
    kernel32.lib user32.lib advapi32.lib psapi.lib ^
    2>&1
if errorlevel 1 (
    echo [!] Erro ao linkar process_finder_test.exe
    exit /b 1
)

echo [+] process_finder_test.exe compilado com sucesso!

REM =========================================
REM BUILD DEBUG (similar com /Zi /Od)
REM =========================================
echo.
echo [*] Compilando configuracao DEBUG...

set CL_FLAGS_DBG=/Zi /Od /W4 /WX /nologo /EHsc /std:c++17 /D_DEBUG

echo   - compilando process_finder.cpp (debug)...
cl.exe %CL_FLAGS_DBG% /c process_finder.cpp /Fo..\Debug\ 2>&1
if errorlevel 1 (
    echo [!] Erro ao compilar process_finder.cpp (debug)
    exit /b 1
)

echo   - compilando main.cpp (debug)...
cl.exe %CL_FLAGS_DBG% /c main.cpp /Fo..\Debug\ 2>&1
if errorlevel 1 (
    echo [!] Erro ao compilar main.cpp (debug)
    exit /b 1
)

echo   - linkando injector.exe (debug)...
link.exe /DEBUG /SUBSYSTEM:CONSOLE /OUT:..\Debug\injector.exe ^
    ..\Debug\process_finder.obj ^
    ..\Debug\main.obj ^
    kernel32.lib user32.lib advapi32.lib psapi.lib ^
    2>&1
if errorlevel 1 (
    echo [!] Erro ao linkar injector.exe (debug)
    exit /b 1
)

echo [+] injector.exe (debug) compilado com sucesso!

echo   - compilando process_finder_test.cpp (debug)...
cl.exe %CL_FLAGS_DBG% /c process_finder_test.cpp /Fo..\Debug\ 2>&1
if errorlevel 1 (
    echo [!] Erro ao compilar process_finder_test.cpp (debug)
    exit /b 1
)

echo   - linkando process_finder_test.exe (debug)...
link.exe /DEBUG /SUBSYSTEM:CONSOLE /OUT:..\Debug\process_finder_test.exe ^
    ..\Debug\process_finder.obj ^
    ..\Debug\process_finder_test.obj ^
    kernel32.lib user32.lib advapi32.lib psapi.lib ^
    2>&1
if errorlevel 1 (
    echo [!] Erro ao linkar process_finder_test.exe (debug)
    exit /b 1
)

echo [+] process_finder_test.exe (debug) compilado com sucesso!

REM =========================================
REM RESULTADO
REM =========================================
echo.
echo =========================================
echo COMPILACAO COMPLETA!
echo =========================================
echo.

dir /B ..\Release\*.exe
dir /B ..\Debug\*.exe

echo.
echo Para rodar testes:
echo   cd Release
echo   injector.exe --test
echo   process_finder_test.exe
echo.

cd /d ..
endlocal
