# Guia de agentes e módulos

Este arquivo define a organização esperada do cliente Los Pitufos. Toda alteração nova deve seguir estas regras para manter o menu, o registro e o ciclo de vida consistentes.

## Categorias e pastas

Cada módulo fica exatamente na pasta que corresponde à categoria exibida no GUI. O pacote Java e o valor usado no construtor devem usar a mesma categoria.

| Categoria | Pasta e pacote | Conteúdo |
|---|---|---|
| Combat | `modules/combat` | Combate automático, armas, escudos e totens |
| Movement | `modules/movement` | Voo, velocidade, passo e movimentação |
| Misc | `modules/misc` | Utilitários, privacidade (Streamer Mode), interação e filtros compartilhados como AntiBot |
| Visual | `modules/visual` | ESP, iluminação, câmera, efeitos de tela e destaque de itens |
| DrDonut | `modules/DrDonut` | Ferramentas específicas do DrDonut e localização |

O nome do pacote deve ser `dev.pitufos.client.modules.<pasta>`. Um módulo Visual deve usar `Category.VISUAL`, por exemplo `PlayerESP` em `modules/visual`.

## Registro obrigatório

O AntiBot fica em Misc → Filters. Todo módulo que avalia outros jogadores deve ignorar quem retornar `true` em `AntiBot.isBot(player)` antes de marcar, contar, alertar ou selecionar alvos. A regra vale para PlayerESP, BaseFinder e AutoMace. Com o filtro ligado, nomes inválidos e perfis ausentes do TAB ficam de fora. Desligado, o filtro deixa passar todos os jogadores. Teste os dois estados ao adicionar um módulo.

Todo módulo precisa ser importado e instanciado uma vez no construtor de `module/ModuleManager.java`. A ordem do registro define a ordem em algumas telas. Não registre uma classe duplicada nem deixe uma classe em uma pasta diferente da categoria.

## Interface de módulo

Um módulo estende `dev.pitufos.client.module.Module` e chama o construtor com nome, descrição, categoria e grupo. Use os ciclos existentes:

- `onEnable` para iniciar ou limpar estado.
- `onDisable` para liberar estado próprio.
- `onTick` para lógica periódica e coleta de dados.
- `onPreTick` para agir antes de o vanilla ler cliques e mirar (início do tick).
- `onKeybind` para o que o bind faz; o padrão é `toggle()`. `bindDown()` diz se o bind (tecla ou botão do mouse) está pressionado.
- `Rotations.silent(player, ponto)` para mirar sem mover a câmera; chame a cada `onPreTick` enquanto precisar.
- `onRender3d(LevelRenderContext)` somente para emitir geometria já preparada.
- `add(new Setting(...))` para todas as opções exibidas no GUI.

O módulo não deve criar seu próprio loop, thread de renderização ou tela. O `ModuleManager` chama `onTick` e `onRender3d` apenas quando o módulo está ativo.

## Regras de renderização e ESP

Geometria de mundo deve usar `LevelRenderEvents.COLLECT_SUBMITS` através do fluxo `ModuleManager -> Render3D`. Para caixas com alcance, preenchimento, contorno, tracers ou beams, reutilize `TargetSet`, `TargetRenderer`, `EspDraw.View` e `Colors`.

Não aloque objetos por frame em `onRender3d`. Não use `new Vec3`, `new Box`, listas temporárias, varargs ou varreduras de block entities por frame. Use `ChunkScan` para block entities, atualize caches em `onTick`, aplique toggles e alcance no render e faça culling por distância e lado da câmera.

Qualquer chamada nativa precisa de uma implementação Java equivalente. O layout de buffers deve continuar igual em `native/src/lib.rs`, `TargetRenderer.drawNative` e `TargetRenderer.drawJava`.

## Memória e descarte

Caches, texturas e buffers de longa duração pertencem a uma camada de `memory/Layers`. Registre um callback `Layers.onRelease` no momento da criação. Buffers off-heap usam `MemoryUtil.memAlloc` e `MemoryUtil.memFree`.

O descarte acontece no tick do cliente ou em handlers de input. Nunca libere um buffer enquanto o callback de desenho daquele frame ainda estiver enfileirado. `WORLD` é liberada ao trocar de mundo ou dimensão e quando o módulo é desativado.

## Configurações

Use `BoolSetting`, `NumberSetting`, `RangeSetting`, `ModeSetting`, `ColorSetting`, `TextSetting`, `KeybindSetting` e `HeaderSetting`. Toda configuração deve ter um nome estável, valores dentro de limites válidos e `visibleWhen` quando depender de outra opção. Não crie configurações que não sejam usadas pela implementação. Em ESPs e finders, separe as opções com `HeaderSetting` nesta ordem, usando só as seções que o módulo precisa: Targets (ou Search), Inspection, Display, Lines, Colors.

## Checklist antes de publicar

1. Arquivo, pacote e `Category` correspondem à mesma categoria.
2. O módulo foi adicionado uma única vez ao `ModuleManager`.
3. Recursos temporários têm descarte registrado em `Layers`.
4. Renderização não aloca por frame e possui culling.
5. `./gradlew build` passa com Java 25.
6. O JAR não contém classes de teste ou módulos removidos.
