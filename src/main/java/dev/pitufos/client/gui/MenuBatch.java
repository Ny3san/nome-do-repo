package dev.pitufos.client.gui;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.pitufos.client.memory.Layers;
import dev.pitufos.client.mixin.GuiGraphicsExtractorAccessor;
import dev.pitufos.client.nativelib.Native;
import dev.pitufos.client.render.Colors;
import dev.pitufos.client.render.RawVertices;
import java.util.Arrays;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.state.gui.GuiElementRenderState;
import org.lwjgl.system.MemoryUtil;

/**
 * Everything the menu draws from {@link UiAtlas} (glyphs, icons, rounded surfaces, fills) goes to the game as one
 * element instead of one per glyph and corner. Java writes short commands; Rust clips them and writes the vertices.
 * Anything else that draws (items, skins, vanilla text) calls {@link #flush} first, which keeps the order.
 */
final class MenuBatch {
    // command layout: see native/src/lib.rs
    private static final int COMMAND = 48, VERTEX = 24, MOST_VERTICES = 28, SHAPE_VERTICES = 2040;
    private static final int QUAD = 0, ROUND = 1, TURN = 2, POSE = 3, CLIP = 4, SHAPE = 5;
    static final int PETAL = 0, HEXAGON = 1, RECTANGLE = 2;

    private static GuiGraphicsExtractor target;
    private static long commands, vertices;
    private static int capacity, verticesCapacity, used, sent, shapes;
    private static final float[] pose = new float[6], clips = new float[4 * 8];
    private static int clip;
    private static boolean clipChanged;
    /** Fades everything that follows. */
    static float alpha = 1;

    static {
        Layers.onRelease(Layers.Layer.GUI, () -> {
            MemoryUtil.nmemFree(commands);
            MemoryUtil.nmemFree(vertices);
            commands = vertices = capacity = verticesCapacity = used = sent = 0;
        });
    }

    /** Whether this drawing is being collected. */
    static boolean on(GuiGraphicsExtractor c) { return target == c; }

    static void begin(GuiGraphicsExtractor c) {
        target = c;
        used = sent = clip = shapes = 0;
        alpha = 1;
        restate();
    }

    static void end() {
        flush(target);
        target = null;
    }

    /** Every element starts from an unknown state. */
    private static void restate() {
        Arrays.fill(pose, Float.NaN);
        clipChanged = true;
    }

    /** Hands over what was collected, so that whatever is drawn next lands on top of it. */
    static void flush(GuiGraphicsExtractor c) {
        if (!on(c) || used == sent) return;
        var atlas = Minecraft.getInstance().getTextureManager().getTexture(UiAtlas.ID);
        ((GuiGraphicsExtractorAccessor) c).pitufos$state().addGuiElement(new Element(sent, used - sent, (used - sent) * MOST_VERTICES + shapes * SHAPE_VERTICES,
            TextureSetup.singleTexture(atlas.getTextureView(), atlas.getSampler()), new ScreenRectangle(0, 0, c.guiWidth(), c.guiHeight())));
        sent = used;
        shapes = 0;
        restate();
    }

    /** Runs drawing code that knows nothing of the batch. */
    static void outside(GuiGraphicsExtractor c, Runnable draw) {
        boolean on = on(c);
        flush(c);
        target = null;
        draw.run();
        if (on) target = c;
    }

    static void clip(GuiGraphicsExtractor c, int x1, int y1, int x2, int y2) {
        c.enableScissor(x1, y1, x2, y2);
        if (!on(c)) return;
        var m = c.pose();
        float left = (float) Math.floor(m.m00() * x1 + m.m20()), top = (float) Math.floor(m.m11() * y1 + m.m21());
        float right = (float) Math.ceil(m.m00() * x2 + m.m20()), bottom = (float) Math.ceil(m.m11() * y2 + m.m21());
        int at = clip * 4;
        if (clip > 0) {
            left = Math.max(left, clips[at - 4]);
            top = Math.max(top, clips[at - 3]);
            right = Math.min(right, clips[at - 2]);
            bottom = Math.min(bottom, clips[at - 1]);
        }
        clips[at] = left;
        clips[at + 1] = top;
        clips[at + 2] = right;
        clips[at + 3] = bottom;
        clip++;
        clipChanged = true;
    }

    static void unclip(GuiGraphicsExtractor c) {
        c.disableScissor();
        if (!on(c)) return;
        clip--;
        clipChanged = true;
    }

    private static long command(int kind) {
        if (used == capacity) {
            capacity = Math.max(1024, capacity * 2);
            commands = MemoryUtil.nmemReallocChecked(commands, (long) capacity * COMMAND);
        }
        long at = commands + (long) used++ * COMMAND;
        MemoryUtil.memPutInt(at, kind);
        return at;
    }

    private static long state(int kind, float a, float b, float c, float d) {
        long at = command(kind);
        MemoryUtil.memPutFloat(at + 4, a);
        MemoryUtil.memPutFloat(at + 8, b);
        MemoryUtil.memPutFloat(at + 12, c);
        MemoryUtil.memPutFloat(at + 16, d);
        return at;
    }

