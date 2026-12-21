$dllpath = (Get-Item .\inject.dll).FullName
Write-Host "Testando com caminho absoluto: $dllpath"
.\injector.exe --inject 960 $dllpath
