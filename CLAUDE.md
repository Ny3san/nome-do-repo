# Los Pitufos client

Fabric client mod for Minecraft 26.2 (unobfuscated, Mojang names, Java 25, Loom 1.20, Gradle 9.9). Build: `./gradlew build`; run: `./gradlew runClient`.
JDK 25 lives at `C:/Users/user/.jdks/temurin25` (set via `org.gradle.java.home` in gradle.properties). The old 1.21.11 version (Yarn) is backed up in `backup-1.21.11/`.
Extra 1.21.11 build of this same code: `./gradlew -p mc-1.21.11 build`. It copies `src/` with the renames listed in `mc-1.21.11/build.gradle`; a file in `mc-1.21.11/src` replaces the one with the same path. 26.2 stays the main version.
World geometry goes through `LevelRenderEvents.COLLECT_SUBMITS` + `submitCustomGeometry` (see `render/Render3D`).

## Layout
- `modules/{combat,movement,misc,visual,DrDonut}` — one package per GUI category (`module/Category`). See `AGENTES.md` for placement. Register each module once in `ModuleManager`.
- `native/` — Rust cdylib (no dependencies, raw JNI). `cargo build --release` runs from Gradle (`buildNative`) and the DLL is bundled under `natives/`. Hot paths: `buildTargets` (ESP culling/fade/geometry) and `buildMenu` (menu drawing), `stepParticles` and `stepPetals` (menu). Every native call has a Java fallback (`TargetRenderer.drawJava`, `Backdrop.stepJava`, `gui/JavaMenu`); keep both identical when changing layouts (documented at the top of `native/src/lib.rs`).

- `config/Profiles` owns the files in `config/pitufosclient/` (index, one file per profile); `command/PitufosCommands` has `/profile`. Commands, files and user-facing rules are in `README.md`.
- `./gradlew check` runs `SelfCheck` (Streamer Mode patterns, profile matching, combat math); `cargo test` in `native/` checks the geometry.
- `./gradlew runClientGameTest` plays the combat techniques in a real game against a second server player (`src/gametest`, own world in `build/run`, about 4 minutes). `PITUFOS_ONLY=AutoCobweb,DTap` limits it to some scenarios.
- `DRAY_DIR="<folder with drayic-bots-*.jar and map/Dray Map>" ./gradlew runClientGameTest` plays drills of the Drayic practice map instead (`DrayicGameTest`), each with the module off and on; the map counts the points.
- Two menus, same modules and input: `gui/ClickGuiScreen` (classic) and its subclass `gui/PitufosV2Screen` (flower), chosen by `GuiSettings.V2`; open them with `ClickGuiScreen.open()`. Both draw through `gui/MenuBatch`, one element per frame: use `UiAtlas`/`MenuBatch.clip`, and call `MenuBatch.flush` before drawing anything else (items, skins, vanilla text).
- The `group` of a module is its section in the list, a key of `ClickGuiScreen.GROUPS`; in Combat it is the game mode (Crystal, Cart, Spear x Mace, UHC, Nether Pot, Sword). User-facing times are in ms (`CombatRules.ms`), ticks only inside the code.
- `Module.addBindMode()` gives a module the Hold/Toggle row; keyed modules (`Combo`, AutoHitCrystal) do not take it.
- Multi-step combat modules extend `modules/combat/Combo` (one sequence at a time, tick limit, cancel, swap back). Movement keys go through `KeyTaps`. Modules that hit players by themselves extend `AutoHit` (charge, delay, shield, crits). `HitSelect` runs first in `ModuleManager`, before anything that takes the player's clicks.

## Performance rules
- No per-frame allocations in `onRender3d` / `Render3D` (no `new Vec3d`, `new Box`, varargs).
- Block-entity scans go through `render/ChunkScan` (per-chunk cache); apply range and toggles at render time.
- `buildTargets` writes Minecraft's own vertex formats; `BufferBuilderMixin` copies them in one block. Per-vertex `VertexConsumer` calls are only the fallback (shader mods, moved pose).
- Submit fills, lines and labels with their own `Render3D` order. Vanilla batches one order in a HashMap, so the draw order inside it is random per start.
- Cull by distance and camera side (`EspDraw.View`) before emitting geometry.

## Combat rules (Grim)
Apply to everything in `modules/combat` and to any module that attacks, clicks, rotates or swaps slots. The name in parentheses is the Grim check each rule avoids. `CombatRules` and `SlotSwap` have the shared pieces; use them instead of new ones.
**The user's delay wins**: every delay slider starts at 0, and 0 ms acts in the next possible tick. No hidden minimum waits, no waiting for attack charge, no pausing while the player walks, attacks or is knocked back.
1. **Packet order** (`Post`, `RotationPlace`): attack, item use, interaction and rotation happen in `onPreTick`, before the tick's `flying` packet. `onTick` runs after it and only finishes state; it never sends a new rotation, attack or interaction.
2. **Slot and click** (`MultiActionsC`, `PacketOrderE`):
   - A module swaps and then clicks, never the other way around in one tick: the swap back waits for the next tick (`SlotSwap.back`). Only Safe Anchor's `Silent` swap breaks this, by the user's choice.
   - Modules that click the inventory by themselves do it only while the player stands still. Hotbar swaps have no such limit.
3. **Timer** (`TimerLimit`): at most one click per module and tick, never two `USE_ITEM`. Count delays in ticks (`CombatRules.ticks`), not `nanoTime`/`getMillis`.
4. **Movement** (`Simulation`, `Phase`):
   - Never freeze or restore keys for a tick (`setDown(false)` + `KeyMapping.setAll()`); never write position or velocity.
   - Before placing a block, check it against the player's hitbox and path (`CombatRules.spot`); if they intersect, postpone.
5. **Placement** (`AirLiquidPlace`): send `USE_ITEM` only with the real vanilla `hitResult`, `Type.BLOCK`, on the intended block and inside `blockInteractionRange()`. Detonate anchors with a non-block item when possible, so Grim does not simulate a ghost block.
6. **Explosion** (`AntiExplosion`): keep vanilla knockback. Never detonate in the same tick as a placement. Never leave the blast radius through packets.
7. **Reach**: respect `entityInteractionRange()` and `blockInteractionRange()`.
8. **Automation**: servers can still detect macro patterns, more so at 0 ms. Never promise "zero ban" in descriptions or docs.

## Memory: CPC (camada por camada)
`memory/Layers` owns every long-lived allocation. A layer loads lazily and is released as a whole when left: `WORLD` (ESP chunk caches + off-heap buffers; released on join/dimension change/disconnect and when a module is disabled), `GUI` (menu atlas, fog texture; released when the ClickGUI closes), `HEADS` (friend head textures; released when the Friends panel is left).
- New cache/texture/buffer? Register `Layers.onRelease(layer, ...)` where it is created and free it there. Off-heap buffers use `MemoryUtil.memAlloc/memFree`, not `allocateDirect` (the GC frees those too late).
- Release only from the client tick or input handlers, never while a frame's draw callback is queued.

## Ponytail (lazy-senior-dev rules)
Ponytail (https://github.com/DietrichGebert/ponytail) is a skill/plugin pack that pushes toward the smallest complete change: "the best code is the code you never wrote".
- Prefer deleting or reusing existing code over adding new code; no speculative abstractions.
- Make the smallest change that fully solves the task; don't refactor unrelated code.
- Install (type each as its own prompt in Claude Code):
  - `/plugin marketplace add DietrichGebert/ponytail`
  - `/plugin install ponytail@ponytail`
- Only install it from `DietrichGebert/ponytail` on GitHub. Needs `node` on PATH for its hooks.