    private static void draw(int kind, float x1, float y1, float x2, float y2, float u1, float v1, float u2, float v2, int top, int bottom, float extra) {
        var m = target.pose();
        if (m.m00() != pose[0] || m.m01() != pose[1] || m.m10() != pose[2] || m.m11() != pose[3] || m.m20() != pose[4] || m.m21() != pose[5]) {
            long at = state(POSE, pose[0] = m.m00(), pose[1] = m.m01(), pose[2] = m.m10(), pose[3] = m.m11());
            MemoryUtil.memPutFloat(at + 20, pose[4] = m.m20());
            MemoryUtil.memPutFloat(at + 24, pose[5] = m.m21());
        }
        if (clipChanged) {
            clipChanged = false;
            int at = clip * 4 - 4;
            long state = clip == 0 ? state(CLIP, -1e9f, -1e9f, 1e9f, 1e9f) : state(CLIP, clips[at], clips[at + 1], clips[at + 2], clips[at + 3]);
            MemoryUtil.memPutFloat(state + 20, WHITE_U);
            MemoryUtil.memPutFloat(state + 24, WHITE_V);
        }
        if (alpha < 1) {
            top = Colors.mulAlpha(top, alpha);
            bottom = Colors.mulAlpha(bottom, alpha);
        }
        long at = state(kind, x1, y1, x2, y2);
        MemoryUtil.memPutFloat(at + 20, u1);
        MemoryUtil.memPutFloat(at + 24, v1);
        MemoryUtil.memPutFloat(at + 28, u2);
        MemoryUtil.memPutFloat(at + 32, v2);
        MemoryUtil.memPutInt(at + 36, top);
        MemoryUtil.memPutInt(at + 40, bottom);
        MemoryUtil.memPutFloat(at + 44, extra);
    }

    /** A rectangle of the atlas; u and v in pixels. */
    static void sprite(float x, float y, float w, float h, float u, float v, float size, int color) {
        draw(QUAD, x, y, x + w, y + h, u / UiAtlas.SIZE, v / UiAtlas.HEIGHT, (u + size) / UiAtlas.SIZE, (v + size) / UiAtlas.HEIGHT, color, color, 0);
    }

    // the middle of the disc is solid white
    private static final float DISC_U = Icons.DISC.ordinal() * UiAtlas.CELL, WHITE_U = (DISC_U + UiAtlas.CELL / 2f) / UiAtlas.SIZE,
        WHITE_V = UiAtlas.CELL / 2f / UiAtlas.HEIGHT;

    static void fill(float x1, float y1, float x2, float y2, int top, int bottom) {
        draw(QUAD, x1, y1, x2, y2, WHITE_U, WHITE_V, WHITE_U, WHITE_V, top, bottom, 0);
    }

    static void round(int x, int y, int w, int h, int r, int top, int bottom) {
        draw(ROUND, x, y, x + w, y + h, DISC_U / UiAtlas.SIZE, 0, (DISC_U + UiAtlas.CELL) / UiAtlas.SIZE, (float) UiAtlas.CELL / UiAtlas.HEIGHT, top, bottom, r);
    }

    /** An icon turned around its middle, clockwise. */
    static void turned(Icons icon, float x, float y, float halfW, float halfH, float angle, int color) {
        float u = (float) (icon.ordinal() % 16 * UiAtlas.CELL) / UiAtlas.SIZE, v = (float) (icon.ordinal() / 16 * UiAtlas.CELL) / UiAtlas.HEIGHT;
        draw(TURN, x, y, halfW, halfH, u, v, u + (float) UiAtlas.CELL / UiAtlas.SIZE, v + (float) UiAtlas.CELL / UiAtlas.HEIGHT, color, color, angle);
    }

    /** A shape with a glowing edge, see native/src/lib.rs. It ignores the clip. */
    static void shape(int kind, float x, float y, float halfW, float halfH, float angle, float edge, float glow, float radius, int fill, int line) {
        shapes++;
        draw(SHAPE, x, y, halfW, halfH, angle, edge, glow, radius, fill, line, kind);
    }

    /** One stretch of commands; its vertices are written when the game asks for them, later in the same frame. */
    private record Element(int from, int count, int most, TextureSetup textureSetup, ScreenRectangle bounds) implements GuiElementRenderState {
        @Override public RenderPipeline pipeline() { return RenderPipelines.GUI_TEXTURED; }
        @Override public ScreenRectangle scissorArea() { return null; }

        @Override public void buildVertices(VertexConsumer to) {
            if (commands == 0 || from + count > used) return;
            if (verticesCapacity < most) {
                verticesCapacity = most;
                vertices = MemoryUtil.nmemReallocChecked(vertices, (long) verticesCapacity * VERTEX);
            }
            long at = commands + (long) from * COMMAND;
            int n = Native.available() ? Native.buildMenu(at, count, vertices) : new JavaMenu(vertices).build(at, count);
            if (to instanceof RawVertices raw && raw.pitufos$append(DefaultVertexFormat.POSITION_TEX_COLOR, vertices, n)) return;
            for (long v = vertices, stop = v + (long) n * VERTEX; v < stop; v += VERTEX) {
                int abgr = MemoryUtil.memGetInt(v + 20);
                to.addVertex(MemoryUtil.memGetFloat(v), MemoryUtil.memGetFloat(v + 4), 0)
                    .setUv(MemoryUtil.memGetFloat(v + 12), MemoryUtil.memGetFloat(v + 16)).setColor(JavaMenu.swap(abgr));
            }
        }
    }

    private MenuBatch() {}
}
