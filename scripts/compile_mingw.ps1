# Script PowerShell para compilar com MinGW-w64
# Uso: .\compile_mingw.ps1

param(
    [string]$Config = "Release"
)

# Configurar ambiente
$env:PATH = "C:\mingw64\bin;$env:PATH"

$SrcDir = "injector/src"
$BuildDir = "injector/$Config"
$ObjDir = "injector/obj_$Config"

# Flags de compilacao
$CxxFlags = @(
    "-O2",
    "-Wall", "-Wextra",
    "-std=c++17",
    "-D_WIN32_WINNT=0x0601",
    "-DUNICODE", "-D_UNICODE",
    "-Inative-agent/include"
)

$LinkFlags = @(
    "-static-libgcc",
    "-static-libstdc++",
    "-lkernel32", "-luser32", "-ladvapi32", "-lpsapi"
)

# Criar diretorios
if (-not (Test-Path $BuildDir)) { New-Item -ItemType Directory -Path $BuildDir -Force | Out-Null }
if (-not (Test-Path $ObjDir)) { New-Item -ItemType Directory -Path $ObjDir -Force | Out-Null }

Write-Host "==========================================" -ForegroundColor Cyan
Write-Host "INJECTOR BUILD WITH MinGW-w64"
Write-Host "Config: $Config"
Write-Host "==========================================" -ForegroundColor Cyan
Write-Host ""

# ============ FASE 1 + 2 + 3: injector.exe ============
Write-Host "[BUILD] Compilando: injector.exe (Fase 1+2+3)" -ForegroundColor Yellow

$sourceFiles = @(
    "injector/src/main.cpp",
    "injector/src/process_finder.cpp",
    "injector/src/dll_injector.cpp",
    "native-agent/src/jvm_bridge.cpp"
)

$objFiles = @()
foreach ($src in $sourceFiles) {
    $obj = "$ObjDir/" + (Split-Path $src -Leaf).Replace('.cpp', '.o')
    $objFiles += $obj

    Write-Host "  Compilando: $(Split-Path $src -Leaf)" -ForegroundColor Gray
    & g++ $CxxFlags -c $src -o $obj 2>&1

    if ($LASTEXITCODE -ne 0) {
        Write-Host "ERRO ao compilar $src" -ForegroundColor Red
        exit 1
    }
}

Write-Host "  Linkando..." -ForegroundColor Gray
& g++ $objFiles -o "$BuildDir/injector.exe" $LinkFlags 2>&1

if ($LASTEXITCODE -eq 0) {
    Write-Host "[OK] injector.exe compilado com sucesso!" -ForegroundColor Green
} else {
    Write-Host "[ERRO] Falha ao linkar injector.exe" -ForegroundColor Red
    exit 1
}

Write-Host ""

# ============ TEST 1: process_finder_test.exe ============
Write-Host "[BUILD] Compilando: process_finder_test.exe" -ForegroundColor Yellow

$testSources = @(
    "injector/src/process_finder.cpp",
    "tests/process_finder_test.cpp"
)

$testObjs = @()
foreach ($src in $testSources) {
    $obj = "$ObjDir/" + (Split-Path $src -Leaf).Replace('.cpp', '.o')

    if ($objFiles -contains $obj) {
        $testObjs += $obj
        continue
    }

    $testObjs += $obj
    Write-Host "  Compilando: $(Split-Path $src -Leaf)" -ForegroundColor Gray
    & g++ $CxxFlags -c $src -o $obj 2>&1

    if ($LASTEXITCODE -ne 0) {
        Write-Host "[ERRO] Compilacao falhou: $src" -ForegroundColor Red
        exit 1
    }
}

Write-Host "  Linkando..." -ForegroundColor Gray
& g++ $testObjs -o "$BuildDir/process_finder_test.exe" $LinkFlags 2>&1

if ($LASTEXITCODE -eq 0) {
    Write-Host "[OK] process_finder_test.exe compilado!" -ForegroundColor Green
} else {
    Write-Host "[ERRO] Falha ao linkar" -ForegroundColor Red
    exit 1
}

