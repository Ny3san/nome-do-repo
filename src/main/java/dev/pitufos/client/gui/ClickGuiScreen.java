package dev.pitufos.client.gui;

import dev.pitufos.client.PitufosClient;
import dev.pitufos.client.config.ConfigManager;
import dev.pitufos.client.config.Friends;
import dev.pitufos.client.memory.Layers;
import dev.pitufos.client.config.GuiSettings;
import dev.pitufos.client.module.Category;
import dev.pitufos.client.module.Module;
import dev.pitufos.client.render.Colors;
import dev.pitufos.client.setting.*;
import java.util.*;
import java.util.function.DoubleConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;

/** In-game module browser and settings drawers. */
public class ClickGuiScreen extends Screen {
    private enum Drawer { NONE, MODULE, CONFIGS, FRIENDS, SETTINGS }

    private static final int TEXT = 0xFFF0F1F2;
    private static final int TEXT_SOFT = 0xFFDADCDD;
    private static final int TEXT_DIM = 0xFFABB1C2;
    private static final int TEXT_FAINT = 0xFF74777A;
    // The inset fill sits over the rim. Let both layers follow the panel's shade.
    private static final int CARD = 0x76141822;
    private static final int CARD_HOVER = 0xA1272C3A;
    private static final int CARD_SELECTED = 0xEB232C40;
    private static final int BORDER = 0x15FFFFFF;
    private static final int BORDER_SELECTED = 0x508FAFFF;
    private static final int PANEL_RADIUS = 11, ROW_RADIUS = 9;
    private static final int WINDOW_W = 662, WINDOW_H = 371;
    private static final int SWITCH_W = 16, SWITCH_H = 8;
    private static final Identifier AVATAR = Identifier.fromNamespaceAndPath(PitufosClient.MOD_ID, "textures/gui/avatar.png");

    private static Category category = Category.COMBAT;
    private static Drawer drawer = Drawer.NONE;
    private static Module selected;

    private final Backdrop backdrop = new Backdrop();
    private float openAnim;
    private String search = "";
    private boolean searchFocus;
    private String friendInput = "";
    private boolean friendFocus;
    private ColorSetting hexTarget; // colour whose hex field has keyboard focus
    private String hexInput = "";
    private Module bindingModule;
    private double listScroll, drawerScroll;
    private double listMax, drawerMax; // scroll limits measured while drawing the last frame
    private String status = "";

    private record Hit(int x1, int y1, int x2, int y2, Runnable click, Runnable rightClick, DoubleConsumer drag) {
        boolean contains(double x, double y) { return x >= x1 && x < x2 && y >= y1 && y < y2; }
    }
    private final List<Hit> hits = new ArrayList<>();
    private Hit activeDrag;
    private int clipY1, clipY2;
    private final Map<Object, Float> anims = new HashMap<>();
    private long lastNanos = System.nanoTime();
    private float dt;
    private int mouseX, mouseY;
    private int dX1, dX2, dY1, dY2; // drawer scroll region
    private float uiScale = 1f;
    private int vw, vh; // virtual (pre-scale) screen size

    public ClickGuiScreen() {
        super(Component.literal(PitufosClient.NAME));
        HeadCache.prefetch(Friends.NAMES); // heads load while the menu animates in, not when Friends opens
    }

    @Override public boolean isPauseScreen() { return false; }
    // Closing the menu leaves the GUI and HEADS layers: free their textures and buffers.
    @Override public void removed() {
        ConfigManager.save();
        backdrop.close();
        Layers.release(Layers.Layer.HEADS);
        Layers.release(Layers.Layer.GUI);
    }

    // Changing the open panel leaves the Friends layer when it was showing.
    private void setDrawer(Drawer d) {
        if (drawer == Drawer.FRIENDS && d != Drawer.FRIENDS) Layers.release(Layers.Layer.HEADS);
        drawer = d;
        drawerMax = 0; // the new drawer measures its own limit on its first frame
    }

    // ------------------------------------------------------------------ helpers

    private int panelAlpha() { return Math.round(GuiSettings.TRANSLUCENCY.flt() / 100f * 255); }

    /** Charcoal surface colour whose opacity follows the Translucency setting. */
    private int surface(int rgb, float mul) { return Colors.alpha(rgb, Math.round(panelAlpha() * mul)); }

    private void rr(GuiGraphicsExtractor c, int x, int y, int w, int h, int r, int color) {
        roundedSurface(c, x, y, w, h, r, color, color, 0);
    }

    public static void roundedSurface(GuiGraphicsExtractor c, int x, int y, int w, int h, int r, int top, int bottom, int shadeStart) {
        if (w <= 0 || h <= 0) return;
        r = Math.min(r, Math.min(w, h) / 2);
        if (r <= 0) { c.fill(x, y, x + w, y + h, top); return; }
        if (w == h && w == r * 2) {
            UiAtlas.sprite(c, Icons.DISC.ordinal(), x, y, w, top);
            return;
        }
        if (h > r * 2) {
            int start = y + Math.max(r, shadeStart);
            if (start > y + r) c.fill(x, y + r, x + w, start, top);
            c.fillGradient(x, start, x + w, y + h - r, top, bottom);
        }
        if (w > r * 2) {
            c.fill(x + r, y, x + w - r, y + r, top);
            c.fill(x + r, y + h - r, x + w - r, y + h, bottom);
        }
        UiAtlas.corner(c, x, y, r, false, false, top);
        UiAtlas.corner(c, x + w - r, y, r, true, false, top);
        UiAtlas.corner(c, x, y + h - r, r, false, true, bottom);
        UiAtlas.corner(c, x + w - r, y + h - r, r, true, true, bottom);
    }

