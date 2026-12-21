@echo off
REM Compilar client-native.dll com Fase 3

setlocal enabledelayedexpansion

REM Adicionar MinGW ao PATH
set PATH=C:\mingw64\bin;%PATH%

cd /d "C:\dir client\injector"

echo [*] Compilando client-native.dll com Fase 3...
echo.

echo [1] Compilando jvm_bridge.cpp...
g++ -O2 -Wall -Wextra -std=c++17 -Iinclude -c src/jvm_bridge.cpp -o Release/jvm_bridge_dll.o
if errorlevel 1 goto error

echo [2] Compilando dllmain.cpp...
g++ -O2 -Wall -Wextra -std=c++17 -c src/dllmain.cpp -o Release/dllmain.o
if errorlevel 1 goto error

echo [3] Linkando DLL...
g++ -shared -Wl,--subsystem,windows Release/dllmain.o Release/jvm_bridge_dll.o -o Release/client-native.dll -static-libgcc -static-libstdc++ -lkernel32 -luser32 -ladvapi32 -lpsapi
if errorlevel 1 goto error

echo.
if exist Release\client-native.dll (
    echo [+] DLL compilada com sucesso!
    for /F "usebackq" %%A in ('dir /b Release\client-native.dll') do (
        echo [+] Arquivo: %%A
    )
    echo.
    echo [*] Pronto para injetar em Minecraft (PID 9860)
) else (
    echo [!] Erro: DLL nao foi criada
    exit /b 1
)

exit /b 0

:error
echo [!] Erro na compilacao
exit /b 1