Write-Host ""

# ============ TEST 2: dll_injector_test.exe ============
Write-Host "[BUILD] Compilando: dll_injector_test.exe" -ForegroundColor Yellow

$di_testSources = @(
    "injector/src/process_finder.cpp",
    "injector/src/dll_injector.cpp",
    "tests/dll_injector_test.cpp"
)

$di_testObjs = @()
foreach ($src in $di_testSources) {
    $obj = "$ObjDir/" + (Split-Path $src -Leaf).Replace('.cpp', '.o')

    if ($objFiles -contains $obj) {
        $di_testObjs += $obj
        continue
    }

    $di_testObjs += $obj
    Write-Host "  Compilando: $(Split-Path $src -Leaf)" -ForegroundColor Gray
    & g++ $CxxFlags -c $src -o $obj 2>&1

    if ($LASTEXITCODE -ne 0) {
        Write-Host "[ERRO] Compilacao falhou" -ForegroundColor Red
        exit 1
    }
}

Write-Host "  Linkando..." -ForegroundColor Gray
& g++ $di_testObjs -o "$BuildDir/dll_injector_test.exe" $LinkFlags 2>&1

if ($LASTEXITCODE -eq 0) {
    Write-Host "[OK] dll_injector_test.exe compilado!" -ForegroundColor Green
} else {
    Write-Host "[ERRO] Falha ao linkar" -ForegroundColor Red
    exit 1
}

Write-Host ""

# ============ TEST 3: jvm_bridge_test.exe ============
Write-Host "[BUILD] Compilando: jvm_bridge_test.exe" -ForegroundColor Yellow

$jvm_testSources = @(
    "native-agent/src/jvm_bridge.cpp",
    "tests/jvm_bridge_test.cpp"
)

$jvm_testObjs = @()
foreach ($src in $jvm_testSources) {
    $obj = "$ObjDir/" + (Split-Path $src -Leaf).Replace('.cpp', '.o')

    if ($objFiles -contains $obj) {
        $jvm_testObjs += $obj
        continue
    }

    $jvm_testObjs += $obj
    Write-Host "  Compilando: $(Split-Path $src -Leaf)" -ForegroundColor Gray
    & g++ $CxxFlags -c $src -o $obj 2>&1

    if ($LASTEXITCODE -ne 0) {
        Write-Host "[ERRO] Compilacao falhou" -ForegroundColor Red
        exit 1
    }
}

Write-Host "  Linkando..." -ForegroundColor Gray
& g++ $jvm_testObjs -o "$BuildDir/jvm_bridge_test.exe" $LinkFlags 2>&1

if ($LASTEXITCODE -eq 0) {
    Write-Host "[OK] jvm_bridge_test.exe compilado!" -ForegroundColor Green
} else {
    Write-Host "[ERRO] Falha ao linkar" -ForegroundColor Red
    exit 1
}

Write-Host ""

# ============ RESULTADO ============
Write-Host "==========================================" -ForegroundColor Green
Write-Host "[OK] COMPILACAO CONCLUIDA COM SUCESSO!"
Write-Host "==========================================" -ForegroundColor Green
Write-Host ""

Write-Host "[INFO] Binarios gerados:" -ForegroundColor Cyan
Get-ChildItem "$BuildDir/*.exe" -ErrorAction SilentlyContinue | ForEach-Object {
    $size = [math]::Round($_.Length / 1KB, 1)
    Write-Host "  [OK] $($_.Name) ($size KB)"
}

Write-Host ""
Write-Host "[TEST] Rodando testes:" -ForegroundColor Cyan
Write-Host ""

& "$BuildDir/process_finder_test.exe" 2>&1
Write-Host ""
& "$BuildDir/dll_injector_test.exe" 2>&1
Write-Host ""
& "$BuildDir/jvm_bridge_test.exe" 2>&1

Write-Host ""
Write-Host "[OK] Todos os testes completados!" -ForegroundColor Green