    private void panel(GuiGraphicsExtractor c, int x, int y, int w, int h, int rgb) {
        roundedSurface(c, x, y, w, h, PANEL_RADIUS, 0x12FFFFFF, 0x04FFFFFF, h / 4);
        roundedSurface(c, x + 1, y + 1, w - 2, h - 2, PANEL_RADIUS - 1,
            surface(rgb, 0.45f), surface(0x0A0B12, 0.62f), h / 4);
    }

    private void card(GuiGraphicsExtractor c, int x, int y, int w, int h, int r, int fill, int border) {
        rr(c, x, y, w, h, r, border);
        rr(c, x + 1, y + 1, w - 2, h - 2, Math.max(0, r - 1), fill);
    }

    private void text(GuiGraphicsExtractor c, String s, int x, int y, int color) {
        textScaled(c, s, x, y, color, 1f);
    }

    private void textScaled(GuiGraphicsExtractor c, String s, int x, int y, int color, float scale) {
        if (UiAtlas.supports(s)) {
            UiAtlas.text(c, s, x, y, color, scale);
            return;
        }
        // Keep the game's Unicode fonts for input outside the menu atlas.
        var m = c.pose();
        m.pushMatrix();
        m.translate(x, y);
        m.scale(scale, scale);
        c.text(font, s, 0, 0, color, false);
        m.popMatrix();
    }

    private int tw(String s) { return tws(s, 1f); }
    private int tws(String s, float scale) {
        return UiAtlas.supports(s) ? UiAtlas.width(s, scale) : Math.round(font.width(s) * scale);
    }

    private String trim(String s, int maxW) {
        if (tw(s) <= maxW) return s;
        int end = s.length();
        while (end > 0 && tw(s.substring(0, end) + "...") > maxW) end = s.offsetByCodePoints(end, -1);
        return s.substring(0, end) + "...";
    }

    private float anim(Object key, boolean on) {
        float v = anims.getOrDefault(key, on ? 1f : 0f);
        float target = on ? 1f : 0f;
        v += (target - v) * Math.min(1f, dt * 16f);
        if (Math.abs(target - v) < 0.002f) v = target;
        anims.put(key, v);
        return v;
    }

    private void hit(int x, int y, int w, int h, Runnable click) { hit(x, y, w, h, click, null, null); }

    private void hit(int x, int y, int w, int h, Runnable click, Runnable right, DoubleConsumer drag) {
        if (y + h <= clipY1 || y >= clipY2) return;
        hits.add(new Hit(x, Math.max(y, clipY1), x + w, Math.min(y + h, clipY2), click, right, drag));
    }

    private boolean hover(int x, int y, int w, int h) {
        return mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h && mouseY >= clipY1 && mouseY < clipY2;
    }

    private int accent() { return GuiSettings.ACCENT.argb() | 0xFF000000; }

    private void toggleSwitch(GuiGraphicsExtractor c, int x, int y, Object key, boolean on) {
        float t = anim(key, on);
        rr(c, x, y, SWITCH_W, SWITCH_H, 4, Colors.lerp(0xFF4A4D4F, accent(), t));
        int kx = x + 1 + Math.round(t * (SWITCH_W - SWITCH_H));
        rr(c, kx, y + 1, 6, 6, 3, Colors.lerp(0xFFB4B6B7, 0xFF090B0C, t));
    }

    // ------------------------------------------------------------------ render

    @Override
    public void extractRenderState(GuiGraphicsExtractor c, int mx, int my, float delta) {
        long now = System.nanoTime();
        dt = Math.min(0.1f, (now - lastNanos) / 1_000_000_000f);
        lastNanos = now;
        openAnim = Math.min(1f, openAnim + dt / 0.28f);
        float ease = 1f - (float) Math.pow(1f - openAnim, 3);
        UiAtlas.prepare();
        uiScale = Math.min(1.45f, Math.min((float) width / (WINDOW_W + 24), (float) height / (WINDOW_H + 24)));
        vw = Math.round(width / uiScale); vh = Math.round(height / uiScale);
        mouseX = Math.round(mx / uiScale); mouseY = Math.round(my / uiScale);
        hits.clear();
        clipY1 = 0; clipY2 = vh;

        backdrop.render(c, width, height, dt, ease);

        int ww = WINDOW_W, wh = WINDOW_H;
        int wx = (vw - ww) / 2, wy = (vh - wh) / 2;

        var m = c.pose();
        m.pushMatrix();
        m.scale(uiScale, uiScale);
        float sc = 0.93f + 0.07f * ease;
        m.translate(vw / 2f, vh / 2f);
        m.scale(sc, sc);
        m.translate(-vw / 2f, -vh / 2f);

        roundedSurface(c, wx, wy, ww, wh, 14, 0x13FFFFFF, 0x05000000, wh / 3);
        roundedSurface(c, wx + 1, wy + 1, ww - 2, wh - 2, 13,
            surface(0x23263A, 0.68f), surface(0x07080E, 0.82f), wh / 3);

        int pad = 7;
        int ix = wx + pad, iy = wy + pad, iw = ww - pad * 2;
        int hh = 28;
        drawHeader(c, ix, iy, iw, hh);

        int bodyY = iy + hh + 6;
        int bodyH = wy + wh - pad - bodyY;
        int sw = 136;
        drawSidebar(c, ix, bodyY, sw, bodyH);

        int cx = ix + sw + pad;
        int cw = iw - sw - pad;
        int drawerW = drawer == Drawer.NONE ? 0 : 220;
        int mainW = cw - (drawerW > 0 ? drawerW + pad : 0);
        drawModules(c, cx, bodyY, mainW, bodyH);
        if (drawerW > 0) {
            int dx = cx + mainW + pad;
            switch (drawer) {
                case MODULE -> { if (selected != null) drawModuleDrawer(c, dx, bodyY, drawerW, bodyH, selected); }
                case CONFIGS -> drawConfigs(c, dx, bodyY, drawerW, bodyH);
                case FRIENDS -> drawFriends(c, dx, bodyY, drawerW, bodyH);
                case SETTINGS -> drawClientSettings(c, dx, bodyY, drawerW, bodyH);
                default -> {}
            }
        }
        m.popMatrix();
        clipY1 = 0; clipY2 = vh;
        if (openAnim < 1f) hits.clear(); // ignore clicks while the open animation plays
    }

