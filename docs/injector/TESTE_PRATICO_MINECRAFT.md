# Teste Prático — Injeção em Minecraft Real

**Data:** 2026-12-20  
**Objetivo:** Validar injeção de DLL em processo Minecraft 1.21.11 com Fabric

---

## Pré-requisitos

✅ Minecraft 26.3 instalado em: `C:\Users\user\AppData\Roaming\.minecraft`  
✅ injector.exe compilado e testado  
✅ Fase 1-2 funcionando (testes passaram)  
⚠️ **Faltam:**
- Fabric Loader 0.20.1 configurado em Minecraft
- client-native.dll compilada
- Fase 3-4 integradas na DLL

---

## Passo 1: Preparar Minecraft com Fabric

### 1.1 Instalar Fabric Loader (se não tiver)

```bash
# Baixar Fabric Installer
# https://fabricmc.net/use/installer/

# Executar installer
fabric-installer-x.y.z-universal.jar

# Selecionar:
# - Game directory: C:\Users\user\AppData\Roaming\.minecraft
# - Minecraft version: 1.21.11 (ou versão compatível)
# - Loader version: 0.20.1
# - Installer version: (latest)
```

### 1.2 Verificar que Fabric está instalado

```
C:\Users\user\AppData\Roaming\.minecraft\versions\
  └─ 1.21.11-fabric
      ├─ 1.21.11-fabric.jar
      └─ 1.21.11-fabric.json
```

---

## Passo 2: Compilar client-native.dll

**Status Atual:** dllmain.cpp pronto, Fase 3 estruturada

### 2.1 Compilar DLL com MinGW

```bash
cd C:\dir client\injector

# Compilar dllmain.cpp como DLL
g++ -O2 -Wall -Wextra -std=c++17 -Iinclude `
  -c src/dllmain.cpp -o Release/dllmain.o

g++ -shared -Wl,--subsystem,windows `
  Release/dllmain.o Release/jvm_bridge.o Release/classloader.o `
  -o Release/client-native.dll `
  -static-libgcc -static-libstdc++ `
  -lkernel32 -luser32 -ladvapi32 -lpsapi
```

**Esperado:** `Release/client-native.dll` (~500 KB)

---

## Passo 3: Executar Minecraft com Fabric

```bash
# Abrir Minecraft Launcher
# Selecionar versão: 1.21.11-fabric
# Clicar em "Play"

# Aguardar até:
# 1. Minecraft completamente carregado
# 2. Estar no menu principal ou em jogo
# 3. Nenhuma falha ao carregar mods
```

---

## Passo 4: Testar Descoberta de Processo

```bash
cd C:\dir client\injector\Release

# Terminal 2 (PowerShell) — enquanto Minecraft está rodando
.\injector.exe --find minecraft

# Output esperado:
# [*] Searching for: minecraft
# [+] Found candidates:
#   PID: 12345, Name: javaw.exe, x64: YES, Privileges: OK, JVM.dll: YES
```

**Copiar PID para próximo passo**

---

## Passo 5: Injetar DLL

```bash
# Substituir <PID> pelo PID encontrado em Passo 4
.\injector.exe --inject <PID> Release\client-native.dll

# Output esperado:
# [*] Injecting DLL into process <PID>
# [+] Remote memory allocated
# [+] DLL path written
# [+] Remote thread created
# [+] Waiting for DLL load... (timeout 5s)
# [+] DLL loaded successfully!
# [+] Handle: 0x...
```

---

## Passo 6: Validar Injeção

Depois de injetar, verifique em Minecraft:

1. **Console Java/Logs:**
   - Procure por mensagens de jvm_bridge_init()
   - Busque por ClassLoader discovery

2. **Comportamento:**
   - Minecraft deve continuar funcionando
   - Nenhum travamento
   - Nenhuma exceção em crash logs

3. **Verificar Logs:**
   ```
   C:\Users\user\AppData\Roaming\.minecraft\logs\latest.log
   ```

---

## Próximas Fases a Implementar

### Fase 3 (JVM Bridge) — Integração
- [ ] Incluir jvm_bridge.o na DLL
- [ ] Chamar jvm_bridge_init() em dllmain.cpp
- [ ] Log dos resultados

### Fase 4 (ClassLoader Discovery) — Integração
- [ ] Incluir classloader.o na DLL
- [ ] Chamar classloader_discover() com JvmContext
- [ ] Validar com FindClass("net/minecraft/client/MinecraftClient")

### Fase 5 (JAR Loader)
- [ ] jar_loader_attach() — adicionar JAR ao ClassLoader
- [ ] Usar reflexão JNI para URLClassLoader.addURL()

### Fase 6 (Entrypoint)
- [ ] entrypoint_invoke() — chamar método Java
- [ ] Exception handling

### Fase 7 (Integration)
- [ ] End-to-end testing em Minecraft real

---

## Troubleshooting

### Erro: "DLL not found"
```
Solução: Verificar caminho absoluto
  .\injector.exe --inject <PID> C:\dir client\injector\Release\client-native.dll
```

### Erro: "Process not found"
```
Solução: Minecraft não está rodando
  1. Verificar se Minecraft está aberto
  2. Usar: .\injector.exe --find java (para listar todos)
```

### Erro: "Access denied"
```
Solução: Privilégios insuficientes
  1. Executar PowerShell como Admin
  2. Ou executar Minecraft como Admin
```

### Minecraft trava após injeção
```
Solução: DLL provavelmente tem erro
  1. Verificar jvm_bridge_init() retorna código válido
  2. Verificar exceções JNI em logs
  3. Adicionar log debugging em dllmain.cpp
```

---

## Checklist Final

- [ ] Minecraft 1.21.11 com Fabric instalado
- [ ] injector.exe compilado e testando
- [ ] client-native.dll compilada
- [ ] Minecraft rodando
- [ ] PID descoberto com `--find minecraft`
- [ ] DLL injetada com `--inject <PID> ...`
- [ ] Minecraft continuou funcionando
- [ ] Logs mostram jvm_bridge_init() sucesso
- [ ] ClassLoader descoberto com sucesso
- [ ] Validação com MinecraftClient passou

---

**Status:** Pronto para Fase 3-4 integração

**Próximo:** Compilar client-native.dll com Fase 3 e testar com Minecraft
