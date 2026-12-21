package dev.pitufos.client.modules.visual;

import dev.pitufos.client.module.Category;
import dev.pitufos.client.module.Module;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionEvents;
import net.minecraft.client.renderer.LightmapRenderStateExtractor;

public final class Fullbright extends Module {
    public Fullbright() {
        super("Fullbright", "Lights up dark areas without changing your video settings.", Category.VISUAL, "World");
        // Vanilla rebuilds this state before level extraction on every lightmap update.
        LevelExtractionEvents.END_EXTRACTION.register(context -> {
            if (!isEnabled()) return;
            var light = mc.gameRenderer.gameRenderState().lightmapRenderState;
            if (!light.needsUpdate) return;
            light.ambientColor = LightmapRenderStateExtractor.WHITE;
            light.darknessEffectScale = 0;
            light.bossOverlayWorldDarkening = 0;
        });
    }
}