    private void drawHeader(GuiGraphicsExtractor c, int x, int y, int w, int h) {
        int center = y + h / 2;
        UiAtlas.sprite(c, Icons.LOGO.ordinal(), x + 8, center - 8, 16, TEXT);
        textScaled(c, PitufosClient.NAME, x + 29, center - 4, TEXT, 1.05f);

        int active = PitufosClient.modules().activeCount();
        String mid = active + " active";
        int badgeW = tws(mid, 0.85f) + 24;
        int left = x + (w - badgeW) / 2;
        rr(c, left, center - 8, badgeW, 16, 8, 0x16FFFFFF);
        UiAtlas.sprite(c, Icons.DISC.ordinal(), left + 7, center - 2, 4, active > 0 ? accent() : TEXT_DIM);
        textScaled(c, mid, left + 16, center - 3, TEXT, 0.85f);

        if (GuiSettings.SHOW_PERF.on()) {
            Minecraft mc = Minecraft.getInstance();
            String perf = "FPS: " + mc.getFps() + "   \u00B7   VSync: " + (mc.options.enableVsync().get() ? "On" : "Off");
            textScaled(c, perf, x + w - tws(perf, 0.85f) - 9, center - 3, TEXT_SOFT, 0.85f);
        }
    }

    private void drawSidebar(GuiGraphicsExtractor c, int x, int y, int w, int h) {
        panel(c, x, y, w, h, 0x2A2D42);
        int px = x + 4, pw = w - 8;
        textScaled(c, "Client categories", px + 4, y + 6, TEXT_FAINT, 0.76f);
        int cy = y + 20;
        for (Category cat : Category.values()) {
            sideButton(c, px, cy, pw, 22, cat.label, Icons.valueOf(cat.name()), cat == category,
                PitufosClient.modules().inCategory(cat).size(), cat, () -> {
                    category = cat; listScroll = 0; search = ""; searchFocus = false;
                    if (drawer == Drawer.MODULE && selected != null && selected.category != cat) setDrawer(Drawer.NONE);
                });
            cy += 25;
        }
        String user = Minecraft.getInstance().getUser().getName();
        int uy = y + h - 42;

        // Settings block sits at the bottom, just above the user card.
        int sy = uy - 96;
        c.fill(px, sy, px + pw, sy + 1, 0x0CFFFFFF);
        textScaled(c, "Settings", px + 4, sy + 6, TEXT_FAINT, 0.76f);
        sideButton(c, px, sy + 18, pw, 20, "Configs", Icons.CONFIGS, drawer == Drawer.CONFIGS, -1, "configs", () -> openDrawer(Drawer.CONFIGS));
        sideButton(c, px, sy + 41, pw, 20, "Friends", Icons.FRIENDS, drawer == Drawer.FRIENDS, -1, "friends", () -> openDrawer(Drawer.FRIENDS));
        sideButton(c, px, sy + 64, pw, 20, "Settings", Icons.SETTINGS, drawer == Drawer.SETTINGS, -1, "settings", () -> openDrawer(Drawer.SETTINGS));

        card(c, x + 7, uy, w - 14, 36, 10, 0x52000000, 0x14FFFFFF);
        if (!DiscordAvatar.draw(c, x + 14, uy + 7, 22))
            c.blit(RenderPipelines.GUI_TEXTURED, AVATAR, x + 14, uy + 7, 0, 0, 22, 22, 34, 34, 34, 34);
        textScaled(c, trim(user, w - 67), x + 42, uy + 10, 0xFFBBBDC0, 0.95f);
        textScaled(c, PitufosClient.NAME + " user", x + 42, uy + 20, TEXT_FAINT, 0.76f);
        UiAtlas.sprite(c, Icons.DISC.ordinal(), x + w - 17, uy + 9, 3, 0xFFAAADAF);
    }

    private void openDrawer(Drawer d) {
        setDrawer(drawer == d ? Drawer.NONE : d);
        drawerScroll = 0; friendFocus = false; status = "";
    }

