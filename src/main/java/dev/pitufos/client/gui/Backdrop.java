package dev.pitufos.client.gui;

import com.mojang.blaze3d.platform.NativeImage;
import dev.pitufos.client.config.GuiSettings;
import dev.pitufos.client.memory.Layers;
import dev.pitufos.client.render.Colors;
import dev.pitufos.client.nativelib.Native;
import java.util.Random;
import org.lwjgl.system.MemoryUtil;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/** Dark glass over the game's menu blur, with optional fog and dust. */
final class Backdrop {
    private static final Identifier FOG_ID = Identifier.fromNamespaceAndPath("pitufosclient", "dynamic/fog");
    private static final Identifier GLASS_ID = Identifier.fromNamespaceAndPath("pitufosclient", "dynamic/glass");
    private static boolean fogReady, glassReady;

    // GUI layer: the fog texture is rebuilt the next time the menu opens.
    static {
        Layers.onRelease(Layers.Layer.GUI, () -> {
            var textures = Minecraft.getInstance().getTextureManager();
            if (fogReady) textures.release(FOG_ID);
            if (glassReady) textures.release(GLASS_ID);
            fogReady = glassReady = false;
        });
    }

    private static final int N = 54;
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
        MemoryUtil.memFree(petals);
    }

    private static final int PETALS = 46;
    /** Of the second menu; the layout is documented at stepPetals in native/src/lib.rs. */
    private final java.nio.ByteBuffer petals = MemoryUtil.memAlloc(PETALS * 40).order(java.nio.ByteOrder.nativeOrder());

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
        for (int i = 0; i < PETALS; i++) {
            float near = r.nextFloat(); // the big ones fall faster and show more
            for (float v : new float[] {r.nextFloat(), r.nextFloat(), 0.022f + near * 0.03f, 0.008f + r.nextFloat() * 0.014f, r.nextFloat() * 6.28f,
                (r.nextFloat() - 0.5f) * 1.6f, 1.4f + near * 1.9f, 0, 1, 0.35f + near * 0.5f}) petals.putFloat(v);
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

    // Bake the asymmetric light and fine grain once per GUI layer.
    private static final int TW = 512, TH = 288;

    private static float light(float x, float y) {
        float t = Math.max(0, 1 - x * x - y * y);
        return t * t;
    }

    private static void prepareGlass() {
        if (glassReady) return;
        NativeImage img = new NativeImage(TW, TH, false);
        Random grain = new Random(41);
        for (int y = 0; y < TH; y++) for (int x = 0; x < TW; x++) {
            float u = (float) x / TW, v = (float) y / TH;
            float shine = 23 * light((u - 0.26f) * 2, (v + 0.04f) * 1.45f)
                + 16 * light((u - 0.97f) * 2.8f, (v - 0.36f) * 1.55f)
                + 9 * light((u - 0.06f) * 3, (v - 0.83f) * 2);
            int l = Math.round(4 + shine + 3 * grain.nextFloat());
            int dx = Math.max(0, 7 - Math.min(x, TW - 1 - x));
            int dy = Math.max(0, 7 - Math.min(y, TH - 1 - y));
            int a = Math.clamp((62 - dx * dx - dy * dy) * 17, 0, 255);
            img.setPixel(x, y, (a << 24) | (l * 0x010101 + 0x0102));
        }
        Minecraft.getInstance().getTextureManager().register(GLASS_ID, new DynamicTexture(() -> "menu_glass", img));
        glassReady = true;
    }

    static void glass(GuiGraphicsExtractor c, int x, int y, int w, int h) {
        prepareGlass();
        for (int i = 9; i > 0; i -= 3)
            ClickGuiScreen.roundedSurface(c, x - i, y - i + 2, w + i * 2, h + i * 2, 11 + i,
                0x0D000000, 0x21000000, 0);
        ClickGuiScreen.roundedSurface(c, x - 1, y - 1, w + 2, h + 2, 12, 0x2BFFFFFF, 0x0CFFFFFF, 0);
        MenuBatch.flush(c);
        int alpha = Math.round(GuiSettings.TRANSLUCENCY.flt() * 2.4f);
        c.blit(RenderPipelines.GUI_TEXTURED, GLASS_ID, x, y, 0, 0, w, h, TW, TH, TW, TH, (alpha << 24) | 0xFFFFFF);
    }

    static void dim(GuiGraphicsExtractor c, int w, int h) {
        int dim = Math.round(GuiSettings.DIM.flt() * 1.8f);
        UiAtlas.gradient(c, 0, 0, w, h, (dim << 24) | 0x08090A, (dim << 24) | 0x010102);
    }

    /** Behind the second menu: petals instead of dust. */
    void petals(int w, int h, float dt, int color) {
        if (closed || !GuiSettings.PARTICLES.on()) return;
        time += dt;
        if (Native.available()) Native.stepPetals(MemoryUtil.memAddress(petals, 0), PETALS, dt, time);
        else JavaMenu.stepPetals(MemoryUtil.memAddress(petals, 0), PETALS, dt, time);
        for (int o = 0; o < PETALS * 40; o += 40) {
            float size = petals.getFloat(o + 24);
            MenuBatch.turned(Icons.PETAL, petals.getFloat(o) * w, petals.getFloat(o + 4) * h, size * petals.getFloat(o + 32), size,
                petals.getFloat(o + 28), Colors.alpha(o % 120 == 0 ? 0xFFFFF4FA : color, Math.round(255 * petals.getFloat(o + 36))));
        }
    }

    void render(GuiGraphicsExtractor c, int w, int h, float dt, float fade) {
        if (closed) return;
        time += dt;
        int big = Math.max(w, h);
        if (GuiSettings.FOG.on()) {
            ensureTexture();
            MenuBatch.flush(c);
            for (float[] b : BLOBS) {
                float ox = (float) Math.sin(time * b[4] + b[5]) * 0.07f;
                float oy = (float) Math.cos(time * b[4] * 0.8f + b[5]) * 0.05f;
                int a = Math.round(b[3] * 40 * fade);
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
                int s = (int) f(o + 6) + 1;
                UiAtlas.sprite(c, Icons.GLOW.ordinal(), x - s, y - s, s * 2, (Math.round(125 * tw * fade) << 24) | 0xF2F4F6);
            }
        }
    }
}
