package dev.pitufos.client.gui;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import dev.pitufos.client.PitufosClient;
import dev.pitufos.client.memory.Layers;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/** Rasterize the small sans-serif labels and icons once, without changing the game's font. */
final class UiAtlas {
    private static final Identifier ID = Identifier.fromNamespaceAndPath(PitufosClient.MOD_ID, "dynamic/menu");
    private static final int CELL = 24, SIZE = CELL * 16, HEIGHT = SIZE + SIZE / 2;
    private static final float[] advances = new float[256];
    private static boolean ready;

    // GUI layer: the sheet is rebuilt the next time the menu opens.
    static {
        Layers.onRelease(Layers.Layer.GUI, () -> {
            if (!ready) return;
            Minecraft.getInstance().getTextureManager().release(ID);
            ready = false;
        });
    }

    static void prepare() {
        if (ready) return;
        BufferedImage sheet = new BufferedImage(SIZE, HEIGHT, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = sheet.createGraphics();
        g.setColor(Color.WHITE);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        Font font = new Font(Font.SANS_SERIF, Font.PLAIN, 17);
        g.setFont(font);
        for (Icons icon : Icons.values()) {
            Graphics2D tile = (Graphics2D) g.create(icon.ordinal() * CELL, 0, CELL, CELL);
            icon.paint(tile);
            tile.dispose();
        }
        for (int i = 32; i < advances.length; i++) {
            String s = Character.toString(i);
            advances[i] = (float) font.getStringBounds(s, g.getFontRenderContext()).getWidth() + 0.25f;
            g.drawString(s, i % 16 * CELL + 3, i / 16 * CELL + 17);
        }
        // Prefilter a half-size copy. Sampling the full sheet directly loses thin strokes at 1x.
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(sheet, 0, SIZE, SIZE / 2, HEIGHT, 0, 0, SIZE, SIZE, null);
        g.dispose();
        NativeImage pixels = new NativeImage(SIZE, HEIGHT, false);
        for (int y = 0; y < HEIGHT; y++) {
            for (int x = 0; x < SIZE; x++) {
                pixels.setPixel(x, y, sheet.getRGB(x, y) | 0xFFFFFF);
            }
        }
        Minecraft.getInstance().getTextureManager().register(ID, new MenuTexture(pixels));
        ready = true;
    }

    private static final class MenuTexture extends DynamicTexture {
        MenuTexture(NativeImage pixels) {
            super(() -> "menu", pixels);
            sampler = RenderSystem.getSamplerCache().getRepeat(FilterMode.LINEAR);
        }
    }

    static boolean supports(String s) {
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch < 32 || ch >= advances.length) return false;
        }
        return true;
    }

    static int width(String s, float scale) {
        float width = 0;
        for (int i = 0; i < s.length(); i++) width += advances[s.charAt(i)];
        return Math.round(width * scale / 2);
    }

    static void text(GuiGraphicsExtractor c, String s, int x, int y, int color, float scale) {
        var matrix = c.pose();
        matrix.pushMatrix();
        matrix.translate(x, y);
        matrix.scale(scale / 2, scale / 2);
        float pen = 0;
        for (int i = 0; i < s.length(); i++) {
            int ch = s.charAt(i);
            if (ch != ' ') sprite(c, ch, Math.round(pen) - 3, -4, CELL, color);
            pen += advances[ch];
        }
        matrix.popMatrix();
    }

    static void sprite(GuiGraphicsExtractor c, int index, int x, int y, int size, int color) {
        float pixels = size * c.pose().m00() * Minecraft.getInstance().getWindow().getGuiScale();
        int cell = pixels < 16 ? CELL / 2 : CELL;
        int v = index / 16 * cell + (cell == CELL ? 0 : SIZE);
        c.blit(RenderPipelines.GUI_TEXTURED, ID, x, y, index % 16 * cell, v,
            size, size, cell, cell, SIZE, HEIGHT, color);
    }

    static void corner(GuiGraphicsExtractor c, int x, int y, int r, boolean right, boolean bottom, int color) {
        int half = CELL / 2;
        c.blit(RenderPipelines.GUI_TEXTURED, ID, x, y,
            Icons.DISC.ordinal() * CELL + (right ? half : 0), bottom ? half : 0,
            r, r, half, half, SIZE, HEIGHT, color);
    }

    private UiAtlas() {}
}