    private void sideButton(GuiGraphicsExtractor c, int x, int y, int w, int h, String label, Icons icon, boolean sel, int count, Object key, Runnable click) {
        boolean hov = hover(x, y, w, h);
        float t = anim("side:" + key, sel);
        if (t > 0.01f) {
            if (count >= 0) {
                // Turn the surface so the highlight fades from the icon towards the count.
                var matrix = c.pose();
                matrix.pushMatrix();
                matrix.translate(x, y + h);
                matrix.rotate(-(float) Math.PI / 2);
                roundedSurface(c, 0, 0, h, w, h / 2, Colors.mulAlpha(0x38FFFFFF, t), Colors.mulAlpha(0x14FFFFFF, t), 0);
                roundedSurface(c, 1, 1, h - 2, w - 2, h / 2 - 1, Colors.mulAlpha(0x24FFFFFF, t), Colors.mulAlpha(0x0CFFFFFF, t), 0);
                matrix.popMatrix();
            } else rr(c, x, y, w, h, h / 2, Colors.mulAlpha(0x10FFFFFF, t));
        } else if (hov) rr(c, x, y, w, h, h / 2, 0x0CFFFFFF);
        int color = sel || hov ? TEXT : 0xFF9C9FA2;
        UiAtlas.sprite(c, icon.ordinal(), x + 9, y + (h - 12) / 2, 12, sel || hov ? TEXT : 0xFFB9BBCB);
        textScaled(c, label, x + 27, y + (h - 8) / 2, color, 0.92f);
        if (count >= 0 && sel) {
            String n = Integer.toString(count);
            int bw = Math.max(12, tws(n, 0.76f) + 5);
            int bx = x + w - bw - 7;
            rr(c, bx, y + 5, bw, 12, 6, 0xFFF9FAFA);
            textScaled(c, n, bx + (bw - tws(n, 0.76f)) / 2, y + 8, 0xFF0A0B0B, 0.76f);
        }
        hit(x, y, w, h, click);
    }

    // ---- module list

    private List<Module> visibleModules() {
        List<Module> out = new ArrayList<>();
        String q = search.trim().toLowerCase(Locale.ROOT);
        if (q.isEmpty()) return PitufosClient.modules().inCategory(category);
        for (Module m : PitufosClient.modules().all()) {
            if ((m.name + " " + m.displayName + " " + m.description + " " + m.category.label + " " + m.group)
                    .toLowerCase(Locale.ROOT).contains(q)) out.add(m);
        }
        return out;
    }

    private void drawModules(GuiGraphicsExtractor c, int x, int y, int w, int h) {
        panel(c, x, y, w, h, 0x2A2D42);
        int px = x + 5, pw = w - 11;
        int sh = 22;
        List<Module> mods = visibleModules();
        card(c, px, y + 8, pw, sh, 8, 0x52000000, searchFocus ? BORDER_SELECTED : 0x14FFFFFF);
        Icons.draw(c, Icons.SEARCH, px + 8, y + 14, TEXT_DIM);
        String shown = search.isEmpty() ? "Search all modules..." : search;
        String cursor = searchFocus && (System.currentTimeMillis() / 500) % 2 == 0 ? "_" : "";
        textScaled(c, trim(shown, pw - 58) + (search.isEmpty() ? "" : cursor), px + 25, y + 15,
            search.isEmpty() ? 0xFFADB1C2 : TEXT, 0.96f);
        String cnt = Integer.toString(mods.size());
        int cw = Math.max(12, tws(cnt, 0.75f) + 4);
        rr(c, px + pw - cw - 7, y + 13, cw, 12, 6, 0x08FFFFFF);
        textScaled(c, cnt, px + pw - cw - 7 + (cw - tws(cnt, 0.75f)) / 2, y + 16, TEXT_DIM, 0.75f);
        hit(px, y + 8, pw, sh, () -> { searchFocus = true; friendFocus = false; });

        int ly1 = y + 8 + sh + 9, ly2 = y + h - 6;
        clipY1 = ly1; clipY2 = ly2;
        c.enableScissor(px - 2, ly1, px + pw + 2, ly2);

        int rowH = 36, gap = 5;
        int cy = ly1 - (int) listScroll;
        int contentStart = cy;
        String lastGroup = null;
        if (mods.isEmpty()) {
            String msg = search.isEmpty() ? "No modules in this category yet." : "No modules match your search.";
            text(c, msg, px + (pw - tw(msg)) / 2, ly1 + 30, TEXT_FAINT);
        }
        for (Module m : mods) {
            String group = search.isBlank() ? m.group : m.category.label + " / " + m.group;
            if (!Objects.equals(lastGroup, group)) {
                lastGroup = group;
                textScaled(c, group, px + 4, cy + 5, TEXT_SOFT, 0.88f);
                c.fill(px + tws(group, 0.88f) + 11, cy + 9, px + pw - 5, cy + 10, 0x1AFFFFFF);
                cy += 20;
            }
            drawModuleCard(c, m, px, cy, pw, rowH);
            cy += rowH + gap;
        }
        int contentH = cy - contentStart + 4;
        c.disableScissor();
        clipY1 = 0; clipY2 = vh;
        double max = Math.max(0, contentH - (ly2 - ly1));
        listMax = max;
        listScroll = Math.max(0, Math.min(max, listScroll));
        if (max > 0) scrollbar(c, px + pw + 3, ly1, ly2, listScroll, max, contentH);
    }

    private void drawModuleCard(GuiGraphicsExtractor c, Module m, int x, int y, int w, int h) {
        boolean sel = drawer == Drawer.MODULE && m == selected;
        boolean hov = hover(x, y, w, h);
        float st = anim("mc:" + m.name, sel);
        card(c, x, y, w, h, ROW_RADIUS, Colors.lerp(hov ? CARD_HOVER : CARD, CARD_SELECTED, st), Colors.lerp(BORDER, BORDER_SELECTED, st));
        boolean showDesc = GuiSettings.SHOW_DESC.on();
        int nameY = showDesc ? y + 8 : y + (h - 8) / 2;
        String bind = m.bind >= 0 ? "[" + keyName(m.bind) + "]" : "";
        int maxW = w - 46;
        if (m.isEnabled()) rr(c, x + 4, y + 9, 2, h - 18, 1, accent());
        String name = trim(m.displayName, maxW - tws(bind, 0.8f) - 3);
        text(c, name, x + 11, nameY, TEXT);
        if (!bind.isEmpty()) textScaled(c, bind, x + 13 + tw(name), nameY + 1, TEXT_DIM, 0.8f);
        if (showDesc) {
            float scale = 0.82f;
            textScaled(c, trim(m.description, (int) (maxW / scale)), x + 11, y + 20, TEXT_DIM, scale);
        }
        toggleSwitch(c, x + w - SWITCH_W - 8, y + (h - SWITCH_H) / 2, "tg:" + m.name, m.isEnabled());
        hit(x + w - 44, y, 44, h, () -> { m.toggle(); ConfigManager.save(); });
        hit(x, y, w - 44, h, () -> {
            if (drawer == Drawer.MODULE && selected == m) setDrawer(Drawer.NONE);
            else { selected = m; setDrawer(Drawer.MODULE); drawerScroll = 0; }
        }, () -> { m.toggle(); ConfigManager.save(); }, null);
    }

