package dev.pitufos.client.render;

import com.mojang.blaze3d.pipeline.DepthStencilState;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.CompareOp;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.OrderedSubmitNodeCollector;
import net.minecraft.client.renderer.SubmitNodeCollection;
import net.minecraft.client.renderer.feature.phase.FeatureRenderPhase;
import net.minecraft.client.renderer.feature.submit.SubmitNode;
import dev.pitufos.client.memory.Layers;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import java.util.Arrays;

/**
 * Minimal world renderer for boxes and lines (26.x submit-node API). Geometry is recorded into
 * primitive arrays (no per-frame object allocation) and handed to the level renderer through
 * {@code SubmitNodeCollector.submitCustomGeometry}. Coordinates are world coordinates; the
 * camera offset is applied here, so call from LevelRenderEvents.COLLECT_SUBMITS.
 */
public final class Render3D {
    private static RenderType linesWalls, linesDepth, quadsWalls, quadsDepth;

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

    private static TopPass shapes, labels;

    static {
        Layers.onRelease(Layers.Layer.WORLD, () -> { shapes = null; labels = null; });
    }

    public static OrderedSubmitNodeCollector collector(LevelRenderContext ctx, boolean through, boolean label) {
        if (!through) return ctx.submitNodeCollector();
        TopPass pass = label ? labels : shapes;
        if (pass == null || pass.destination == null) {
            var destination = ctx.submitNodeCollector().order(label ? 1 : 0);
            if (!(destination instanceof SubmitNodeCollection collection)) return destination;
            if (pass == null) {
                pass = new TopPass();
                if (label) labels = pass;
                else shapes = pass;
            }
            pass.destination = collection;
        }
        return pass;
    }

    public static void finish() {
        if (shapes != null) shapes.flush();
        if (labels != null) labels.flush();
    }

    private static void init() {
        if (linesWalls != null) return;
        linesWalls = RenderType.create("pitufos_lines_walls", RenderSetup.builder(linePipeline("lines_walls", CompareOp.ALWAYS_PASS)).createRenderSetup());
        linesDepth = RenderType.create("pitufos_lines_depth", RenderSetup.builder(linePipeline("lines_depth", CompareOp.GREATER_THAN_OR_EQUAL)).createRenderSetup());
        quadsWalls = RenderType.create("pitufos_quads_walls", RenderSetup.builder(quadPipeline("quads_walls", CompareOp.ALWAYS_PASS)).createRenderSetup());
        quadsDepth = RenderType.create("pitufos_quads_depth", RenderSetup.builder(quadPipeline("quads_depth", CompareOp.GREATER_THAN_OR_EQUAL)).createRenderSetup());
    }

    private static RenderPipeline linePipeline(String id, CompareOp depth) {
        return RenderPipeline.builder(RenderPipelines.LINES_SNIPPET)
            .withLocation(Identifier.fromNamespaceAndPath("pitufosclient", "pipeline/" + id))
            .withDepthStencilState(new DepthStencilState(depth, false))
            .build();
    }

    private static RenderPipeline quadPipeline(String id, CompareOp depth) {
        return RenderPipeline.builder(RenderPipelines.DEBUG_FILLED_SNIPPET)
            .withLocation(Identifier.fromNamespaceAndPath("pitufosclient", "pipeline/" + id))
            .withDepthStencilState(new DepthStencilState(depth, false))
            .withCull(false)
            .build();
    }

    /** One frame's worth of geometry for a single module. */
    public static final class Batch {
        private final LevelRenderContext ctx;
        private final Vec3 cam;
        private final boolean throughWalls;
        // lines: 10 floats each (x1 y1 z1 x2 y2 z2 nx ny nz width) + 1 color
        private float[] ld = new float[0];
        private int[] lc = new int[0];
        private int ln;
        // quads: 12 floats each + 1 color
        private float[] qd = new float[0];
        private int[] qc = new int[0];
        private int qn;

        private Batch(LevelRenderContext ctx, Vec3 cam, boolean throughWalls) {
            this.ctx = ctx;
            this.cam = cam;
            this.throughWalls = throughWalls;
        }

