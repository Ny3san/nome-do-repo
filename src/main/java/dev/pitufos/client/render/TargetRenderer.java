package dev.pitufos.client.render;

import dev.pitufos.client.memory.Layers;
import dev.pitufos.client.nativelib.Native;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.system.MemoryUtil;

/**
 * Draws a {@link TargetSet} as outlined/filled boxes with optional tracers and beams.
 * The heavy part (culling, fading, geometry expansion) runs in Rust when the native library is
 * available; the Java path below produces identical output.
 */
public final class TargetRenderer {
    public static final class Style {
        public boolean outline, fill, tracer, beam, fade, walls;
        public float lineWidth;
        public double range, beamHeight;
        public int beamColor;
    }

    /** Palette entry flags. */
    public static final int ENABLED = 1, DYE_OUTLINE = 2, DYE_FILL = 4, DYE_TRACER = 8;
    private static final double CULL_MARGIN = 12;

    private static ByteBuffer paletteBuf = ByteBuffer.allocateDirect(16 * 16).order(ByteOrder.nativeOrder());
    private static final ByteBuffer paramBuf = ByteBuffer.allocateDirect(24 * 8).order(ByteOrder.nativeOrder());

    /**
     * One slot per submission of a frame, so queued geometry survives until draw. Counting restarts every
     * frame: each slot keeps the size its module needs instead of all of them growing to the largest.
     */
    private static final ByteBuffer[] lineRing = new ByteBuffer[8], quadRing = new ByteBuffer[8];
    private static int ring;

    public static void beginFrame() { ring = 0; }

    private static ByteBuffer ensure(ByteBuffer[] r, int i, int bytes) {
        if (r[i] == null || r[i].capacity() < bytes) {
            if (r[i] != null) MemoryUtil.memFree(r[i]);
            r[i] = MemoryUtil.memAlloc(Math.max(bytes, 1 << 16)).order(ByteOrder.nativeOrder());
        }
        return r[i];
    }

    // WORLD layer: the output rings are rebuilt on demand, so a release just frees them.
    static {
        Layers.onRelease(Layers.Layer.WORLD, () -> {
            for (int i = 0; i < lineRing.length; i++) {
                if (lineRing[i] != null) MemoryUtil.memFree(lineRing[i]);
                if (quadRing[i] != null) MemoryUtil.memFree(quadRing[i]);
                lineRing[i] = quadRing[i] = null;
            }
        });
    }

    /**
     * @param palette per type: outline argb, fill argb, tracer argb, flags
     */
    public static void draw(LevelRenderContext ctx, TargetSet set, int[] palette, Style s) {
        if (set.size() == 0) return;
        EspDraw.View view = EspDraw.view();
        Vec3 from = s.tracer ? EspDraw.tracerOrigin() : null, eye = s.tracer ? EspDraw.tracerEye() : null;
        Render3D.Batch batch = Render3D.begin(ctx, view.cam, s.walls);
        if (Native.available()) drawNative(batch, view, set, palette, s, from, eye);
        else drawJava(batch, view, set, palette, s, from, eye);
        batch.draw();
    }

    private static void drawNative(Render3D.Batch batch, EspDraw.View v, TargetSet set, int[] palette, Style s, Vec3 from, Vec3 eye) {
        // grows once if a module has more types than fit (Base Finder has one per signal)
        if (palette.length * 4 > paletteBuf.capacity())
            paletteBuf = ByteBuffer.allocateDirect(palette.length * 4).order(ByteOrder.nativeOrder());
        for (int i = 0; i < palette.length; i++) paletteBuf.putInt(i * 4, palette[i]);
        ByteBuffer p = paramBuf;
        p.putDouble(0, v.cam.x).putDouble(8, v.cam.y).putDouble(16, v.cam.z);
        p.putDouble(24, v.fx()).putDouble(32, v.fy()).putDouble(40, v.fz());
        p.putDouble(48, s.range).putDouble(56, s.fade ? 1 : 0).putDouble(64, s.lineWidth);
        if (from != null) p.putDouble(72, from.x).putDouble(80, from.y).putDouble(88, from.z)
            .putDouble(144, eye.x).putDouble(152, eye.y).putDouble(160, eye.z);
        p.putDouble(96, s.beamHeight).putDouble(104, s.beamColor).putDouble(112, CULL_MARGIN);
        p.putDouble(120, (s.outline ? 1 : 0) | (s.fill ? 2 : 0) | (s.tracer ? 4 : 0) | (s.beam ? 8 : 0) | (s.walls ? 16 : 0));
        p.putDouble(128, v.coneCos).putDouble(136, v.coneSin);

        int n = set.size();
        int i = ring++ % lineRing.length;
        ByteBuffer lines = ensure(lineRing, i, n * 14 * 96);
        ByteBuffer quads = ensure(quadRing, i, s.fill ? n * 6 * 64 : 0);
        long r = Native.buildTargets(MemoryUtil.memAddress(set.buffer()), n, MemoryUtil.memAddress(paletteBuf),
            MemoryUtil.memAddress(p), MemoryUtil.memAddress(lines), MemoryUtil.memAddress(quads));
        batch.drawRaw(lines, (int) r, quads, (int) (r >>> 32));
    }