    private void scrollbar(GuiGraphicsExtractor c, int x, int y1, int y2, double scroll, double max, int content) {
        int trackH = y2 - y1;
        int thumbH = Math.max(14, (int) (trackH * (trackH / (double) content)));
        int ty = y1 + (int) ((trackH - thumbH) * (scroll / max));
        rr(c, x, ty, 3, thumbH, 1, 0x78FFFFFF);
    }

    // ---- drawers

    /** Draws drawer card + title block; returns the y where scrollable content starts. */
    private int drawerFrame(GuiGraphicsExtractor c, int x, int y, int w, int h, String title, String subtitle, Runnable gear) {
        panel(c, x, y, w, h, 0x2A2D42);
        int px = x + 12;
        text(c, trim(title, w - 54), px, y + 13, TEXT);
        textScaled(c, trim(subtitle, w - 54), px, y + 25, TEXT_DIM, 0.85f);
        if (gear != null) {
            int gx = x + w - 28, gy = y + 9;
            boolean hov = hover(gx, gy, 18, 18);
            card(c, gx, gy, 18, 18, 5, hov ? CARD_HOVER : CARD, BORDER);
            Icons.draw(c, Icons.GEAR, gx + 4, gy + 4, hov ? 0xFFFFFFFF : TEXT_DIM);
            hit(gx, gy, 18, 18, gear);
        }
        c.fill(x + 8, y + 36, x + w - 8, y + 37, 0x0EFFFFFF);
        return y + 44;
    }

    private void beginScroll(GuiGraphicsExtractor c, int x, int y1, int w, int y2) {
        dX1 = x; dX2 = x + w; dY1 = y1; dY2 = y2;
        clipY1 = y1; clipY2 = y2;
        c.enableScissor(x + 2, y1, x + w - 2, y2);
    }

    private void endScroll(GuiGraphicsExtractor c, int x, int w, int contentH) {
        c.disableScissor();
        clipY1 = 0; clipY2 = vh;
        double max = Math.max(0, contentH - (dY2 - dY1));
        drawerMax = max;
        drawerScroll = Math.max(0, Math.min(max, drawerScroll));
        if (max > 0) scrollbar(c, x + w - 5, dY1, dY2, drawerScroll, max, contentH);
    }

    private void drawModuleDrawer(GuiGraphicsExtractor c, int x, int y, int w, int h, Module m) {
        int top = drawerFrame(c, x, y, w, h, m.displayName, m.category.label + " / " + m.group, () -> { m.resetSettings(); ConfigManager.save(); });
        int px = x + 12, pw = w - 24;
        beginScroll(c, x, top, w, y + h - 6);
        int cy = top - (int) drawerScroll, start = cy;
        cy = rowToggle(c, px, cy, pw, "Enabled", "en:" + m.name, m.isEnabled(), () -> { m.toggle(); ConfigManager.save(); });
        cy = rowBind(c, px, cy, pw, m) + 5;
        if (m.previewHeight() > 0) {
            m.drawPreview(c, px, cy, pw);
            int previewY = cy;
            hit(px, cy, pw, m.previewHeight(), () -> { m.previewClick(mouseX - px, mouseY - previewY, pw); ConfigManager.save(); });
            cy += m.previewHeight();
        }
        cy = drawSettingRows(c, px, cy, pw, m.settings, m.name);
        endScroll(c, x, w, cy - start + 6);
    }

    private void drawClientSettings(GuiGraphicsExtractor c, int x, int y, int w, int h) {
        int top = drawerFrame(c, x, y, w, h, "Client settings", PitufosClient.NAME + " interface", () -> { for (Setting<?> s : GuiSettings.ALL) s.reset(); });
        int px = x + 12, pw = w - 24;
        beginScroll(c, x, top, w, y + h - 6);
        int cy = top - (int) drawerScroll, start = cy;
        cy = drawSettingRows(c, px, cy, pw, GuiSettings.ALL, "gui");
        actionButton(c, px, cy + 4, pw, 26, "Sync Discord", DiscordAvatar::sync);
        cy += 34;
        if (!DiscordAvatar.status().isEmpty()) {
            text(c, trim(DiscordAvatar.status(), pw), px, cy, TEXT_SOFT);
            cy += 12;
        }
        endScroll(c, x, w, cy - start + 6);
    }

    private void drawConfigs(GuiGraphicsExtractor c, int x, int y, int w, int h) {
        int top = drawerFrame(c, x, y, w, h, "Configs", ConfigManager.FILE.getFileName().toString(), null);
        int px = x + 12, pw = w - 24;
        int by = top;
        actionButton(c, px, by, pw, 26, "Save config", () -> status = ConfigManager.save() ? "Config saved." : "Saving failed, see log.");
        by += 32;
        actionButton(c, px, by, pw, 26, "Load config", () -> status = ConfigManager.load() ? "Config loaded." : "No config file found.");
        by += 32;
        actionButton(c, px, by, pw, 26, "Reset everything", () -> { ConfigManager.resetAll(); status = "Everything reset."; });
        if (!status.isEmpty()) text(c, trim(status, pw), px, by + 36, TEXT_SOFT);
    }