        public void line(Vec3 a, Vec3 b, int argb, float width) {
            line(a.x, a.y, a.z, b.x, b.y, b.z, argb, width);
        }

        public void line(double ax, double ay, double az, double bx, double by, double bz, int argb, float width) {
            float dx = (float) (bx - ax), dy = (float) (by - ay), dz = (float) (bz - az);
            float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
            if (len < 1e-6f) return;
            float inv = 1f / len;
            int i = ln * 10;
            if (i + 10 > ld.length) { ld = Arrays.copyOf(ld, Math.max(640, ld.length * 2)); lc = Arrays.copyOf(lc, ld.length / 10); }
            ld[i] = (float) (ax - cam.x); ld[i + 1] = (float) (ay - cam.y); ld[i + 2] = (float) (az - cam.z);
            ld[i + 3] = (float) (bx - cam.x); ld[i + 4] = (float) (by - cam.y); ld[i + 5] = (float) (bz - cam.z);
            ld[i + 6] = dx * inv; ld[i + 7] = dy * inv; ld[i + 8] = dz * inv; ld[i + 9] = width;
            lc[ln++] = argb;
        }

        public void outline(AABB bx, int argb, float width) {
            outline(bx.minX, bx.minY, bx.minZ, bx.maxX, bx.maxY, bx.maxZ, argb, width);
        }

        public void outline(double x1, double y1, double z1, double x2, double y2, double z2, int argb, float width) {
            line(x1, y1, z1, x2, y1, z1, argb, width);
            line(x2, y1, z1, x2, y1, z2, argb, width);
            line(x2, y1, z2, x1, y1, z2, argb, width);
            line(x1, y1, z2, x1, y1, z1, argb, width);
            line(x1, y2, z1, x2, y2, z1, argb, width);
            line(x2, y2, z1, x2, y2, z2, argb, width);
            line(x2, y2, z2, x1, y2, z2, argb, width);
            line(x1, y2, z2, x1, y2, z1, argb, width);
            line(x1, y1, z1, x1, y2, z1, argb, width);
            line(x2, y1, z1, x2, y2, z1, argb, width);
            line(x2, y1, z2, x2, y2, z2, argb, width);
            line(x1, y1, z2, x1, y2, z2, argb, width);
        }

        public void fill(AABB bx, int argb) {
            fill(bx.minX, bx.minY, bx.minZ, bx.maxX, bx.maxY, bx.maxZ, argb);
        }

        public void fill(double bx1, double by1, double bz1, double bx2, double by2, double bz2, int argb) {
            float x1 = (float) (bx1 - cam.x), y1 = (float) (by1 - cam.y), z1 = (float) (bz1 - cam.z);
            float x2 = (float) (bx2 - cam.x), y2 = (float) (by2 - cam.y), z2 = (float) (bz2 - cam.z);
            quad(argb, x1, y1, z1, x2, y1, z1, x2, y1, z2, x1, y1, z2); // down
            quad(argb, x1, y2, z1, x1, y2, z2, x2, y2, z2, x2, y2, z1); // up
            quad(argb, x1, y1, z1, x1, y2, z1, x2, y2, z1, x2, y1, z1); // north
            quad(argb, x1, y1, z2, x2, y1, z2, x2, y2, z2, x1, y2, z2); // south
            quad(argb, x1, y1, z1, x1, y1, z2, x1, y2, z2, x1, y2, z1); // west
            quad(argb, x2, y1, z1, x2, y2, z1, x2, y2, z2, x2, y1, z2); // east
        }

        /** A free quad, corners in world coordinates, for flat camera-facing shapes. */
        public void face(double x1, double z1, double x2, double z2, double y1, double y2, int argb) {
            float ax = (float) (x1 - cam.x), az = (float) (z1 - cam.z), bx = (float) (x2 - cam.x), bz = (float) (z2 - cam.z);
            float lo = (float) (y1 - cam.y), hi = (float) (y2 - cam.y);
            quad(argb, ax, lo, az, bx, lo, bz, bx, hi, bz, ax, hi, az);
        }

