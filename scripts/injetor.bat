@echo off
setlocal EnableDelayedExpansion
cd /d "%~dp0"
title Dir Client - injetor

set "JDK25=%APPDATA%\.minecraft\runtime\java-runtime-epsilon\windows\java-runtime-epsilon"
set "JDK21=%~dp0jdk21.0.13_1"
set "DLL=%~dp0build\m7\stage\client-native.dll"
set "HELPER=%~dp0build\m7\stage\attach-helper.jar"
set "RUNLOG=%~dp0build\runclient.log"
set "NATIVELOG=%LOCALAPPDATA%\LocalClient\runtime.log"

if not exist "%JDK25%\bin\java.exe" (echo [erro] JDK 25 do Minecraft nao encontrado: "%JDK25%" & goto fail)
if not exist "%JDK21%\bin\jps.exe" (echo [erro] JDK 21 nao encontrado: "%JDK21%" & goto fail)

rem 1. Ja existe um Minecraft aberto? A DLL so carrega uma vez por jogo.
call :findgame
if defined GAMEPID (
  echo [aviso] Minecraft ja esta aberto ^(PID %GAMEPID%^). Feche o jogo e rode o injetor de novo para carregar a DLL nova.
  goto fail
)

rem 2. Build: so roda se a DLL ainda nao foi gerada.
if not exist "%DLL%" (
  echo [info] Build nao encontrado. Rodando build-m7.ps1...
  powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0build-m7.ps1" || (echo [erro] build falhou & goto fail)
)

rem 3. Abre o jogo (mundo M7Test, GUI aberta automaticamente pelo client.preview).
echo [info] Abrindo o Minecraft...
set "JAVA_HOME=%JDK25%"
start "Minecraft" cmd /c ".\gradlew.bat --offline -I build\m7.init.gradle :fabric-bridge:runClient > build\runclient.log 2>&1"

set /a TRY=0
:waitgame
set /a TRY+=1
if !TRY! GTR 90 (echo [erro] O jogo nao iniciou em 3 minutos. Veja "%RUNLOG%" & goto fail)
ping -n 3 127.0.0.1 >nul
call :findgame
if not defined GAMEPID goto waitgame
echo [info] Minecraft iniciado ^(PID !GAMEPID!^). Aguardando o carregamento dos mods...
ping -n 26 127.0.0.1 >nul

rem 4. Injeta a DLL. Tenta de novo enquanto a ponte Fabric ainda nao carregou.
call :countok
set /a BEFORE=!OK!
set /a TRY=0
:attach
set /a TRY+=1
if !TRY! GTR 30 (echo [erro] Falha ao injetar. Veja "%NATIVELOG%" & goto fail)
"%JDK21%\bin\java.exe" -jar "%HELPER%" !GAMEPID! "%DLL%" >>"%RUNLOG%.attach" 2>&1
call :countok
if !OK! GTR !BEFORE! (
  echo [ok] DLL injetada. A GUI deve estar aberta; Shift direito abre e fecha.
  goto end
)
ping -n 6 127.0.0.1 >nul
goto attach

:end
endlocal
exit /b 0

:fail
endlocal
exit /b 1

rem ---- helpers
:findgame
set "GAMEPID="
for /f "tokens=1,2" %%a in ('"%JDK21%\bin\jps.exe" -l 2^>nul') do (
  echo %%b| findstr /i "KnotClient devlaunchinjector" >nul && set "GAMEPID=%%a"
)
exit /b 0

:countok
set "OK=0"
if exist "%NATIVELOG%" for /f "tokens=*" %%L in ('find /c "Running ABI 5" "%NATIVELOG%"') do for %%N in (%%L) do set "OK=%%N"
exit /b 0