    private void actionButton(GuiGraphicsExtractor c, int x, int y, int w, int h, String label, Runnable click) {
        boolean hov = hover(x, y, w, h);
        card(c, x, y, w, h, ROW_RADIUS, hov ? CARD_HOVER : CARD, hov ? 0x10FFFFFF : BORDER);
        text(c, label, x + (w - tw(label)) / 2, y + (h - 8) / 2, TEXT);
        hit(x, y, w, h, click);
    }

    private void drawFriends(GuiGraphicsExtractor c, int x, int y, int w, int h) {
        int top = drawerFrame(c, x, y, w, h, "Friends", PitufosClient.NAME, null);
        int px = x + 10, pw = w - 20;
        int ch = 69;
        card(c, px, top, pw, ch, PANEL_RADIUS, CARD, BORDER);
        card(c, px + 8, top + 8, 24, 24, 6, CARD, BORDER);
        Icons.draw(c, Icons.USER_ADD, px + 8 + 7, top + 8 + 7, TEXT_SOFT);
        text(c, "Add new friend", px + 40, top + 10, TEXT);
        textScaled(c, "Click here to add new friend", px + 40, top + 22, TEXT_DIM, 0.8f);
        hit(px, top, pw, 36, () -> { friendFocus = true; searchFocus = false; });
        int fy = top + 41, fh = 21;
        card(c, px + 6, fy, pw - 12, fh, fh / 2, 0x52000000, friendFocus ? BORDER_SELECTED : 0x1CFFFFFF);
        Icons.draw(c, Icons.USER_ADD, px + 12, fy + 4, TEXT_FAINT);
        String cur = friendFocus && (System.currentTimeMillis() / 500) % 2 == 0 ? "_" : "";
        text(c, friendInput.isEmpty() ? "Paste name" : trim(friendInput, pw - 56) + cur, px + 26, fy + 5, friendInput.isEmpty() ? TEXT_FAINT : TEXT);
        Icons.draw(c, Icons.ENTER, px + pw - 24, fy + 4, TEXT_FAINT);
        hit(px + 6, fy, pw - 12, fh, () -> { friendFocus = true; searchFocus = false; });
        hit(px + pw - 28, fy, 22, fh, this::submitFriend);

        int ly = top + ch + 8;
        beginScroll(c, x, ly, w, y + h - 6);
        int cy = ly - (int) drawerScroll, start = cy;
        if (Friends.NAMES.isEmpty()) {
            textScaled(c, "No friends yet", px + 4, cy + 4, TEXT_FAINT, 0.9f);
            cy += 16;
        }
        for (String n : new ArrayList<>(Friends.NAMES)) {
            card(c, px, cy, pw, 30, ROW_RADIUS, CARD, BORDER);
            // Player head when downloaded; otherwise the initial on a coloured square.
            if (!HeadCache.draw(c, n, px + 6, cy + 5, 20)) {
                rr(c, px + 6, cy + 5, 20, 20, 5, 0xFFE0A0B0);
                String ini = n.substring(0, 1).toUpperCase(Locale.ROOT);
                text(c, ini, px + 6 + (20 - tw(ini)) / 2, cy + 11, 0xFF3A2026);
            }
            text(c, trim(n, pw - 70), px + 33, cy + 11, TEXT);
            int rx = px + pw - 24;
            boolean hov = hover(rx, cy + 6, 18, 18);
            card(c, rx, cy + 6, 18, 18, 5, hov ? CARD_HOVER : CARD, BORDER);
            text(c, "x", rx + 6, cy + 11, hov ? 0xFFFFFFFF : TEXT_DIM);
            hit(rx, cy + 6, 18, 18, () -> { Friends.remove(n); ConfigManager.save(); });
            cy += 34;
        }
        endScroll(c, x, w, cy - start + 6);
    }

    private void submitFriend() {
        if (Friends.add(friendInput)) { friendInput = ""; ConfigManager.save(); }
    }

    // ---- setting rows

    private int rowToggle(GuiGraphicsExtractor c, int x, int y, int w, String label, Object key, boolean on, Runnable click) {
        int h = 19;
        boolean hov = hover(x, y, w, h);
        text(c, trim(label, w - 32), x, y + 5, hov ? TEXT : TEXT_SOFT);
        toggleSwitch(c, x + w - SWITCH_W, y + (h - SWITCH_H) / 2, key, on);
        hit(x, y, w, h, click);
        return y + h;
    }

    private int rowBind(GuiGraphicsExtractor c, int x, int y, int w, Module m) {
        int h = 19;
        boolean binding = bindingModule == m;
        String v = binding ? "Press a key..." : (m.bind < 0 ? "None" : keyName(m.bind));
        text(c, "Toggle Bind", x, y + 5, TEXT_SOFT);
        text(c, v, x + w - tw(v), y + 5, binding ? 0xFFFFFFFF : TEXT_DIM);
        hit(x, y, w, h, () -> bindingModule = binding ? null : m, () -> { m.bind = -1; bindingModule = null; }, null);
        return y + h;
    }