        private void quad(int c, float ax, float ay, float az, float bx, float by, float bz,
                          float cx, float cy, float cz, float dx, float dy, float dz) {
            int i = qn * 12;
            if (i + 12 > qd.length) { qd = Arrays.copyOf(qd, Math.max(768, qd.length * 2)); qc = Arrays.copyOf(qc, qd.length / 12); }
            qd[i] = ax; qd[i + 1] = ay; qd[i + 2] = az; qd[i + 3] = bx; qd[i + 4] = by; qd[i + 5] = bz;
            qd[i + 6] = cx; qd[i + 7] = cy; qd[i + 8] = cz; qd[i + 9] = dx; qd[i + 10] = dy; qd[i + 11] = dz;
            qc[qn++] = c;
        }

        /** Queues records built by the native library (see native/src/lib.rs for the layout). */
        public void drawRaw(java.nio.ByteBuffer lines, int lineCount, java.nio.ByteBuffer quads, int quadCount) {
            var collector = collector(ctx, throughWalls, false);
            var pose = ctx.poseStack();
            if (quadCount > 0) {
                collector.submitCustomGeometry(pose, throughWalls ? quadsWalls : quadsDepth, (p, vc) -> {
                    for (int k = 0; k < quadCount; k++) {
                        int o = k * 52;
                        int c = quads.getInt(o + 48);
                        for (int v = 0; v < 4; v++) vc.addVertex(p, quads.getFloat(o + v * 12), quads.getFloat(o + v * 12 + 4), quads.getFloat(o + v * 12 + 8)).setColor(c);
                    }
                });
            }
            if (lineCount > 0) {
                collector.submitCustomGeometry(pose, throughWalls ? linesWalls : linesDepth, (p, vc) -> {
                    for (int k = 0; k < lineCount; k++) {
                        int o = k * 44;
                        float nx = lines.getFloat(o + 24), ny = lines.getFloat(o + 28), nz = lines.getFloat(o + 32), w = lines.getFloat(o + 36);
                        int c = lines.getInt(o + 40);
                        vc.addVertex(p, lines.getFloat(o), lines.getFloat(o + 4), lines.getFloat(o + 8)).setColor(c).setNormal(p, nx, ny, nz).setLineWidth(w);
                        vc.addVertex(p, lines.getFloat(o + 12), lines.getFloat(o + 16), lines.getFloat(o + 20)).setColor(c).setNormal(p, nx, ny, nz).setLineWidth(w);
                    }
                });
            }
        }

        /** Hands everything queued in this batch to the level renderer. */
        public void draw() {
            var collector = collector(ctx, throughWalls, false);
            var pose = ctx.poseStack();
            if (qn > 0) {
                final float[] d = qd; final int[] c = qc; final int n = qn;
                collector.submitCustomGeometry(pose, throughWalls ? quadsWalls : quadsDepth, (p, vc) -> {
                    for (int k = 0; k < n; k++) {
                        int o = k * 12;
                        for (int v = 0; v < 4; v++) vc.addVertex(p, d[o + v * 3], d[o + v * 3 + 1], d[o + v * 3 + 2]).setColor(c[k]);
                    }
                });
                qn = 0;
            }
            if (ln > 0) {
                final float[] d = ld; final int[] c = lc; final int n = ln;
                collector.submitCustomGeometry(pose, throughWalls ? linesWalls : linesDepth, (p, vc) -> {
                    for (int k = 0; k < n; k++) {
                        int o = k * 10;
                        vc.addVertex(p, d[o], d[o + 1], d[o + 2]).setColor(c[k]).setNormal(p, d[o + 6], d[o + 7], d[o + 8]).setLineWidth(d[o + 9]);
                        vc.addVertex(p, d[o + 3], d[o + 4], d[o + 5]).setColor(c[k]).setNormal(p, d[o + 6], d[o + 7], d[o + 8]).setLineWidth(d[o + 9]);
                    }
                });
                ln = 0;
            }
        }
    }

    public static Batch begin(LevelRenderContext ctx, Vec3 cameraPos, boolean throughWalls) {
        init();
        return new Batch(ctx, cameraPos, throughWalls);
    }

    private Render3D() {}
}
