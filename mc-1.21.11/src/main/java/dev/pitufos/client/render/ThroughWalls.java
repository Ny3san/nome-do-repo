package dev.pitufos.client.render;

import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeCollection;
import net.minecraft.client.renderer.SubmitNodeStorage;
import net.minecraft.client.renderer.feature.CustomFeatureRenderer;

/**
 * 1.21.11 has no phases for custom geometry: it would land under the chests of the same frame. Both kinds wait in their
 * own storage and are drawn where 26.2 does it: depth-tested before translucent terrain, through walls after everything.
 */
public final class ThroughWalls {
    /** Vanilla's line format has no padding after the normal here (23 bytes); the native library writes 26.2's 24. */
    static final VertexFormat LINE_FORMAT = VertexFormat.builder()
        .add("Position", VertexFormatElement.POSITION).add("Color", VertexFormatElement.COLOR)
        .add("Normal", VertexFormatElement.NORMAL).padding(1).add("LineWidth", VertexFormatElement.LINE_WIDTH).build();

    private static final SubmitNodeStorage DEPTH = new SubmitNodeStorage(), TOP = new SubmitNodeStorage();
    private static final CustomFeatureRenderer GEOMETRY = new CustomFeatureRenderer();

    static {
        WorldRenderEvents.BEFORE_TRANSLUCENT.register(ctx -> draw(DEPTH));
        WorldRenderEvents.END_MAIN.register(ctx -> draw(TOP));
    }

    public static OrderedSubmitNodeCollector collector(WorldRenderContext ctx, boolean through, int order) {
        return (through ? TOP : DEPTH).order(order);
    }

    /** Nothing to hand over here; the events above draw. */
    public static void finish() {}

    private static void draw(SubmitNodeStorage storage) {
        var buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        for (SubmitNodeCollection submits : storage.getSubmitsPerOrder().values()) GEOMETRY.render(submits, buffers);
        buffers.endBatch();
        storage.clear();
        storage.endFrame();
    }

    private ThroughWalls() {}
}