    private int drawSettingRows(GuiGraphicsExtractor c, int x, int y, int w, List<Setting<?>> list, String owner) {
        for (Setting<?> s : list) {
            if (!s.isVisible()) continue;
            String key = owner + ":" + s.name;
            if (s instanceof HeaderSetting hs) {
                y += 6;
                textScaled(c, hs.name, x, y, TEXT_DIM, 0.85f);
                c.fill(x + tws(hs.name, 0.85f) + 6, y + 4, x + w, y + 5, 0x14FFFFFF);
                y += 13;
            } else if (s instanceof BoolSetting bs) {
                y = rowToggle(c, x, y, w, bs.name, key, bs.on(), bs::toggle);
            } else if (s instanceof NumberSetting ns) {
                y = rowSlider(c, x, y, w, ns.name, ns.display(), (float) ns.progress(), v -> ns.setProgress(v));
            } else if (s instanceof ModeSetting ms) {
                int h = 19;
                text(c, trim(ms.name, w - 60), x, y + 5, TEXT_SOFT);
                String v = ms.get();
                rr(c, x + w - tw(v) - 13, y + 2, tw(v) + 13, 15, 5, hover(x, y, w, h) ? 0x30FFFFFF : 0x14FFFFFF);
                text(c, v, x + w - tw(v) - 6, y + 5, TEXT);
                hit(x, y, w, h, () -> ms.cycle(1), () -> ms.cycle(-1), null);
                y += h;
            } else if (s instanceof ItemListSetting is) {
                actionButton(c, x, y + 2, w, 20, is.name + ": " + is.get().size() + " selected...",
                    () -> Minecraft.getInstance().gui.setScreen(new ItemPickerScreen(this, is)));
                y += 26;
            } else if (s instanceof ColorSetting cs) {
                y = rowColor(c, x, y, w, cs, key);
            }
        }
        return y;
    }

    private int rowSlider(GuiGraphicsExtractor c, int x, int y, int w, String label, String value, float progress, DoubleConsumer setter) {
        int h = 26;
        text(c, trim(label, w - tw(value) - 8), x, y + 2, TEXT_SOFT);
        text(c, value, x + w - tw(value), y + 2, TEXT_DIM);
        int ty = y + 16;
        float p = Math.max(0f, Math.min(1f, progress));
        rr(c, x, ty, w, 2, 1, 0xFF414346);
        rr(c, x, ty, Math.round((w - 6) * p) + 3, 2, 1, Colors.alpha(accent(), 190));
        rr(c, x + Math.round((w - 6) * p), ty - 2, 6, 6, 3, accent());
        final int fx = x, fw = w;
        hit(x, y + 8, w, h - 6, () -> {}, null, mx -> setter.accept((mx - fx) / (double) fw));
        return y + h;
    }

    private static final int[] PRESETS = {
        0xFFFF4D4D, 0xFFFF9F1C, 0xFFFFD93D, 0xFF4DFF88, 0xFF35E0E0, 0xFF4D9DFF, 0xFFA066FF, 0xFFFF66D9, 0xFFFFFFFF, 0xFF8A8D94
    };

    /** Hex colour input: "# RRGGBB" (8 digits also set alpha). Applies as soon as the text is a valid colour. */
    private int hexField(GuiGraphicsExtractor c, int x, int y, int w, ColorSetting cs) {
        int h = 19;
        boolean editing = hexTarget == cs;
        card(c, x, y + 1, w, h - 2, (h - 2) / 2, 0x52000000, editing ? BORDER_SELECTED : 0x1CFFFFFF);
        String cur = editing && (System.currentTimeMillis() / 500) % 2 == 0 ? "_" : "";
        text(c, "#", x + 8, y + 5, TEXT_FAINT);
        text(c, editing ? hexInput + cur : cs.hex().substring(1), x + 18, y + 5, TEXT);
        hit(x, y, w, h, () -> { hexTarget = cs; hexInput = cs.hex().substring(1); searchFocus = false; friendFocus = false; });
        return y + h;
    }

    private void applyHex() {
        if (hexTarget.setHex(hexInput)) hexTarget.rainbow = false;
    }

    private int rowColor(GuiGraphicsExtractor c, int x, int y, int w, ColorSetting cs, String key) {
        int h = 20;
        boolean hov = hover(x, y, w, h);
        text(c, trim(cs.name, w - 34), x, y + 6, hov ? TEXT : TEXT_SOFT);
        int sx = x + w - 24;
        card(c, sx, y + 3, 24, 13, 4, 0xFF000000 | cs.rgb(), 0x55FFFFFF);
        rr(c, sx + 1, y + 14, 22, 2, 1, Colors.alpha(cs.rgb(), cs.a));
        hit(x, y, w, h, () -> cs.expanded = !cs.expanded);
        y += h;
        if (cs.expanded) {
            y = hexField(c, x + 6, y, w - 6, cs);
            y = rowSlider(c, x + 6, y, w - 6, "Alpha", String.format("%02X", cs.a), cs.a / 255f,
                v -> cs.setChannel(3, (int) Math.round(v * 255)));
            y = rowToggle(c, x + 6, y, w - 6, "Rainbow", key + "rb", cs.rainbow, () -> cs.rainbow = !cs.rainbow);
            if (cs.rainbow) {
                y = rowSlider(c, x + 6, y, w - 6, "Rainbow Speed", String.format(Locale.ROOT, "%.1fx", cs.rainbowSpeed),
                    (float) ((cs.rainbowSpeed - 0.1) / 4.9), v -> cs.rainbowSpeed = Math.round((0.1 + v * 4.9) * 10) / 10.0);
            }
            int n = PRESETS.length, gap = 3;
            int sw = (w - 6 - gap * (n - 1)) / n;
            for (int i = 0; i < n; i++) {
                int px = x + 6 + i * (sw + gap);
                int col = PRESETS[i];
                card(c, px, y + 2, sw, 11, 3, col, hover(px, y + 2, sw, 11) ? 0xFFFFFFFF : 0x44FFFFFF);
                hit(px, y + 2, sw, 11, () -> { int keepA = cs.a; cs.setArgb(col); cs.a = keepA; cs.rainbow = false; });
            }
            y += 18;
        }
        return y;
    }

