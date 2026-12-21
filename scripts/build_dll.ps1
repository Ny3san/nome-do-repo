$env:PATH = "C:\mingw64\bin;$env:PATH"
cd "C:\dir client"

Write-Host "Compilando DLL em C puro..." -ForegroundColor Cyan

if (-not (Test-Path "injector/Release")) { New-Item -ItemType Directory -Path "injector/Release" -Force | Out-Null }

gcc -shared -m64 -fPIC native-agent/src/module.c -o injector/Release/module.dll -lkernel32 -luser32

if (Test-Path "injector/Release/module.dll") {
    $sz = [math]::Round((Get-Item "injector/Release/module.dll").Length / 1KB, 1)
    Write-Host "OK! module.dll: $sz KB" -ForegroundColor Green

    Copy-Item "injector/Release/module.dll" "injector/Release/inject.dll" -Force
    Write-Host "OK! Pronto para injetar" -ForegroundColor Green
} else {
    Write-Host "ERRO na compilacao" -ForegroundColor Red
}
