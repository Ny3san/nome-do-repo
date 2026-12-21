param([Parameter(Mandatory)][string]$Stage)
$ErrorActionPreference='Stop'
$fail=@()
function Check($ok,$msg){ if($ok){Write-Host "  ok   $msg"} else {Write-Host "  FAIL $msg"; $script:fail+=$msg} }
$dll="$Stage/client-native.dll"; $br="$Stage/fabric-bridge-1.0.jar"; $inj="$Stage/injector.exe"
foreach($f in $dll,$br,$inj,"$Stage/compatibility.json","$Stage/RUNBOOK.md","$Stage/ImGui-LICENSE.txt"){ Check (Test-Path $f) "present: $(Split-Path $f -Leaf)" }

# DLL: PE32+ x64 and required export
$b=[IO.File]::ReadAllBytes((Resolve-Path $dll)); $pe=[BitConverter]::ToInt32($b,0x3C)
Check ([BitConverter]::ToUInt16($b,$pe+4) -eq 0x8664) "DLL machine is x64"
Check ([BitConverter]::ToUInt16($b,$pe+24) -eq 0x20B) "DLL is PE32+"
$exp = & llvm-objdump -p $dll | Out-String
Check ($exp -match 'Agent_OnAttach') "export Agent_OnAttach"
$dep = [regex]::Matches($exp,'DLL Name: (\S+)') | ForEach-Object { $_.Groups[1].Value.ToLower() }
$allowed='kernel32.dll','opengl32.dll','msvcrt.dll','api-ms-win-crt','user32.dll','advapi32.dll','shell32.dll','ole32.dll','comdlg32.dll','windowscodecs.dll','gdi32.dll','ws2_32.dll','shlwapi.dll','bcrypt.dll','ntdll.dll'
$bad=$dep | Where-Object { $d=$_; -not ($allowed | Where-Object { $d.StartsWith($_) }) }
Check (-not $bad) "dependencies only system DLLs ($($dep -join ', '))"
Check (-not ($exp -match 'libstdc\+\+|libgcc|libwinpthread')) "no MinGW runtime DLL dependency"

# Injector: PE32+ x64
$ib=[IO.File]::ReadAllBytes((Resolve-Path $inj)); $ipe=[BitConverter]::ToInt32($ib,0x3C)
Check ([BitConverter]::ToUInt16($ib,$ipe+4) -eq 0x8664) "injector machine is x64"

# JAR: duplicate classes, JNI contract fingerprint
Add-Type -AssemblyName System.IO.Compression.FileSystem
$z=[IO.Compression.ZipFile]::OpenRead((Resolve-Path $br))
$names=$z.Entries.FullName; $z.Dispose()
$dups=$names | Group-Object { $_.ToLower() } | Where-Object Count -gt 1
Check (-not $dups) "no duplicate entries in $(Split-Path $br -Leaf)"
$z=[IO.Compression.ZipFile]::OpenRead((Resolve-Path $br))
Check ($z.Entries.FullName -contains 'local/Dispatch.class') "bridge has Dispatch class"
$z.Dispose()
$jp = & javap -cp $br -p local.Dispatch | Out-String
Check ($jp -match 'native') "Dispatch declares native methods"
$cj = Get-Content "$Stage/compatibility.json" -Raw | ConvertFrom-Json
$jc = & javap -cp $br -p -c local.Dispatch | Out-String
$m=[regex]::Match($jc,'int abi\(\);\s+Code:\s+0:\s+(?:iconst_|bipush\s+)(\d+)')
Check ($m.Success -and $m.Groups[1].Value -eq "$($cj.abi)") "bridge ABI matches compatibility.json ($($cj.abi))"
# the DLL's expected ABI string must also match
$ascii=[Text.Encoding]::ASCII.GetString($b)
Check ($ascii.Contains("Running ABI $($cj.abi)") -and $ascii.Contains("abi=$($cj.abi)")) "DLL expects ABI $($cj.abi)"
if($fail.Count){ Write-Host "`n$($fail.Count) check(s) failed"; exit 1 } else { Write-Host "`nPackage verification passed" }