    // ------------------------------------------------------------------ input

    private String keyName(int key) {
        if (key == GLFW.GLFW_KEY_RIGHT_SHIFT) return "R-Shift";
        if (key == GLFW.GLFW_KEY_LEFT_SHIFT) return "L-Shift";
        if (key == GLFW.GLFW_KEY_RIGHT_CONTROL) return "R-Ctrl";
        if (key == GLFW.GLFW_KEY_LEFT_CONTROL) return "L-Ctrl";
        if (key == GLFW.GLFW_KEY_RIGHT_ALT) return "R-Alt";
        if (key == GLFW.GLFW_KEY_LEFT_ALT) return "L-Alt";
        String n = GLFW.glfwGetKeyName(key, 0);
        if (n != null) return n.toUpperCase(Locale.ROOT);
        String s = InputConstants.getKey(new KeyEvent(key, 0, 0)).getDisplayName().getString();
        return s == null || s.isEmpty() ? "Key " + key : s;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
        double mx = click.x() / uiScale, my = click.y() / uiScale;
        int button = click.button();
        if (bindingModule != null) { bindingModule = null; return true; }
        searchFocus = false; friendFocus = false;
        if (hexTarget != null) { hexTarget = null; ConfigManager.save(); }
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            if (!h.contains(mx, my)) continue;
            if (button == 0) {
                if (h.drag != null) { activeDrag = h; h.drag.accept(mx); }
                h.click.run();
            } else if (button == 1 && h.rightClick != null) h.rightClick.run();
            else if (button == 1) h.click.run();
            return true;
        }
        return super.mouseClicked(click, doubled);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent click, double dx, double dy) {
        if (activeDrag != null && activeDrag.drag != null) { activeDrag.drag.accept(click.x() / uiScale); return true; }
        return super.mouseDragged(click, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent click) {
        if (activeDrag != null) { activeDrag = null; ConfigManager.save(); return true; }
        return super.mouseReleased(click);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double hAmount, double vAmount) {
        mx /= uiScale; my /= uiScale;
        double d = -vAmount * 18;
        // Clamp right here with the limit from the last frame; clamping only while drawing let one frame
        // show the content scrolled past its end before snapping back.
        if (drawer != Drawer.NONE && mx >= dX1 && mx <= dX2 && my >= dY1 - 40 && my <= dY2) drawerScroll = Math.max(0, Math.min(drawerMax, drawerScroll + d));
        else listScroll = Math.max(0, Math.min(listMax, listScroll + d));
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent input) {
        int key = input.key();
        if (bindingModule != null) {
            if (key == GLFW.GLFW_KEY_ESCAPE || key == GLFW.GLFW_KEY_BACKSPACE || key == GLFW.GLFW_KEY_DELETE) bindingModule.bind = -1;
            else bindingModule.bind = key;
            bindingModule = null;
            ConfigManager.save();
            return true;
        }
        if (hexTarget != null) {
            if (key == GLFW.GLFW_KEY_ESCAPE || key == GLFW.GLFW_KEY_ENTER) { hexTarget = null; ConfigManager.save(); }
            else if (key == GLFW.GLFW_KEY_BACKSPACE && !hexInput.isEmpty()) { hexInput = hexInput.substring(0, hexInput.length() - 1); applyHex(); }
            else if (key == GLFW.GLFW_KEY_V && input.hasControlDown()) {
                String clip = Minecraft.getInstance().keyboardHandler.getClipboard().trim();
                if (hexTarget.setHex(clip)) { hexTarget.rainbow = false; hexInput = clip.replace("#", "").toUpperCase(Locale.ROOT); }
            }
            return true;
        }
        if (friendFocus) {
            if (key == GLFW.GLFW_KEY_ESCAPE) friendFocus = false;
            else if (key == GLFW.GLFW_KEY_ENTER) submitFriend();
            else if (key == GLFW.GLFW_KEY_BACKSPACE && !friendInput.isEmpty()) friendInput = friendInput.substring(0, friendInput.length() - 1);
            return true;
        }
        if (searchFocus) {
            if (key == GLFW.GLFW_KEY_ESCAPE || key == GLFW.GLFW_KEY_ENTER) searchFocus = false;
            else if (key == GLFW.GLFW_KEY_BACKSPACE && !search.isEmpty()) { search = search.substring(0, search.length() - 1); listScroll = 0; }
            return true;
        }
        if (key == GLFW.GLFW_KEY_ESCAPE || PitufosClient.openGuiKey.matches(input)) { onClose(); return true; }
        return super.keyPressed(input);
    }

    @Override
    public boolean charTyped(CharacterEvent input) {
        String s = new String(Character.toChars(input.codepoint()));
        if (s.isBlank() && !s.equals(" ")) return true;
        if (hexTarget != null) {
            if (Character.digit(input.codepoint(), 16) >= 0 && hexInput.length() < 8) { hexInput += s.toUpperCase(Locale.ROOT); applyHex(); }
            return true;
        }
        if (friendFocus) {
            if (!s.equals(" ") && friendInput.length() < 16) friendInput += s;
            return true;
        }
        if (searchFocus && search.length() < 32) { search += s; listScroll = 0; return true; }
        return super.charTyped(input);
    }
}
