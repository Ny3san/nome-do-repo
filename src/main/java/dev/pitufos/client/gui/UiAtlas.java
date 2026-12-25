package dev.pitufos.client.gui;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import dev.pitufos.client.PitufosClient;
import dev.pitufos.client.memory.Layers;
import dev.pitufos.client.module.Module;
import java.util.HashSet;
import java.util.Set;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;

/** Rasterize the small sans-serif labels and icons once, without changing the game's font. */
public final class UiAtlas {
    static final Identifier ID = Identifier.fromNamespaceAndPath(PitufosClient.MOD_ID, "dynamic/menu");
    static final int CELL = 24, SIZE = CELL * 16, LARGE = 64, HEIGHT = SIZE + SIZE / 2 + LARGE;
    /** Drawn a second time at {@link #LARGE} pixels, for the petals of the second menu. */
    static final Icons[] LARGE_ICONS = {Icons.MOVEMENT, Icons.WIDGETS, Icons.SWORDS, Icons.DRDONUT, Icons.BLOSSOM};
    static final float[] advances = new float[256];
    private static boolean ready, menu;
    private static final Set<Module> world = new HashSet<>();

    // One sheet shared by the drawer, picker, player billboards and inspection panels.
    static {
        Layers.onRelease(Layers.Layer.GUI, () -> {
            menu = false;
            releaseUnused();
        });
        Layers.onRelease(Layers.Layer.WORLD, () -> {
            world.clear();
            releaseUnused();
        });
    }

    public static void releaseWorld(Module owner) {
        world.remove(owner);
        releaseUnused();
    }

    private static void releaseUnused() {
        if (ready && !menu && world.isEmpty()) {
            Minecraft.getInstance().getTextureManager().release(ID);
            ready = false;
        }
    }

    static void prepare() {
        menu = true;
        upload();
    }

    public static void prepareWorld(Module owner) {
        world.add(owner);
        upload();
    }

