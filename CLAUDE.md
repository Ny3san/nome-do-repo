# Los Pitufos client

Fabric client mod for Minecraft 26.2 (unobfuscated, Mojang names, Java 25, Loom 1.20, Gradle 9.9). Build: `./gradlew build`; run: `./gradlew runClient`.
JDK 25 lives at `C:/Users/user/.jdks/temurin25` (set via `org.gradle.java.home` in gradle.properties). The old 1.21.11 version (Yarn) is backed up in `backup-1.21.11/`.
World geometry goes through `LevelRenderEvents.COLLECT_SUBMITS` + `submitCustomGeometry` (see `render/Render3D`).

## Layout
- `modules/{combat,movement,misc,visual,DrDonut}` — one package per GUI category (`module/Category`). See `AGENTES.md` for placement. Register each module once in `ModuleManager`.
- `native/` — Rust cdylib (no dependencies, raw JNI). `cargo build --release` runs from Gradle (`buildNative`) and the DLL is bundled under `natives/`. Hot paths: `buildTargets` (ESP culling/fade/geometry) and `stepParticles` (menu). Every native call has a Java fallback (`TargetRenderer.drawJava`, `Backdrop.stepJava`); keep both identical when changing layouts (documented at the top of `native/src/lib.rs`).

## Performance rules
- No per-frame allocations in `onRender3d` / `Render3D` (no `new Vec3d`, `new Box`, varargs).
- Block-entity scans go through `render/ChunkScan` (per-chunk cache); apply range and toggles at render time.
- Cull by distance and camera side (`EspDraw.View`) before emitting geometry.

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