    private static int mul(int argb, float f) { return Colors.mulAlpha(argb, f); }

    private static void drawJava(Render3D.Batch batch, EspDraw.View v, TargetSet set, int[] pal, Style s, Vec3 from, Vec3 eye) {
        ByteBuffer b = set.buffer();
        double r2 = s.range * s.range;
        float tw = Math.max(1f, s.lineWidth * 0.75f);
        for (int k = 0, n = set.size(); k < n; k++) {
            int o = k * TargetSet.REC;
            int type = b.getInt(o + 48);
            int flags = pal[type * 4 + 3];
            if ((flags & ENABLED) == 0) continue;
            double x1 = b.getDouble(o), y1 = b.getDouble(o + 8), z1 = b.getDouble(o + 16);
            double x2 = b.getDouble(o + 24), y2 = b.getDouble(o + 32), z2 = b.getDouble(o + 40);
            double cx = (x1 + x2) * 0.5, cy = (y1 + y2) * 0.5, cz = (z1 + z2) * 0.5;
            double d2 = v.dist2(cx, cy, cz);
            if (d2 > r2) continue;
            if (!s.beam && !s.tracer && !v.inFront(cx, cy, cz, CULL_MARGIN)) continue;
            boolean seen = v.onScreen(cx, cy, cz, Math.sqrt((x2 - x1) * (x2 - x1) + (y2 - y1) * (y2 - y1) + (z2 - z1) * (z2 - z1)) * 0.5);
            // tracers and beams can be on screen while their box is not
            if (!seen && !s.tracer && !s.beam) continue;
            float f = s.fade ? (float) Math.max(0.1, 1.0 - Math.sqrt(d2) / s.range) : 1f;
            int outline = pal[type * 4], fill = pal[type * 4 + 1], tracer = pal[type * 4 + 2];
            int dye = b.getInt(o + 52) & 0xFFFFFF;
            if ((flags & DYE_OUTLINE) != 0) outline = (outline & 0xFF000000) | dye;
            if ((flags & DYE_FILL) != 0) fill = (fill & 0xFF000000) | dye;
            if ((flags & DYE_TRACER) != 0) tracer = (tracer & 0xFF000000) | dye;
            if (s.outline && seen) batch.outline(x1, y1, z1, x2, y2, z2, mul(outline, f), s.lineWidth);
            if (s.fill && seen) batch.fill(x1, y1, z1, x2, y2, z2, mul(fill, f));
            if (s.tracer) {
                // pulled in front of the camera and ends next to it: see lib.rs
                double dx = cx - eye.x, dy = cy - eye.y, dz = cz - eye.z;
                double along = dx * v.fx() + dy * v.fy() + dz * v.fz();
                double push = Math.max(0, Math.sqrt(Math.max(0, dx * dx + dy * dy + dz * dz - along * along)) * 0.1 - along);
                dx += v.fx() * push; dy += v.fy() * push; dz += v.fz() * push;
                double t2 = dx * dx + dy * dy + dz * dz;
                double near = s.walls && t2 > 0.36 ? 0.6 / Math.sqrt(t2) : 1;
                batch.line(from.x, from.y, from.z, eye.x + dx * near, eye.y + dy * near,
                    eye.z + dz * near, mul(tracer, f), tw);
            }
            if (s.beam) batch.line(cx, cy, cz, cx, cy + s.beamHeight, cz, mul(s.beamColor, f), tw);
        }
    }

    private TargetRenderer() {}
}
