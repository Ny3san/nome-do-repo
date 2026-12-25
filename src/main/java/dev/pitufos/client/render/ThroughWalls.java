package dev.pitufos.client.render;

import dev.pitufos.client.memory.Layers;
import java.util.Arrays;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeCollection;
import net.minecraft.client.renderer.feature.phase.FeatureRenderPhase;
import net.minecraft.client.renderer.feature.submit.SubmitNode;

/** Where {@link Render3D} submits its geometry. The 1.21.11 build has its own version of this file. */
public final class ThroughWalls {
    // Vanilla queues blended custom geometry before translucent terrain. Collect our
    // through-wall submits separately and transfer only those to the final pass.
    private static final class TopPass extends SubmitNodeCollection implements FeatureRenderPhase.Output {
        private SubmitNodeCollection destination;

        @Override public void accept(SubmitNode submit, boolean ordered) {
            destination.alwaysOnTop.submit(submit);
        }

        void flush() {
            if (destination == null) return;
            translucentCustomGeometry.sortInto(this);
            destination = null;
        }
    }

    private static final TopPass[] passes = new TopPass[3];

    static {
        Layers.onRelease(Layers.Layer.WORLD, () -> Arrays.fill(passes, null));
    }

    public static OrderedSubmitNodeCollector collector(LevelRenderContext ctx, boolean through, int order) {
        var target = ctx.submitNodeCollector().order(order);
        if (!through || !(target instanceof SubmitNodeCollection collection)) return target;
        TopPass pass = passes[order];
        if (pass == null) pass = passes[order] = new TopPass();
        pass.destination = collection;
        return pass;
    }

    public static void finish() {
        for (TopPass pass : passes) if (pass != null) pass.flush();
    }

    private ThroughWalls() {}
}
