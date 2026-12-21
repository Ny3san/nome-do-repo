# Instruções de Compilação — Injector para Fabric 0.20.1

**Última atualização:** 2026-12-20  
**Versão:** 1.1 (MinGW-w64 g++ 13.2.0)  
**Fases completadas:** 1-3 (40% projeto)

---

## Requisitos

### Opção 1: MinGW-w64 (Recomendado - Mais Rápido)
- **g++ 13.2.0** (compilador C++)
- **Windows 10/11 x64**
- Sem dependências externas

### Opção 2: Visual Studio 2022 Community (Alternativa)
- Visual Studio 2022 Community ou Professional
- C++ Desktop Development workload
- MSVC 193+ (VC++ 17)

---

## Compilação com MinGW-w64

### 1. Instalar MinGW-w64 (primeira vez)

```powershell
# Executar instalador (já feito automaticamente)
# Ou manualmente:
# Baixar: https://github.com/niXman/mingw-builds-binaries/releases

# Verificar instalação
g++ --version
```

### 2. Compilar

```powershell
cd C:\dir client\injector

# Compilar com script PowerShell
.\compile_mingw.ps1 -Config Release

# Ou manualmente com g++
g++ -O2 -Wall -Wextra -std=c++17 -Iinclude `
  src/main.cpp src/process_finder.cpp src/dll_injector.cpp src/jvm_bridge.cpp `
  -o Release/injector.exe `
  -static-libgcc -static-libstdc++ -lkernel32 -luser32 -ladvapi32 -lpsapi
```

### 3. Testar

```powershell
cd Release

# Teste Fase 1: Process Finder
.\process_finder_test.exe

# Teste Fase 2: DLL Injector
.\dll_injector_test.exe

# Teste Fase 3: JVM Bridge
.\jvm_bridge_test.exe

# Usar o injector
.\injector.exe --help
.\injector.exe --find minecraft
```

---

## Compilação com Visual Studio 2022

### 1. Abrir projeto

```bash
cd C:\dir client\injector
mkdir build && cd build

# Gerar arquivos de projeto Visual Studio
cmake .. -G "Visual Studio 17 2022" -A x64

# Ou abrir diretamente em Visual Studio
devenv .
```

### 2. Compilar no Visual Studio

```
Build → Build Solution (Ctrl+Shift+B)
```

### 3. Encontrar binários

```
injector\Release\injector.exe
injector\Release\process_finder_test.exe
injector\Release\dll_injector_test.exe
```

---

## Estrutura de Diretórios

```
injector/
├── src/
│   ├── main.cpp                    # CLI e orquestração
│   ├── process_finder.h/.cpp       # Fase 1: Descoberta de processo
│   ├── process_finder_test.cpp     # 7 testes
│   ├── dll_injector.h/.cpp         # Fase 2: Injeção de DLL
│   ├── dll_injector_test.cpp       # 8 testes
│   ├── jvm_bridge.h/.cpp           # Fase 3: Acesso JVM/JVMTI
│   ├── jvm_bridge_test.cpp         # 5 testes
│   ├── dllmain.cpp                 # Entry point da DLL nativa
│   ├── classloader.h/.cpp          # Fase 4 (stub)
│   └── ...
├── include/                        # Headers JNI/JVMTI
│   ├── jni.h
│   ├── jni_md.h
│   └── jvmti.h
├── CMakeLists.txt                  # Build com CMake
├── Makefile.mingw                  # Build com make (alternativa)
├── compile_mingw.ps1               # Build com PowerShell + MinGW
├── build.bat                       # Script antigo (descontinuado)
├── compile_manual.bat              # MSVC build (descontinuado)
└── Release/                        # Binários compilados
    ├── injector.exe
    ├── process_finder_test.exe
    ├── dll_injector_test.exe
    └── jvm_bridge_test.exe
