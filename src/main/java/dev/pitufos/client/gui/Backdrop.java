package dev.pitufos.client.gui;

import com.mojang.blaze3d.platform.NativeImage;
import dev.pitufos.client.config.GuiSettings;
import dev.pitufos.client.memory.Layers;
import dev.pitufos.client.nativelib.Native;
import java.util.Random;
import org.lwjgl.system.MemoryUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/** Animated menu background: soft drifting fog plus twinkling star particles. */
final class Backdrop {
    private static final Identifier FOG_ID = Identifier.fromNamespaceAndPath("pitufosclient", "dynamic/fog");
    private static boolean fogReady;

    // GUI layer: the fog texture is rebuilt the next time the menu opens.
    static {
        Layers.onRelease(Layers.Layer.GUI, () -> {
            if (!fogReady) return;
            Minecraft.getInstance().getTextureManager().release(FOG_ID);
            fogReady = false;
        });
    }

    private static final int N = 110;
    // one record per particle, 8 floats: x y vx vy phase twinkle size out(twinkle value); stepped in Rust when available
    // Off-heap and freed in close(), not left to the GC.
    private final java.nio.ByteBuffer pd = MemoryUtil.memAlloc(N * 32).order(java.nio.ByteOrder.nativeOrder());
    private boolean closed;
    private float time;

    /** Frees the particle buffer; the backdrop draws nothing afterwards. */
    void close() {
        if (closed) return;
        closed = true;
        MemoryUtil.memFree(pd);
    }

    // fog blobs: x, y (0..1), radius (fraction of the larger screen side), alpha, drift speed, phase
    private static final float[][] BLOBS = {
        {0.50f, 0.52f, 0.62f, 0.20f, 0.10f, 0.0f},
        {0.18f, 0.22f, 0.50f, 0.15f, 0.07f, 1.7f},
        {0.85f, 0.30f, 0.55f, 0.16f, 0.08f, 3.1f},
        {0.72f, 0.88f, 0.58f, 0.16f, 0.06f, 4.6f},
        {0.12f, 0.85f, 0.45f, 0.09f, 0.09f, 2.3f},
    };

    private float f(int i) { return pd.getFloat(i * 4); }
    private void f(int i, float v) { pd.putFloat(i * 4, v); }

    private void stepJava(float dt) {
        for (int i = 0; i < N; i++) {
            int o = i * 8;
            float x = f(o) + f(o + 2) * dt, y = f(o + 1) + f(o + 3) * dt;
            if (y < -0.02f) { y = 1.02f; x = (x + 0.37f) % 1f; }
            if (x < -0.02f) x = 1.02f; else if (x > 1.02f) x = -0.02f;
            f(o, x); f(o + 1, y);
            f(o + 7, 0.11f + 0.09f * (float) Math.sin(time * f(o + 5) + f(o + 4)));
        }
    }

    Backdrop() {
        Random r = new Random(7);
        for (int i = 0; i < N; i++) {
            int o = i * 8;
            f(o, r.nextFloat()); f(o + 1, r.nextFloat());
            f(o + 2, (r.nextFloat() - 0.5f) * 0.006f); f(o + 3, -0.002f - r.nextFloat() * 0.006f);
            float roll = r.nextFloat();
            f(o + 6, roll < 0.06f ? 3f : roll < 0.35f ? 2f : 1f);
            f(o + 4, r.nextFloat() * 6.28f); f(o + 5, 0.4f + r.nextFloat() * 1.4f);
        }
    }

    private static void ensureTexture() {
        if (fogReady) return;
        int s = 64;
        NativeImage img = new NativeImage(s, s, false);
        for (int y = 0; y < s; y++) for (int x = 0; x < s; x++) {
            double dx = (x + 0.5) / s * 2 - 1, dy = (y + 0.5) / s * 2 - 1;
            double d = Math.sqrt(dx * dx + dy * dy);
            double t = Math.max(0, 1 - d);
            double a = t * t * (3 - 2 * t); // smoothstep falloff
            img.setPixel(x, y, ((int) Math.round(a * 255) << 24) | 0xFFFFFF);
        }
        Minecraft.getInstance().getTextureManager().register(FOG_ID, new DynamicTexture(() -> "pitufos_fog", img));
        fogReady = true;
    }

    private static void glow(GuiGraphicsExtractor c, int cx, int cy, int r, int argb) {
        c.blit(RenderPipelines.GUI_TEXTURED, FOG_ID, cx - r, cy - r, 0f, 0f, r * 2, r * 2, 64, 64, 64, 64, argb);
    }

    void render(GuiGraphicsExtractor c, int w, int h, float dt, float fade) {
        if (closed) return;
        if (GuiSettings.FOG.on() || GuiSettings.PARTICLES.on()) ensureTexture();
        time += dt;
        // Keep bright terrain out of the menu even with legacy dim settings.
        c.fill(0, 0, w, h, (Math.round(238 * fade) << 24) | 0x121517);
        int dim = Math.round(GuiSettings.DIM.flt() / 100f * 255 * fade);
        c.fillGradient(0, 0, w, h, (dim << 24) | 0x101315, (dim << 24) | 0x07090A);

        int big = Math.max(w, h);
        if (GuiSettings.FOG.on()) {
            for (float[] b : BLOBS) {
                float ox = (float) Math.sin(time * b[4] + b[5]) * 0.07f;
                float oy = (float) Math.cos(time * b[4] * 0.8f + b[5]) * 0.05f;
                int a = Math.round(b[3] * 55 * fade);
                glow(c, Math.round((b[0] + ox) * w), Math.round((b[1] + oy) * h), Math.round(b[2] * big), (a << 24) | 0xA9B0B5);
            }
        }
        if (GuiSettings.PARTICLES.on()) {
            if (Native.available()) Native.stepParticles(MemoryUtil.memAddress(pd), N, dt, time);
            else stepJava(dt);
            for (int i = 0; i < N; i++) {
                int o = i * 8;
                float tw = f(o + 7);
                int x = Math.round(f(o) * w), y = Math.round(f(o + 1) * h);
                int s = (int) f(o + 6);
                if (s >= 3) {
                    glow(c, x, y, 7, (Math.round(70 * tw * fade) << 24) | 0xE8ECF0);
                    c.fill(x, y, x + 2, y + 2, (Math.round(230 * tw * fade) << 24) | 0xFFFFFF);
                } else {
                    c.fill(x, y, x + s, y + s, (Math.round((s == 2 ? 190 : 120) * tw * fade) << 24) | 0xF2F4F6);
                }
            }
        }
    }
}