    private static void upload() {
        if (ready) return;
        BufferedImage sheet = new BufferedImage(SIZE, HEIGHT, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = sheet.createGraphics();
        g.setColor(Color.WHITE);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        Font font = new Font(Font.SANS_SERIF, Font.PLAIN, 17);
        g.setFont(font);
        for (int i = 0; i < Icons.values().length + LARGE_ICONS.length; i++) {
            int large = i - Icons.values().length;
            Icons icon = large < 0 ? Icons.values()[i] : LARGE_ICONS[large];
            Graphics2D tile = (Graphics2D) (large < 0 ? g.create(i % 16 * CELL, i / 16 * CELL, CELL, CELL) : g.create(large * LARGE, HEIGHT - LARGE, LARGE, LARGE));
            if (large >= 0) {
                tile.scale((double) LARGE / CELL, (double) LARGE / CELL);
                tile.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            }
            if (icon == Icons.DRDONUT) {
                try (var input = UiAtlas.class.getResourceAsStream("/assets/pitufosclient/textures/gui/drdonut.png")) {
                    if (input == null) throw new IllegalStateException("Missing DrDonut icon");
                    tile.drawImage(ImageIO.read(input), 0, 0, CELL, CELL, null);
                } catch (java.io.IOException e) {
                    throw new IllegalStateException("Could not load DrDonut icon", e);
                }
            } else {
                icon.paint(tile);
            }
            tile.dispose();
        }
        for (int i = 32; i < advances.length; i++) {
            String s = Character.toString(i);
            advances[i] = (float) font.getStringBounds(s, g.getFontRenderContext()).getWidth() + 0.25f;
            g.drawString(s, i % 16 * CELL + 3, i / 16 * CELL + 17);
        }
        // Prefilter a half-size copy. Sampling the full sheet directly loses thin strokes at 1x.
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(sheet, 0, SIZE, SIZE / 2, SIZE + SIZE / 2, 0, 0, SIZE, SIZE, null);
        g.dispose();
        NativeImage pixels = new NativeImage(SIZE, HEIGHT, false);
        for (int y = 0; y < HEIGHT; y++) {
            for (int x = 0; x < SIZE; x++) {
                pixels.setPixel(x, y, sheet.getRGB(x, y));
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

    public static boolean supports(String s) {
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch < 32 || ch >= advances.length) return false;
        }
        return true;
    }

    private static int glyph(char ch) {
        return ch >= 32 && ch < advances.length ? ch : '?';
    }

    public static String fit(String text, int maxWidth, float scale) {
        if (width(text, scale) <= maxWidth) return text;
        float pen = advances['.'] * 3;
        if (Math.round(pen * scale / 2) > maxWidth) return "";
        int end = 0;
        while (end < text.length()) {
            pen += advances[glyph(text.charAt(end))];
            if (Math.round(pen * scale / 2) > maxWidth) break;
            end++;
        }
        return text.substring(0, end) + "...";
    }

    public static int width(String s, float scale) {
        float width = 0;
        for (int i = 0; i < s.length(); i++) width += advances[glyph(s.charAt(i))];
        return Math.round(width * scale / 2);
    }

    public static void text(GuiGraphicsExtractor c, String s, int x, int y, int color, float scale) {
        if (MenuBatch.on(c)) {
            float half = scale / 2, size = CELL * half, pen = 0;
            int cell = cell(c, size);
            for (int i = 0; i < s.length(); i++) {
                int ch = glyph(s.charAt(i));
                if (ch != ' ') MenuBatch.sprite(x + (Math.round(pen) - 3) * half, y - 4 * half, size, size, ch % 16 * cell, row(ch, cell), cell, color);
                pen += advances[ch];
            }
            return;
        }
        var matrix = c.pose();
        matrix.pushMatrix();
        matrix.translate(x, y);
        matrix.scale(scale / 2, scale / 2);
        float pen = 0;
        for (int i = 0; i < s.length(); i++) {
            int ch = glyph(s.charAt(i));
            if (ch != ' ') sprite(c, ch, Math.round(pen) - 3, -4, CELL, color);
            pen += advances[ch];
        }
        matrix.popMatrix();
    }

    public static void sprite(GuiGraphicsExtractor c, int index, int x, int y, int size, int color) {
        int cell = cell(c, size), u = index % 16 * cell, v = row(index, cell);
        if (MenuBatch.on(c)) MenuBatch.sprite(x, y, size, size, u, v, cell, color);
        else c.blit(RenderPipelines.GUI_TEXTURED, ID, x, y, u, v, size, size, cell, cell, SIZE, HEIGHT, color);
    }

    /** Which of the two sizes of the sheet suits this many gui pixels. */
    private static int cell(GuiGraphicsExtractor c, float size) {
        return size * c.pose().m00() * Minecraft.getInstance().getWindow().getGuiScale() < 16 ? CELL / 2 : CELL;
    }

    private static int row(int index, int cell) { return index / 16 * cell + (cell == CELL ? 0 : SIZE); }

    static void fill(GuiGraphicsExtractor c, int x1, int y1, int x2, int y2, int color) { gradient(c, x1, y1, x2, y2, color, color); }

    static void gradient(GuiGraphicsExtractor c, int x1, int y1, int x2, int y2, int top, int bottom) {
        if (MenuBatch.on(c)) MenuBatch.fill(x1, y1, x2, y2, top, bottom);
        else if (top == bottom) c.fill(x1, y1, x2, y2, top);
        else c.fillGradient(x1, y1, x2, y2, top, bottom);
    }

    static void corner(GuiGraphicsExtractor c, int x, int y, int r, boolean right, boolean bottom, int color) {
        int half = CELL / 2;
        c.blit(RenderPipelines.GUI_TEXTURED, ID, x, y,
            Icons.DISC.ordinal() * CELL + (right ? half : 0), bottom ? half : 0,
            r, r, half, half, SIZE, HEIGHT, color);
    }

    private UiAtlas() {}
}
