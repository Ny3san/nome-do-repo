$env:PATH = "C:\mingw64\bin;$env:PATH"
cd "C:\dir client\injector"

Write-Host "Compilando DLL em C puro..." -ForegroundColor Cyan

gcc -shared -m64 -fPIC src/module.c -o Release/module.dll -lkernel32 -luser32

if (Test-Path "Release/module.dll") {
    $sz = [math]::Round((Get-Item "Release/module.dll").Length / 1KB, 1)
    Write-Host "OK! module.dll: $sz KB" -ForegroundColor Green

    # Copiar como inject.dll
    Copy-Item "Release/module.dll" "Release/inject.dll" -Force
    Write-Host "OK! Pronto para injetar" -ForegroundColor Green
} else {
    Write-Host "ERRO na compilacao" -ForegroundColor Red
}