```

---

## Compilação de Apenas Um Componente

### Compilar Process Finder

```powershell
g++ -O2 -Wall -Wextra -std=c++17 `
  -c src/process_finder.cpp -o obj/process_finder.o
  
g++ obj/process_finder.o -o Release/process_finder_test.exe `
  -lkernel32 -lpsapi
```

### Compilar DLL Injector

```powershell
g++ -O2 -Wall -Wextra -std=c++17 `
  -c src/dll_injector.cpp -o obj/dll_injector.o
  
g++ obj/dll_injector.o -o Release/dll_injector_test.exe `
  -lkernel32 -luser32 -ladvapi32
```

### Compilar JVM Bridge

```powershell
g++ -O2 -Wall -Wextra -std=c++17 -Iinclude `
  -c src/jvm_bridge.cpp -o obj/jvm_bridge.o
  
g++ obj/jvm_bridge.o -o Release/jvm_bridge_test.exe
```

---

## Troubleshooting

### Erro: "jni.h not found"
**Solução:** Executar download de headers
```powershell
cd C:\dir client\injector
powershell -Command "
  \$headers = @{
    'jni.h' = 'https://raw.githubusercontent.com/openjdk/jdk/master/src/java.base/share/native/include/jni.h'
    'jvmti.h' = 'https://raw.githubusercontent.com/openjdk/jdk/master/src/hotspot/share/prims/jvmti.h'
    'jni_md.h' = 'https://raw.githubusercontent.com/openjdk/jdk/master/src/java.base/windows/native/include/jni_md.h'
  }
  \$headers.GetEnumerator() | ForEach-Object {
    curl.exe -L -o \"include/\$(\$_.Name)\" \$_.Value
  }
"
```

### Erro: "g++ not found"
**Solução:** Adicionar MinGW ao PATH
```powershell
$env:PATH = "C:\mingw64\bin;$env:PATH"
```

### Erro: "Falha ao linkar"
**Solução:** Verificar que todas as libraries estão disponíveis
```powershell
# Windows APIs necessárias:
# - kernel32.lib (CreateProcess, VirtualAllocEx, etc)
# - user32.lib (Windows GUI)
# - advapi32.lib (Privilégios, Registry)
# - psapi.lib (Module enumeration)
```

### Aviso: "missing initializer for member"
**Causa:** Inicialização incompleta de structs Windows
**Solução:** Esperado; compilador está sendo rigoroso. Pode ser ignorado com `-Wno-missing-field-initializers` se necessário

---

## Flags de Compilação Usadas

```
-O2             # Otimização nível 2
-Wall -Wextra   # Todos os warnings
-std=c++17      # Padrão C++17
-Iinclude       # Diretório de headers local
-D_WIN32_WINNT=0x0601  # Windows Vista+
-DUNICODE -D_UNICODE    # Suporte Unicode
```

---

## Próximas Fases

**Fase 4:** ClassLoader Discovery  
- Implementar `classloader_discover()` com estratégias escalonadas
- JVMTI `GetLoadedClasses` → buscar KnotClassLoader
- Fallback para URLClassLoader / SystemClassLoader

**Fase 5:** JAR Attachment  
- `jar_loader_attach()` com reflexão JNI
- Suporte a `URLClassLoader.addURL()`

**Fase 6:** Entrypoint Invocation  
- `entrypoint_invoke()` com `CallStaticVoidMethod`
- Exception handling

**Fase 7:** Integration Tests  
- End-to-end com Minecraft real
- Validação completa do pipeline

---

## Referências

- **GCC 13.2.0:** https://github.com/niXman/mingw-builds-binaries
- **OpenJDK Headers:** https://github.com/openjdk/jdk/tree/master/src
- **Windows API:** https://docs.microsoft.com/en-us/windows/win32
- **JNI Specification:** https://docs.oracle.com/javase/8/docs/technotes/guides/jni/
- **JVMTI 1.2:** https://docs.oracle.com/javase/8/docs/platform/jvmti/jvmti.html

---

**Status:** Fases 1-3 compiláveis com MinGW. Pronto para Fases 4-6.
