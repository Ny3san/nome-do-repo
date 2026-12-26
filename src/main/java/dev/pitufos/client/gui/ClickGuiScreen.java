package dev.pitufos.client.gui;

import dev.pitufos.client.PitufosClient;
import dev.pitufos.client.config.ConfigManager;
import dev.pitufos.client.config.Friends;
import dev.pitufos.client.memory.Layers;
import dev.pitufos.client.config.GuiSettings;
import dev.pitufos.client.config.Profiles;
import dev.pitufos.client.module.Category;
import dev.pitufos.client.module.Module;
import dev.pitufos.client.module.ModuleManager;
import dev.pitufos.client.modules.misc.StreamerMode;
import dev.pitufos.client.modules.visual.Disguise;
import dev.pitufos.client.modules.visual.PlayerESP;
import dev.pitufos.client.render.Colors;
import dev.pitufos.client.setting.*;
import java.util.*;
import java.util.function.DoubleConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.lwjgl.glfw.GLFW;

/** In-game module browser and settings drawers. */
public class ClickGuiScreen extends Screen {
    enum Drawer { MODULE, CONFIGS, FRIENDS, SETTINGS, KEYBINDS }
    enum Field { SEARCH, FRIEND, PROFILE }

    static final int TEXT = 0xFFFAFAFA;
    static final int TEXT_SOFT = 0xFFE2E3E5;
    static final int TEXT_DIM = 0xFFB9BABE;
    static final int TEXT_FAINT = 0xFFA9ABAF;
    /** What the second menu paints differently. */
    int card = 0x86141618, cardHover = 0xDB303235, cardSelected = 0xDF363739, border = 0x19FFFFFF, borderSelected = 0x50FFFFFF;
    int input = 0xFF171819, inputIdle = 0xAB111214, inputHot = 0xED252628, list = 0xFF161719, track = 0xFF606164, switchOff = 0xFF494B4E;
    int combo = 0xBB18191B, comboHot = 0xFF303133, comboEdge = 0xFF393A3C;
    /** Accents brighter than this get a dark knob on their switches. */
    int brightAccent = 1250;
    private static final int PANEL_RADIUS = 8, ROW_RADIUS = 6;
    private static final int WINDOW_W = 740, WINDOW_H = 418;
    private static final int SWITCH_W = 18, SWITCH_H = 9;
    /** {@code sounds.json}. A resource pack can replace {@code pitufosclient/sounds/click.ogg}. */
    private static final SoundEvent CLICK = SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath(PitufosClient.MOD_ID, "click"));
    private static final Identifier AVATAR = Identifier.fromNamespaceAndPath(PitufosClient.MOD_ID, "textures/gui/avatar.png");

    /** The sections of the list, in order: the {@code group} of the modules and an item to spot it by. Combat goes by game mode. */
    private static final Map<String, Item> GROUPS = new LinkedHashMap<>();
    static {
        GROUPS.put("Crystal", Items.END_CRYSTAL);
        GROUPS.put("Cart", Items.TNT_MINECART);
        GROUPS.put("Spear x Mace", Items.MACE);
        GROUPS.put("UHC", Items.GOLDEN_APPLE);
        GROUPS.put("Nether Pot", Items.SPLASH_POTION);
        GROUPS.put("Sword", Items.DIAMOND_SWORD);
        GROUPS.put("Air", Items.FEATHER);
        GROUPS.put("Ground", Items.LEATHER_BOOTS);
        GROUPS.put("Players", Items.PLAYER_HEAD);
        GROUPS.put("Chat", Items.WRITABLE_BOOK);
        GROUPS.put("Privacy", Items.CARVED_PUMPKIN);
        GROUPS.put("ESP", Items.ENDER_EYE);
        GROUPS.put("World", Items.GRASS_BLOCK);
        GROUPS.put("Items", Items.DIAMOND_PICKAXE);
        GROUPS.put("Screen", Items.PAINTING);
        GROUPS.put("Appearance", Items.ARMOR_STAND);
        GROUPS.put("Bases", Items.CHEST);
        GROUPS.put("Spawners", Items.SPAWNER);
    }
    static final List<String> GROUP_ORDER = List.copyOf(GROUPS.keySet());

    private static Category category = Category.COMBAT;
    static Drawer drawer = Drawer.MODULE;
    static Module selected;

    private final Map<String, ItemStack> groupIcons = new HashMap<>();
    Backdrop backdrop;
    float openAnim;
    String search = "", friendInput = "", profileInput = "";
    List<Module> results;
    /** The list shows the active modules of every category; the counter in the search field switches it. */
    boolean activeOnly;
    ColorSetting palette;
    private final List<NumberSetting> channels = List.of(
        new NumberSetting("Red", 0, 0, 255, 1), new NumberSetting("Green", 0, 0, 255, 1),
        new NumberSetting("Blue", 0, 0, 255, 1), new NumberSetting("Alpha", 255, 0, 255, 1),
        new NumberSetting("Rainbow speed", 1, 0.1, 5, 0.1).suffix("x"));
    HeaderSetting page;
    long resetUntil, armedUntil;
    /** What {@link #confirm} waits for a second click on. */
    private String armed = "";
    Object focus;
    private MenuEdit edit;
    private boolean invalid;
    /** The key in the settings drawer that waits for its new value. */
    KeybindSetting listening;
    ModeSetting dropdown;
    int menuX, menuY, menuW, menuCursor = -1;
    double listScroll, drawerScroll;
    double listMax, drawerMax; // scroll limits measured while drawing the last frame
    String status = "", hint = "";

    private record Hit(int x1, int y1, int x2, int y2, Runnable click, Runnable rightClick, DoubleConsumer drag,
                       Object field, int textX) {
        boolean contains(double x, double y) { return x >= x1 && x < x2 && y >= y1 && y < y2; }
    }
    final List<Hit> hits = new ArrayList<>();
    int capePage = -1; // -1 shows the profile editor
    Hit activeDrag;
    private PlayerESP rotating;
    /** Value of the range end that stays put during a drag; null until the first drag event picks one. */
    private Integer dragAnchor;
    int listX, listY, listBottom;
    private boolean scrolling;
    private double scrollGrab;
    int clipY1, clipY2;
    private final Map<Object, Float> anims = new HashMap<>();
    private final Map<Object, Float> highlights = new HashMap<>();
    boolean still, pressed;
    private long lastNanos = System.nanoTime();
    float dt;
    int mouseX, mouseY;
    int dX1, dX2, dY1, dY2; // drawer scroll region
    float uiScale = 1f;
    int vw, vh; // virtual (pre-scale) screen size

    public ClickGuiScreen() {
        super(Component.literal(PitufosClient.NAME));
        GROUPS.forEach((name, item) -> groupIcons.put(name, new ItemStack(item)));
        filter("");
        if (selected == null) selected = results.getFirst();
        HeadCache.prefetch(Friends.ALL.stream().map(f -> f.name).toList());
        startEdit(Field.SEARCH);
    }

    /** The menu the player chose. */
    public static ClickGuiScreen open() { return GuiSettings.V2.on() ? new PitufosV2Screen() : new ClickGuiScreen(); }

    @Override public boolean isPauseScreen() { return false; }

    @Override public void removed() {
        pressed = false;
        finishEdit(false);
        ConfigManager.save();
        if (backdrop != null) backdrop.close();
        backdrop = null;
        Layers.release(Layers.Layer.HEADS);
        Layers.release(Layers.Layer.GUI);
    }

    void setDrawer(Drawer d) {
        if (drawer == Drawer.FRIENDS && d != Drawer.FRIENDS) Layers.release(Layers.Layer.HEADS);
        drawer = d;
        drawerScroll = drawerMax = 0;
        page = null;
        palette = null;
        resetUntil = 0;
        capePage = -1;
        status = "";
    }

    // ------------------------------------------------------------------ helpers

    void rr(GuiGraphicsExtractor c, int x, int y, int w, int h, int r, int color) {
        roundedSurface(c, x, y, w, h, r, color, color, 0);
    }

    public static void roundedSurface(GuiGraphicsExtractor c, int x, int y, int w, int h, int r, int top, int bottom, int shadeStart) {
        if (w <= 0 || h <= 0) return;
        r = Math.min(r, Math.min(w, h) / 2);
        if (r <= 0) { UiAtlas.fill(c, x, y, x + w, y + h, top); return; }
        if (w == h && w == r * 2) {
            UiAtlas.sprite(c, Icons.DISC.ordinal(), x, y, w, top);
            return;
        }
        if (shadeStart <= r && MenuBatch.on(c)) {
            MenuBatch.round(x, y, w, h, r, top, bottom);
            return;
        }
        if (h > r * 2) {
            int start = y + Math.max(r, shadeStart);
            if (start > y + r) UiAtlas.fill(c, x, y + r, x + w, start, top);
            UiAtlas.gradient(c, x, start, x + w, y + h - r, top, bottom);
        }
        if (w > r * 2) {
            UiAtlas.fill(c, x + r, y, x + w - r, y + r, top);
            UiAtlas.fill(c, x + r, y + h - r, x + w - r, y + h, bottom);
        }
        UiAtlas.corner(c, x, y, r, false, false, top);
        UiAtlas.corner(c, x + w - r, y, r, true, false, top);
        UiAtlas.corner(c, x, y + h - r, r, false, true, bottom);
        UiAtlas.corner(c, x + w - r, y + h - r, r, true, true, bottom);
    }

    /** A part of a texture of the game. */
    static void blit(GuiGraphicsExtractor c, Identifier texture, int x, int y, int u, int v, int w, int h, int uw, int vh, int tw, int th) {
        MenuBatch.flush(c);
        c.blit(RenderPipelines.GUI_TEXTURED, texture, x, y, u, v, w, h, uw, vh, tw, th);
    }

    void panel(GuiGraphicsExtractor c, int x, int y, int w, int h) {
        roundedSurface(c, x, y + 2, w, h, PANEL_RADIUS, 0x12000000, 0x36000000, 0);
        roundedSurface(c, x, y, w, h, PANEL_RADIUS, 0x19FFFFFF, 0x07FFFFFF, 0);
        roundedSurface(c, x + 1, y + 1, w - 2, h - 2, PANEL_RADIUS - 1, 0x69040507, 0xB4020304, 0);
    }

    private void card(GuiGraphicsExtractor c, int x, int y, int w, int h, int r, int fill, int border) {
        rr(c, x, y, w, h, r, border);
        rr(c, x + 1, y + 1, w - 2, h - 2, Math.max(0, r - 1), fill);
    }

    void text(GuiGraphicsExtractor c, String s, int x, int y, int color) {
        textScaled(c, s, x, y, color, 1f);
    }

    void textScaled(GuiGraphicsExtractor c, String s, int x, int y, int color, float scale) {
        if (UiAtlas.supports(s)) {
            UiAtlas.text(c, s, x, y, color, scale);
            return;
        }
        // Keep the game's Unicode fonts for input outside the menu atlas.
        var m = c.pose();
        m.pushMatrix();
        m.translate(x, y);
        m.scale(scale, scale);
        MenuBatch.flush(c);
        c.text(font, s, 0, 0, color, false);
        m.popMatrix();
    }

    int tw(String s) { return tws(s, 1f); }
    int tws(String s, float scale) {
        return UiAtlas.supports(s) ? UiAtlas.width(s, scale) : Math.round(font.width(s) * scale);
    }

    String trim(String s, int maxW) {
        if (UiAtlas.supports(s)) return UiAtlas.fit(s, maxW, 1);
        if (tw(s) <= maxW) return s;
        int end = s.length();
        while (end > 0 && tw(s.substring(0, end) + "...") > maxW) end = s.offsetByCodePoints(end, -1);
        return s.substring(0, end) + "...";
    }

    float anim(Object key, boolean on) {
        float target = on ? 1f : 0;
        float value = ease(anims.getOrDefault(key, target), target);
        anims.put(key, value);
        return value;
    }

    float ease(float from, float to) {
        if (still || Math.abs(to - from) < 0.005f) return to;
        return to + (from - to) * (float) Math.exp(-dt * 19);
    }

    float highlight(Object key, boolean hot) {
        if (!hot && !highlights.containsKey(key)) return 0;
        float value = hot && pressed ? 1 : ease(highlights.getOrDefault(key, 0f), hot ? 1 : 0);
        if (value == 0) highlights.remove(key);
        else highlights.put(key, value);
        return value;
    }

    void hit(int x, int y, int w, int h, Runnable click) { hit(x, y, w, h, click, null, null); }

    void hit(int x, int y, int w, int h, Runnable click, Runnable right, DoubleConsumer drag) {
        if (y + h <= clipY1 || y >= clipY2) return;
        hits.add(new Hit(x, Math.max(y, clipY1), x + w, Math.min(y + h, clipY2), click, right, drag, null, 0));
    }

    /** Keep module keys quiet while the editor owns keyboard input. */
    public boolean typing() { return focus != null || listening != null || dropdown != null; }

    boolean hover(int x, int y, int w, int h) {
        return dropdown == null && mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h && mouseY >= clipY1 && mouseY < clipY2;
    }

    int accent() {
        var color = GuiSettings.ACCENT;
        return still && color.rainbow ? 0xFF000000 | color.r << 16 | color.g << 8 | color.b : color.argb() | 0xFF000000;
    }

    void toggleSwitch(GuiGraphicsExtractor c, int x, int y, Object key, boolean on) {
        float t = anim(key, on);
        int color = accent();
        int brightness = (color >> 16 & 255) * 3 + (color >> 8 & 255) * 6 + (color & 255);
        if (t > 0 && t < 1) rr(c, x - 2, y - 2, SWITCH_W + 4, SWITCH_H + 4, 6, Colors.alpha(color, Math.round(100 * t * (1 - t))));
        rr(c, x, y, SWITCH_W, SWITCH_H, 4, Colors.lerp(switchOff, color, t));
        int kx = x + 1 + Math.round(t * (SWITCH_W - SWITCH_H));
        rr(c, kx, y + 1, 7, 7, 3, Colors.lerp(0xFFD0D1D3, brightness < brightAccent ? TEXT : 0xFF090A0C, t));
    }

    // ------------------------------------------------------------------ render

    @Override
    public void extractRenderState(GuiGraphicsExtractor c, int mx, int my, float delta) {
        long now = System.nanoTime();
        dt = Math.min(0.1f, (now - lastNanos) / 1_000_000_000f);
        lastNanos = now;
        still = GuiSettings.reducedMotion();
        openAnim = still ? 1 : Math.min(1f, openAnim + dt / 0.19f);
        float ease = 1f - (float) Math.pow(1f - openAnim, 3);
        UiAtlas.prepare();
        uiScale = scale();
        vw = Math.round(width / uiScale); vh = Math.round(height / uiScale);
        int px = (int) (mx / uiScale), py = (int) (my / uiScale);
        if (dropdown != null && (mouseX != px || mouseY != py) && optionAt(px, py) >= 0) menuCursor = -1;
        mouseX = px; mouseY = py;
        menuW = 0;
        hits.clear();
        clipY1 = 0; clipY2 = vh;

        if (backdrop == null) backdrop = new Backdrop();
        MenuBatch.begin(c);
        background(c);

        var m = c.pose();
        m.pushMatrix();
        m.scale(uiScale, uiScale);
        float sc = 0.984f + 0.016f * ease;
        m.translate(vw / 2f, vh / 2f);
        m.scale(sc, sc);
        m.translate(-vw / 2f, -vh / 2f);

        hint = "";
        drawMenu(c, ease);
        // Draw last, outside the drawer scissor, without moving the other settings.
        if (menuW > 0) drawDropdown(c);
        else dropdown = null;
        m.popMatrix();
        MenuBatch.end();
        clipY1 = 0; clipY2 = vh;
        if (openAnim < 1f) hits.clear(); // ignore clicks while the open animation plays
    }

    /** Size of a menu pixel in gui pixels. */
    float scale() {
        float fit = Math.min((float) width / (WINDOW_W + 24), (float) height / (WINDOW_H + 24));
        return Math.min(fit, Math.max(1.45f, 2.55f / minecraft.getWindow().getGuiScale()));
    }

    /** The whole screen, in gui pixels. */
    void background(GuiGraphicsExtractor c) { Backdrop.dim(c, width, height); }

    void drawMenu(GuiGraphicsExtractor c, float ease) {
        int ww = WINDOW_W, wh = WINDOW_H;
        int wx = (vw - ww) / 2, wy = (vh - wh) / 2;
        Backdrop.glass(c, wx, wy, ww, wh);
        backdrop.render(c, vw, vh, still ? 0 : dt, ease);
        int pad = 7;
        int ix = wx + 4, iy = wy + 4, iw = ww - 8;
        int hh = 31, bodyY = iy + hh + 6, bodyH = wy + wh - 4 - bodyY;
        int sw = 164;
        drawSidebar(c, ix, bodyY, sw, bodyH);

        int cx = ix + sw + pad;
        int drawerW = 204, mainW = iw - sw - drawerW - pad * 2;
        int dx = cx + mainW + pad;
        dX1 = dx; dX2 = dx + drawerW;
        listX = cx; listY = bodyY; listBottom = bodyY + bodyH;
        drawModules(c, cx, bodyY, mainW, bodyH);
        drawDrawer(c, dx, bodyY, drawerW, bodyH);
        drawHeader(c, ix, iy, iw, hh);
    }

    void drawDrawer(GuiGraphicsExtractor c, int dx, int bodyY, int drawerW, int bodyH) {
        if (palette != null) drawPalette(c, dx, bodyY, drawerW, bodyH, palette);
        else switch (drawer) {
            case MODULE -> drawModuleDrawer(c, dx, bodyY, drawerW, bodyH, selected);
            case CONFIGS -> drawConfigs(c, dx, bodyY, drawerW, bodyH);
            case FRIENDS -> drawFriends(c, dx, bodyY, drawerW, bodyH);
            case SETTINGS -> drawClientSettings(c, dx, bodyY, drawerW, bodyH);
            case KEYBINDS -> drawKeybinds(c, dx, bodyY, drawerW, bodyH);
        }
    }

    private void drawHeader(GuiGraphicsExtractor c, int x, int y, int w, int h) {
        int center = y + h / 2;
        roundedSurface(c, x, y, w, h, PANEL_RADIUS, 0x19FFFFFF, 0x08FFFFFF, 0);
        roundedSurface(c, x + 1, y + 1, w - 2, h - 2, PANEL_RADIUS - 1, 0x990A0B0C, 0xD9010203, 0);
        UiAtlas.sprite(c, Icons.LOGO.ordinal(), x + 9, center - 9, 18, TEXT);
        textScaled(c, PitufosClient.NAME, x + 32, center - 5, TEXT, 1.14f);

        if (hint.isEmpty()) {
            int active = PitufosClient.modules().activeCount();
            String mid = active + " ACTIVE";
            int left = x + (w - tws(mid, 0.86f) - 10) / 2;
            UiAtlas.sprite(c, Icons.DISC.ordinal(), left, center - 2, 4, active > 0 ? accent() : TEXT_DIM);
            textScaled(c, mid, left + 10, center - 3, TEXT_DIM, 0.86f);
        } else {
            String line = trim(hint, (int) ((w - 260) / 0.88f));
            textScaled(c, line, x + (w - tws(line, 0.88f)) / 2, center - 4, TEXT_SOFT, 0.88f);
        }

        if (GuiSettings.SHOW_PERF.on()) {
            Minecraft mc = Minecraft.getInstance();
            String perf = "FPS: " + mc.getFps() + "   \u00B7   VSync: " + (mc.options.enableVsync().get() ? "On" : "Off");
            textScaled(c, perf, x + w - tws(perf, 0.85f) - 12, center - 3, TEXT_DIM, 0.85f);
        }
    }

    private void drawSidebar(GuiGraphicsExtractor c, int x, int y, int w, int h) {
        panel(c, x, y, w, h);
        int px = x + 6, pw = w - 12;
        textScaled(c, "Client categories", px + 5, y + 9, TEXT_FAINT, 0.83f);
        int cy = y + 23;
        for (Category cat : Category.values()) {
            sideButton(c, px, cy, pw, 25, cat.label, Icons.valueOf(cat.name()), cat == category && !global(),
                cat == category && !global() ? results.size() : 0, cat, () -> {
                    category = cat;
                    activeOnly = false;
                    filter("");
                    selectModule(selected.category == cat ? selected : results.getFirst());
                });
            cy += 29;
        }
        String user = StreamerMode.censor(Minecraft.getInstance().getUser().getName());
        int uy = y + h - 42;

        // Settings block sits at the bottom, just above the user card.
        int sy = uy - 159;
        UiAtlas.fill(c, px + 5, sy - 3, px + pw - 5, sy - 2, 0x13FFFFFF);
        textScaled(c, "Settings", px + 5, sy + 4, TEXT_FAINT, 0.83f);
        sideButton(c, px, sy + 18, pw, 24, "Configs", Icons.CONFIGS, drawer == Drawer.CONFIGS, -1, "configs", () -> openDrawer(Drawer.CONFIGS));
        sideButton(c, px, sy + 45, pw, 24, "Friends", Icons.FRIENDS, drawer == Drawer.FRIENDS, -1, "friends", () -> openDrawer(Drawer.FRIENDS));
        sideButton(c, px, sy + 72, pw, 24, "Settings", Icons.SETTINGS, drawer == Drawer.SETTINGS, -1, "settings", () -> openDrawer(Drawer.SETTINGS));
        sideButton(c, px, sy + 99, pw, 24, "Keybinds", Icons.KEYBINDS, drawer == Drawer.KEYBINDS, -1, "keybinds", () -> openDrawer(Drawer.KEYBINDS));

        card(c, px, uy, pw, 35, 8, card, border);
        if (!DiscordAvatar.draw(c, x + 14, uy + 7, 22))
            blit(c, AVATAR, x + 14, uy + 7, 0, 0, 22, 22, 34, 34, 34, 34);
        textScaled(c, trim(user, w - 67), x + 43, uy + 8, TEXT_SOFT, 0.98f);
        textScaled(c, PitufosClient.NAME + " user", x + 43, uy + 20, TEXT_FAINT, 0.81f);
        UiAtlas.sprite(c, Icons.DISC.ordinal(), x + w - 17, uy + 9, 3, 0xFFAAADAF);
    }

    void openDrawer(Drawer d) {
        setDrawer(drawer == d ? Drawer.MODULE : d);
        if (drawer == Drawer.CONFIGS) Profiles.refresh();
    }

    private void sideButton(GuiGraphicsExtractor c, int x, int y, int w, int h, String label, Icons icon, boolean sel, int count, Object key, Runnable click) {
        boolean hov = hover(x, y, w, h);
        float t = anim(key, sel), over = highlight(key, hov);
        if (over > 0) rr(c, x, y, w, h, h / 2, Colors.alpha(TEXT, Math.round((pressed ? 32 : 15) * over)));
        if (t > 0.01f) {
            if (count >= 0) {
                // Turn the surface so the highlight fades from the icon towards the count.
                var matrix = c.pose();
                matrix.pushMatrix();
                matrix.translate(x, y + h);
                matrix.rotate(-(float) Math.PI / 2);
                roundedSurface(c, 0, 0, h, w, h / 2, Colors.mulAlpha(0x38FFFFFF, t), Colors.mulAlpha(0x20FFFFFF, t), 0);
                roundedSurface(c, 1, 1, h - 2, w - 2, h / 2 - 1, Colors.mulAlpha(0x6B252627, t), Colors.mulAlpha(0xBE151617, t), 0);
                matrix.popMatrix();
            } else rr(c, x, y, w, h, h / 2, Colors.mulAlpha(0x1FFFFFFF, t));
        }
        int color = Colors.lerp(TEXT_DIM, TEXT, Math.max(t, over));
        UiAtlas.sprite(c, icon.ordinal(), x + 9, y + (h - 12) / 2, 12, color);
        textScaled(c, label, x + 28, y + (h - 9) / 2, color, 1f);
        if (count >= 0 && sel) {
            String n = Integer.toString(count);
            int bw = Math.max(12, tws(n, 0.76f) + 5);
            int bx = x + w - bw - 7;
            rr(c, bx, y + (h - 12) / 2, bw, 12, 6, 0xFFF9FAFA);
            textScaled(c, n, bx + (bw - tws(n, 0.76f)) / 2, y + (h - 6) / 2, 0xFF0A0B0B, 0.76f);
        }
        hit(x, y, w, h, click);
    }

    // ---- module list

    void filter(String query) {
        search = query;
        updateResults();
        listScroll = listMax = 0;
    }

    private void updateResults() {
        List<Module> modules = PitufosClient.modules().all();
        if (activeOnly) modules = modules.stream().filter(Module::isEnabled).toList();
        results = activeOnly && search.isBlank() ? modules : ModuleManager.filter(modules, category, search);
        if (!global()) results = results.stream().sorted(Comparator.comparingInt(m -> GROUP_ORDER.indexOf(m.group))).toList();
    }

    /** The list is not limited to the current category. */
    boolean global() { return activeOnly || !search.isBlank(); }

    /** Modules can also be switched by their keys while the menu is open. */
    @Override public void tick() { if (activeOnly) updateResults(); }

    void selectModule(Module m) {
        selected = m;
        category = m.category;
        setDrawer(Drawer.MODULE);
    }

    private void drawModules(GuiGraphicsExtractor c, int x, int y, int w, int h) {
        panel(c, x, y, w, h);
        int px = x + 8, pw = w - 18, fy = y + 9;
        boolean global = global();
        field(c, Field.SEARCH, px, fy, pw, 25, 26, 56, search, "Search all modules...");
        Icons.draw(c, Icons.SEARCH, px + 9, fy + 8, focus == Field.SEARCH ? TEXT : TEXT_DIM);
        String count = Integer.toString(results.size());
        int right = px + pw - (search.isEmpty() ? 6 : 23);
        int badge = Math.max(15, tws(count, 0.86f) + 8);
        boolean badgeHot = hover(right - badge, fy + 5, badge, 15);
        if (badgeHot) hint = activeOnly ? "Click to show every module" : "Click to show only the active modules";
        rr(c, right - badge, fy + 5, badge, 15, 7, activeOnly ? 0xFFF9FAFA : badgeHot ? 0x38FFFFFF : 0x10FFFFFF);
        textScaled(c, count, right - (badge + tws(count, 0.86f)) / 2, fy + 9, activeOnly ? 0xFF0A0B0B : TEXT_SOFT, 0.86f);
        hit(right - badge, fy + 5, badge, 15, () -> {
            activeOnly = !activeOnly;
            filter(search);
        });
        if (!search.isEmpty()) clearButton(c, px + pw - 20, fy + 4, Field.SEARCH);

        int ly1 = fy + 32, ly2 = y + h - 7;
        clipY1 = ly1; clipY2 = ly2;
        MenuBatch.clip(c, px - 2, ly1, px + pw + 2, ly2);
        int rowH = GuiSettings.SHOW_DESC.on() ? 40 : 27;
        int start = ly1 - (int) listScroll, cy = start;
        if (results.isEmpty()) {
            String msg = activeOnly && search.isBlank() ? "No active modules" : "No matches in any category";
            text(c, msg, px + (pw - tw(msg)) / 2, ly1 + 30, TEXT_DIM);
            actionButton(c, px + (pw - 78) / 2, ly1 + 46, 78, 18, activeOnly ? "Show all" : "Clear search", () -> {
                activeOnly = false;
                filter("");
            });
        }
        Category last = null;
        String lastGroup = null;
        for (Module module : results) {
            if (!global() && !module.group.equals(lastGroup)) {
                if (lastGroup != null) cy += 6;
                lastGroup = module.group;
                groupHeader(c, lastGroup, px, cy, pw);
                cy += 21;
            }
            if (global && last != module.category) {
                last = module.category;
                Icons.draw(c, Icons.valueOf(last.name()), px + 6, cy + 5, TEXT_DIM);
                textScaled(c, last.label, px + 21, cy + 6, TEXT_DIM, 0.9f);
                cy += 19;
            }
            if (cy + rowH > ly1 && cy < ly2) drawModuleCard(c, module, px, cy, pw, rowH);
            cy += rowH + 6;
        }
        int contentH = cy - start;
        MenuBatch.unclip(c);
        clipY1 = 0; clipY2 = vh;
        listMax = Math.max(0, contentH - (ly2 - ly1));
        listScroll = Math.clamp(listScroll, 0, listMax);
        if (listMax > 0) scrollbar(c, x + w - 5, ly1, ly2, listScroll, listMax, contentH, v -> listScroll = v);
    }

    private void groupHeader(GuiGraphicsExtractor c, String name, int x, int y, int w) {
        ItemStack icon = groupIcons.get(name);
        if (icon != null) {
            MenuBatch.flush(c);
            c.item(icon, x + 2, y);
        }
        text(c, name, x + 23, y + 4, TEXT);
        int count = 0, on = 0;
        for (Module m : results) if (m.group.equals(name)) {
            count++;
            if (m.isEnabled()) on++;
        }
        String state = on + " / " + count + " on";
        int right = x + w - tws(state, 0.8f) - 3, line = x + 30 + tw(name);
        textScaled(c, state, right, y + 5, on > 0 ? TEXT_SOFT : TEXT_FAINT, 0.8f);
        UiAtlas.fill(c, line, y + 8, right - 7, y + 9, 0x2CFFFFFF);
    }

    private void drawModuleCard(GuiGraphicsExtractor c, Module m, int x, int y, int w, int h) {
        boolean sel = drawer == Drawer.MODULE && m == selected;
        boolean hov = hover(x, y, w - 34, h), switchHot = hover(x + w - 34, y, 34, h);
        float st = anim("mc:" + m.name, sel);
        float over = highlight(m.name, hov || switchHot);
        int edge = Math.round(16 + 12 * over + 51 * st);
        int fill = Colors.lerp(0x830F1012, 0xE52E3032, st);
        int hoverFill = Colors.lerp(0xCC242527, 0xED383A3C, st);
        card(c, x, y, w, h, ROW_RADIUS, Colors.lerp(fill, pressed && hov ? 0xEF424446 : hoverFill, over), Colors.alpha(TEXT, edge));
        boolean showDesc = GuiSettings.SHOW_DESC.on();
        int nameY = showDesc ? y + 9 : y + (h - 8) / 2;
        String bind = m.bind.get() >= 0 ? "[" + m.bind.keyName() + "]" : "";
        int maxW = w - 49;
        String name = trim(m.displayName, maxW - tws(bind, 0.8f) - 3);
        text(c, name, x + 11, nameY - 1, sel || hov || m.isEnabled() ? TEXT : TEXT_SOFT);
        if (!bind.isEmpty()) textScaled(c, bind, x + 13 + tw(name), nameY + 1, TEXT_DIM, 0.8f);
        if (showDesc) {
            float scale = 0.87f;
            String detail = trim(m.description, (int) (maxW / scale));
            if (hov && !detail.equals(m.description)) hint = m.description;
            textScaled(c, detail, x + 11, y + 22, sel || hov ? TEXT_DIM : TEXT_FAINT, scale);
        }
        if (switchHot) rr(c, x + w - 31, y + (h - 17) / 2, 26, 17, 8, 0x21FFFFFF);
        toggleSwitch(c, x + w - SWITCH_W - 9, y + (h - SWITCH_H) / 2, "tg:" + m.name, m.isEnabled());
        Runnable toggle = () -> { clickSound(); m.toggle(); ConfigManager.save(); };
        hit(x + w - 34, y, 34, h, toggle, toggle, null);
        hit(x, y, w - 34, h, () -> {
            if (!sel || palette != null) selectModule(m);
        }, toggle, null);
    }

    void scrollbar(GuiGraphicsExtractor c, int x, int y1, int y2, double scroll, double max, int content, DoubleConsumer to) {
        int trackH = y2 - y1;
        int thumbH = Math.max(14, (int) (trackH * (trackH / (double) content)));
        int ty = y1 + (int) ((trackH - thumbH) * (scroll / max));
        boolean hot = hover(x - 3, y1, 7, trackH);
        rr(c, x, ty, 3, thumbH, 1, hot || scrolling ? 0xEFFFFFFF : 0x79FFFFFF);
        hit(x - 3, y1, 7, trackH, () -> {
            scrolling = true;
            scrollGrab = mouseY >= ty && mouseY < ty + thumbH ? mouseY - ty : thumbH / 2.0;
        }, null, mx -> {
            to.accept(Math.clamp((mouseY - y1 - scrollGrab) / (trackH - thumbH), 0, 1) * max);
        });
    }

    // ---- drawers

    /** Draws drawer card + title block; returns the y where scrollable content starts. */
    private int drawerFrame(GuiGraphicsExtractor c, int x, int y, int w, int h, String title, String subtitle, Runnable reset) {
        panel(c, x, y, w, h);
        int px = x + 12;
        textScaled(c, trim(title, (int) ((w - 68) / 1.13f)), px, y + 11, TEXT, 1.13f);
        textScaled(c, trim(subtitle, (int) ((w - 28) / 0.87f)), px, y + 26, TEXT_DIM, 0.87f);
        if (reset != null) resetButton(c, x + w - 9, y + 9, title, reset);
        UiAtlas.fill(c, px, y + 41, x + w - 12, y + 42, 0x14FFFFFF);
        return y + 47;
    }

    void resetButton(GuiGraphicsExtractor c, int right, int gy, String title, Runnable reset) {
        boolean armed = resetUntil > System.currentTimeMillis();
        int bw = armed ? 43 : 19, gx = right - bw;
        boolean hot = hover(gx, gy, bw, 19);
        float over = highlight(Icons.GEAR, hot || armed);
        rr(c, gx, gy, bw, 19, 6, Colors.lerp(0x0DFFFFFF, 0x36FFFFFF, over));
        if (armed) textScaled(c, "Confirm", gx + 6, gy + 6, TEXT, 0.9f);
        else Icons.draw(c, Icons.GEAR, gx + 5, gy + 5, hot ? TEXT : TEXT_DIM);
        if (hot) hint = "Reset " + title + " to defaults";
        hit(gx, gy, bw, 19, () -> {
            if (resetUntil > System.currentTimeMillis()) {
                reset.run();
                resetUntil = 0;
                ConfigManager.save();
            } else resetUntil = System.currentTimeMillis() + 2500;
        });
    }

    void beginScroll(GuiGraphicsExtractor c, int x, int y1, int w, int y2) {
        dX1 = x; dX2 = x + w; dY1 = y1; dY2 = y2;
        clipY1 = y1; clipY2 = y2;
        MenuBatch.clip(c, x + 2, y1, x + w - 2, y2);
    }

    void endScroll(GuiGraphicsExtractor c, int x, int w, int contentH) {
        MenuBatch.unclip(c);
        clipY1 = 0; clipY2 = vh;
        double max = Math.max(0, contentH - (dY2 - dY1));
        drawerMax = max;
        drawerScroll = Math.max(0, Math.min(max, drawerScroll));
        if (max > 0) scrollbar(c, x + w - 5, dY1, dY2, drawerScroll, max, contentH, v -> drawerScroll = v);
    }

    private void drawModuleDrawer(GuiGraphicsExtractor c, int x, int y, int w, int h, Module m) {
        int top = drawerFrame(c, x, y, w, h, m.displayName, m.category.label + "  /  " + m.group,
            m.settings.isEmpty() ? null : () -> resetModule(m));
        int px = x + 12, pw = w - 24;
        textScaled(c, "General", px, top + 4, TEXT_FAINT, 0.86f);
        top = rowToggle(c, px, top + 15, pw, "Enabled", m, m.isEnabled(), () -> { m.toggle(); ConfigManager.save(); });
        top = rowBind(c, px, top, pw, "Toggle Bind", m.bind) + 2;
        if (m.category == Category.VISUAL || m.category == Category.DRDONUT)
            top = drawTabs(c, px, top, pw, m.settings);
        beginScroll(c, x, top, w, y + h - 6);
        int start = top - (int) drawerScroll;
        endScroll(c, x, w, drawModuleBody(c, px, start, pw, m) - start + 4);
    }

    void resetModule(Module m) {
        m.resetSettings();
        drawerScroll = 0;
        capePage = -1;
    }

    /** The preview, the capes or the rows of a module; returns where they end. */
    int drawModuleBody(GuiGraphicsExtractor c, int px, int cy, int pw, Module m) {
        int preview = m.previewHeight(page);
        if (preview > 0) {
            int previewY = cy;
            int inside = hover(px, cy, pw, preview) ? mouseY - cy : -1;
            MenuBatch.outside(c, () -> m.drawPreview(c, px, previewY, pw, mouseX - px, inside));
            hit(px, cy, pw, preview, () -> { m.previewClick(mouseX - px, mouseY - previewY, pw); ConfigManager.save(); });
            if (m instanceof PlayerESP esp) hit(px, cy, pw / 2, preview - 4, () -> rotating = esp);
            cy += preview;
        }
        if (m instanceof Disguise d) cy = drawDisguise(c, px, cy, pw, d);
        else if (m.settings.isEmpty()) {
            cy = description(c, m.description, px, cy + 6, pw);
        } else cy = drawSettingRows(c, px, cy, pw, m.settings);
        return cy;
    }

    /** Keep the section selector in view even when a page has a long list of controls. */
    int drawTabs(GuiGraphicsExtractor c, int x, int y, int w, List<Setting<?>> settings) {
        if (settings.isEmpty() || !(settings.getFirst() instanceof HeaderSetting)) return y;
        int count = 0, space = w - 4;
        float scale = 0.82f;
        for (Setting<?> s : settings) {
            if (!(s instanceof HeaderSetting header) || !s.isVisible()) continue;
            if (page == null || !page.isVisible()) page = header;
            space -= tws(header.name, scale);
            count++;
        }
        if (count == 0) return y;
        rr(c, x, y, w, 22, 6, 0x0CFFFFFF);
        int left = x + 2;
        for (Setting<?> s : settings) {
            if (!(s instanceof HeaderSetting header) || !s.isVisible()) continue;
            int tw = tws(header.name, scale), extra = space / count;
            int bw = tw + extra;
            boolean active = page == header;
            boolean hot = hover(left, y, bw, 22);
            float glow = Math.max(anim(header, active), highlight(header, hot) * 0.55f);
            if (glow > 0) rr(c, left, y + 2, bw, 18, 5, Colors.alpha(TEXT, Math.round(glow * 45)));
            textScaled(c, header.name, left + extra / 2, y + 7, active || hot ? TEXT : TEXT_DIM, scale);
            hit(left, y, bw, 22, () -> { page = header; drawerScroll = drawerMax = 0; });
            left += bw;
            space -= extra;
            count--;
        }
        return y + 27;
    }

    private static final int CAPE_COLS = 6, CAPE_ROWS = 3, CAPES_PER_PAGE = CAPE_COLS * CAPE_ROWS;

    private int drawDisguise(GuiGraphicsExtractor c, int x, int y, int w, Disguise d) {
        int selectedCape = d.cape.index(), preview = selectedCape;
        int tabs = y + 56, body = tabs + 26;
        boolean gallery = capePage >= 0;
        Runnable showCapes = () -> capePage = Math.max(0, selectedCape - 1) / CAPES_PER_PAGE;
        rr(c, x, tabs, w, 21, 7, 0x09000000);
        choice(c, x + 2, tabs + 2, w / 2 - 2, "Profile", !gallery, () -> capePage = -1);
        choice(c, x + w / 2, tabs + 2, w - w / 2 - 2, "Capes", gallery, showCapes);
        int bottom;
        if (gallery) {
            int first = 1 + capePage * CAPES_PER_PAGE;
            int pages = Math.ceilDiv(d.cape.modes.length - 1, CAPES_PER_PAGE);
            for (int i = first; i < Math.min(first + CAPES_PER_PAGE, d.cape.modes.length); i++) {
                int cell = i - first, col = cell % CAPE_COLS;
                int left = x + col * (w + 3) / CAPE_COLS, top = body + cell / CAPE_COLS * 34;
                int width = x + (col + 1) * (w + 3) / CAPE_COLS - 3 - left;
                boolean hot = hover(left, top, width, 31), chosen = selectedCape == i;
                if (hot) preview = i;
                card(c, left, top, width, 31, 6, chosen ? cardSelected : hot ? cardHover : card,
                    chosen ? accent() : hot ? borderSelected : border);
                drawCape(c, d, i, left + (width - 15) / 2, top + 3, 15, 24);
                if (chosen) rr(c, left + width / 2 - 5, top + 28, 10, 2, 1, accent());
                int index = i;
                hit(left, top, width, 31, () -> { d.cape.set(d.cape.modes[index]); ConfigManager.save(); });
            }
            int footer = body + CAPE_ROWS * 34 + 3;
            choice(c, x, footer, 67, "Original", selectedCape == 0, () -> { d.cape.reset(); ConfigManager.save(); });
            actionButton(c, x + w - 98, footer, 25, 17, "<", () -> capePage = Math.floorMod(capePage - 1, pages));
            String page = (capePage + 1) + " / " + pages;
            text(c, page, x + w - 49 - tw(page) / 2, footer + 4, TEXT_SOFT);
            actionButton(c, x + w - 25, footer, 25, 17, ">", () -> capePage = (capePage + 1) % pages);
            bottom = footer + 17;
        } else {
            int cy = rowText(c, x, body, w, d.alias);
            cy = rowText(c, x, cy, w, d.skin);
            cy = rowMode(c, x, cy + 3, w, d.arms);
            textScaled(c, "Local only  ·  Enter saves  ·  Esc cancels", x, cy + 8, TEXT_DIM, 0.82f);
            bottom = cy + 18;
        }

        roundedSurface(c, x, y, w, 51, 9, 0xFF242529, 0xFF141518, 0);
        card(c, x + 7, y + 8, 35, 35, 7, 0xBF111214, borderSelected);
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null) {
            Identifier face = mc.player.getSkin().body().texturePath();
            blit(c, face, x + 11, y + 12, 8, 8, 27, 27, 8, 8, 64, 64);
            blit(c, face, x + 10, y + 11, 40, 8, 29, 29, 8, 8, 64, 64);
        }
        String name = focus == d.alias ? edit.value() : d.alias.get();
        if (name.isBlank()) name = StreamerMode.censor(mc.getUser().getName());
        int tx = x + 49, available = w - 85;
        boolean nameHot = hover(tx, y + 3, available, 15);
        boolean skinHot = hover(tx, y + 18, available, 13) || hover(x + 6, y + 7, 37, 37);
        text(c, trim(name, available), tx, y + 8, nameHot ? TEXT : TEXT_SOFT);
        String skinStatus = focus == d.skin && !edit.value().equals(d.skin.get()) ? "Enter to apply skin" : d.skinStatus();
        textScaled(c, trim(skinStatus, (int) (available / 0.8f)), tx, y + 22, skinHot ? TEXT : TEXT_DIM, 0.8f);
        hit(tx, y + 3, available, 15, () -> editProfile(d.alias));
        hit(tx, y + 18, available, 13, () -> editProfile(d.skin));
        hit(x + 6, y + 7, 37, 37, () -> editProfile(d.skin));
        hit(tx, y + 31, available, 17, showCapes);
        hit(x + w - 34, y + 4, 32, 43, showCapes);
        String label = preview == 0 ? "Original cape" : d.cape.modes[preview];
        if (d.capeFailed(preview)) label += " (offline)";
        textScaled(c, trim(label, (int) (available / 0.86f)), tx, y + 35,
            preview == selectedCape ? TEXT_SOFT : 0xFFFFDAA0, 0.86f);
        if (preview > 0) drawCape(c, d, preview, x + w - 28, y + 9, 20, 32);
        else if (mc.player != null) {
            var original = mc.player.getSkin().cape();
            if (original != null) blit(c, original.texturePath(), x + w - 28, y + 9, 1, 1, 20, 32, 10, 16, 64, 32);
        }
        return bottom;
    }

    private void editProfile(TextSetting field) {
        capePage = -1;
        startEdit(field);
        edit.input.selectAll();
    }

    private void drawCape(GuiGraphicsExtractor c, Disguise d, int index, int x, int y, int w, int h) {
        Identifier texture = d.capeTexture(index);
        if (texture != null) blit(c, texture, x, y, 1, 1, w, h, 10, 16, 64, 32);
        else if (d.capeFailed(index)) text(c, "!", x + w / 2 - 2, y + (h - 8) / 2, TEXT_DIM);
        else for (int i = -1; i <= 1; i++) {
            float pulse = still ? 0 : (float) Math.cos(lastNanos * 0.000000007 - i * 1.35);
            rr(c, x + w / 2 - 1 + i * 4, y + h / 2 - 1, 2, 2, 1, Colors.alpha(TEXT, Math.round(163 + pulse * 88)));
        }
    }

    private void choice(GuiGraphicsExtractor c, int x, int y, int w, String label, boolean active, Runnable click) {
        boolean hot = hover(x, y, w, 17);
        float t = Math.max(anim(label, active), highlight(label, hot) * 0.65f);
        card(c, x, y, w, 17, 5, Colors.lerp(card, cardSelected, t), Colors.lerp(border, borderSelected, t));
        text(c, label, x + (w - tw(label)) / 2, y + 4, active || hot ? TEXT : TEXT_DIM);
        hit(x, y, w, 17, click);
    }

    private void drawClientSettings(GuiGraphicsExtractor c, int x, int y, int w, int h) {
        int top = drawerFrame(c, x, y, w, h, "Client settings", PitufosClient.NAME + " interface", () -> { for (Setting<?> s : GuiSettings.ALL) s.reset(); });
        int px = x + 12, pw = w - 24;
        beginScroll(c, x, top, w, y + h - 6);
        int cy = top - (int) drawerScroll, start = cy;
        actionButton(c, px, cy + 2, pw, 26, GuiSettings.V2.on() ? "Switch to classic menu" : "Switch to Pitufos v2", () -> {
            GuiSettings.V2.toggle();
            minecraft.gui.setScreen(open());
        });
        cy += 34;
        cy = drawSettingRows(c, px, cy, pw, GuiSettings.ALL);
        actionButton(c, px, cy + 4, pw, 26, "Sync Discord", DiscordAvatar::sync);
        cy += 34;
        if (!DiscordAvatar.status().isEmpty()) {
            text(c, trim(DiscordAvatar.status(), pw), px, cy, TEXT_SOFT);
            cy += 12;
        }
        endScroll(c, x, w, cy - start + 6);
    }

    /** Every module with its key, the ones in use first. Keys are set here like in the module's own settings. */
    private void drawKeybinds(GuiGraphicsExtractor c, int x, int y, int w, int h) {
        int top = drawerFrame(c, x, y, w, h, "Keybinds", "Module and key", null);
        int px = x + 12, pw = w - 24;
        beginScroll(c, x, top, w, y + h - 6);
        int cy = top - (int) drawerScroll, start = cy;
        for (boolean used : new boolean[] {true, false}) {
            textScaled(c, used ? "In use" : "Not set", px + 1, cy + 6, TEXT_FAINT, 0.9f);
            cy += 18;
            int first = cy;
            for (Module m : PitufosClient.modules().all()) {
                if (m.bind.get() >= 0 == used) cy = rowBind(c, px, cy, pw, m.displayName, m.bind);
                for (Setting<?> s : m.settings)
                    if (s instanceof KeybindSetting k && k.get() >= 0 && used) cy = rowBind(c, px, cy, pw, m.displayName + " " + k.displayName, k);
            }
            if (cy == first) {
                textScaled(c, "None", px + 1, cy + 4, TEXT_DIM, 0.9f);
                cy += 16;
            }
            cy += 4;
        }
        endScroll(c, x, w, cy - start + 6);
    }

    private void drawConfigs(GuiGraphicsExtractor c, int x, int y, int w, int h) {
        int top = drawerFrame(c, x, y, w, h, "Configs", "Active config: " + Profiles.active(), null);
        int px = x + 12, pw = w - 24, half = (pw - 4) / 2;
        field(c, Field.PROFILE, px, top, pw, 21, 8, 8, profileInput, "Config name");
        int by = top + 26;
        actionButton(c, px, by, half, 22, armed("save") ? "Overwrite?" : "Save config", this::submitProfile);
        actionButton(c, px + pw - half, by, half, 22, armed("reset") ? "Are you sure?" : "Reset config", () -> {
            if (!confirm("reset")) return;
            ConfigManager.resetAll();
            ConfigManager.save();
            status = "Everything is off and back to default.";
        });
        by += 27;
        textScaled(c, trim(status.isEmpty() ? "Click a config to load it" : status, (int) (pw / 0.82f)), px + 1, by, TEXT_DIM, 0.82f);
        by += 13;
        beginScroll(c, x, by, w, y + h - 6);
        int cy = by - (int) drawerScroll, start = cy;
        for (String name : List.copyOf(Profiles.names())) {
            boolean active = name.equals(Profiles.active()), fixed = name.equals(Profiles.DEFAULT);
            card(c, px, cy, pw, 26, ROW_RADIUS, active ? cardSelected : hover(px, cy, pw, 26) ? cardHover : card, active ? borderSelected : border);
            String delete = armed("delete " + name) ? "Delete?" : "x";
            int dw = fixed ? 0 : tw(delete) + 12, dx = px + pw - dw - 4;
            text(c, trim(name, pw - dw - 18), px + 8, cy + 9, TEXT);
            hit(px, cy, pw, 26, () -> status = Profiles.load(name) ? "Loaded " + name + "." : "Could not load " + name + ".");
            if (!fixed) {
                boolean hot = hover(dx, cy + 4, dw, 18);
                card(c, dx, cy + 4, dw, 18, 5, hot ? cardHover : card, border);
                text(c, delete, dx + 6, cy + 9, hot ? TEXT : TEXT_DIM);
                hit(dx, cy + 4, dw, 18, () -> {
                    if (confirm("delete " + name)) status = Profiles.delete(name) ? "Deleted " + name + "." : "Could not delete " + name + ".";
                });
            }
            cy += 30;
        }
        endScroll(c, x, w, cy - start);
    }

    private boolean armed(String action) { return armed.equals(action) && armedUntil > System.currentTimeMillis(); }

    /** True on the second click within 2.5 seconds. */
    private boolean confirm(String action) {
        boolean sure = armed(action);
        armed = sure ? "" : action;
        armedUntil = System.currentTimeMillis() + 2500;
        return sure;
    }

    /** Without a name it saves the active config. */
    private void submitProfile() {
        String typed = focus == Field.PROFILE ? edit.value().strip() : profileInput.strip();
        String name = typed.isEmpty() ? Profiles.active() : typed;
        if (!name.equalsIgnoreCase(Profiles.active()) && Profiles.exists(name) && !confirm("save")) return;
        if (!Profiles.save(name)) {
            status = "Could not save. Start the name with a letter or digit.";
            return;
        }
        cancelEdit();
        profileInput = "";
        status = "Saved " + Profiles.active() + ".";
    }

    void actionButton(GuiGraphicsExtractor c, int x, int y, int w, int h, String label, Runnable click) {
        boolean hov = hover(x, y, w, h);
        float over = highlight(label, hov);
        card(c, x, y, w, h, ROW_RADIUS, Colors.lerp(card, pressed && hov ? cardSelected : cardHover, over),
            Colors.lerp(border, borderSelected, over));
        text(c, label, x + (w - tw(label)) / 2, y + (h - 8) / 2, TEXT);
        hit(x, y, w, h, click);
    }

    private void drawFriends(GuiGraphicsExtractor c, int x, int y, int w, int h) {
        int top = drawerFrame(c, x, y, w, h, "Friends", "Shift + middle click adds or removes", null);
        int px = x + 10, pw = w - 20;
        int ch = 69;
        float over = highlight(Icons.USER_ADD, hover(px, top, pw, 36));
        card(c, px, top, pw, ch, PANEL_RADIUS, card, Colors.lerp(border, borderSelected, over));
        card(c, px + 8, top + 8, 24, 24, 7, Colors.lerp(0xFF2B2C2F, 0xFF404145, over), borderSelected);
        UiAtlas.sprite(c, Icons.USER_ADD.ordinal(), px + 13, top + 13, 14, TEXT_SOFT);
        text(c, "Add new friend", px + 40, top + 10, TEXT);
        textScaled(c, status.isEmpty() ? "Type a name and press Enter" : status, px + 40, top + 22,
            status.isEmpty() ? TEXT_DIM : 0xFFFFBAA8, 0.8f);
        hit(px, top, pw, 36, () -> startEdit(Field.FRIEND));
        int fy = top + 41, fh = 21;
        field(c, Field.FRIEND, px + 6, fy, pw - 12, fh, 8, 24, friendInput, "Player name");
        Icons.draw(c, Icons.ENTER, px + pw - 22, fy + 6, hover(px + pw - 28, fy, 22, fh) ? TEXT : TEXT_DIM);
        hit(px + pw - 28, fy, 22, fh, this::submitFriend);

        int ly = rowToggle(c, px + 2, top + ch + 4, pw - 4, "Use Friends", Friends.USE, Friends.USE.on(),
            () -> { Friends.USE.toggle(); ConfigManager.save(); }) + 6;
        beginScroll(c, x, ly, w, y + h - 6);
        drawerScroll = Math.min(drawerScroll, Math.max(0, Friends.ALL.size() * 34 + 6 - (dY2 - ly)));
        int cy = ly - (int) drawerScroll, start = cy;
        if (Friends.ALL.isEmpty()) {
            textScaled(c, "No friends yet", px + 4, cy + 4, TEXT_FAINT, 0.9f);
            cy += 16;
        }
        for (Friends.Friend f : List.copyOf(Friends.ALL)) {
            String n = f.name;
            card(c, px, cy, pw, 30, ROW_RADIUS, card, border);
            // Keep the initial visible while the head loads.
            if (!HeadCache.draw(c, n, px + 6, cy + 5, 20)) {
                rr(c, px + 6, cy + 5, 20, 20, 5, 0xFF393B3D);
                String ini = n.substring(0, 1).toUpperCase(Locale.ROOT);
                text(c, ini, px + 6 + (20 - tw(ini)) / 2, cy + 11, TEXT);
            }
            int rx = px + pw - 24, sx = rx - SWITCH_W - 7, nx = px + 33, nw = sx - nx - 5;
            boolean spared = f.on && Friends.USE.on();
            if (focus == f) field(c, f, nx - 4, cy + 5, nw + 4, 20, 5, 5, f.alias, "Nickname");
            else {
                boolean named = !f.alias.isEmpty(), hot = hover(nx, cy, nw, 30);
                text(c, trim(named ? f.alias : n, nw), nx, cy + 6, spared ? TEXT : TEXT_DIM);
                textScaled(c, trim(hot ? "Click to set nickname" : named ? n : "No nickname", (int) (nw / 0.8f)), nx, cy + 18, hot ? TEXT_SOFT : TEXT_FAINT, 0.8f);
                hit(nx, cy, nw, 30, () -> startEdit(f));
            }
            toggleSwitch(c, sx, cy + 11, f, f.on);
            hit(sx - 3, cy + 5, SWITCH_W + 6, 20, () -> { clickSound(); f.on = !f.on; ConfigManager.save(); });
            boolean hov = hover(rx, cy + 6, 18, 18);
            card(c, rx, cy + 6, 18, 18, 5, hov ? cardHover : card, border);
            text(c, "x", rx + 6, cy + 11, hov ? 0xFFFFFFFF : TEXT_DIM);
            hit(rx, cy + 6, 18, 18, () -> { cancelEdit(); Friends.removeAndSave(n); status = ""; });
            cy += 34;
        }
        endScroll(c, x, w, cy - start + 6);
    }

    private void submitFriend() {
        String error = Friends.addAndSave(friendInput);
        status = error == null ? "" : error;
        if (error == null) {
            friendInput = "";
            drawerScroll = drawerMax + 34;
        }
    }

    // ---- setting rows

    int description(GuiGraphicsExtractor c, String message, int x, int y, int w) {
        float scale = 0.84f;
        while (!message.isEmpty()) {
            int end = message.length();
            while (tws(message.substring(0, end), scale) > w && end > 0) {
                int space = message.lastIndexOf(' ', end - 1);
                end = space > 0 ? space : message.offsetByCodePoints(end, -1);
            }
            if (end == 0) break;
            textScaled(c, message.substring(0, end), x, y, TEXT_DIM, scale);
            y += 10;
            message = message.substring(end).stripLeading();
        }
        return y;
    }

    int rowToggle(GuiGraphicsExtractor c, int x, int y, int w, String label, Object key, boolean on, Runnable click) {
        boolean hot = hover(x, y, w, 22);
        float over = highlight(key, hot);
        if (over > 0) rr(c, x - 4, y, w + 8, 21, 5, Colors.alpha(TEXT, Math.round((hot && pressed ? 34 : 17) * over)));
        text(c, trim(label, w - 28), x, y + 6, hot || on ? TEXT : TEXT_SOFT);
        toggleSwitch(c, x + w - SWITCH_W, y + 6, key, on);
        hit(x, y, w, 22, () -> { clickSound(); click.run(); });
        return y + 22;
    }

    int rowBind(GuiGraphicsExtractor c, int x, int y, int w, String label, KeybindSetting k) {
        boolean binding = listening == k;
        String v = binding ? "Press a key..." : k.get() < 0 ? "None" : trim(k.keyName(), w - tw(label) - 12);
        boolean hot = hover(x, y, w, 22);
        float over = highlight(k, hot || binding);
        if (over > 0) rr(c, x - 4, y, w + 8, 21, 5, Colors.alpha(TEXT, Math.round((binding ? 36 : 17) * over)));
        text(c, trim(label, w - tw(v) - 8), x, y + 6, TEXT_SOFT);
        text(c, v, x + w - tw(v), y + 6, binding || hot ? TEXT : TEXT_DIM);
        hit(x, y, w, 22, () -> listening = k, () -> bindTo(k, -1), null);
        return y + 22;
    }

    private void bindTo(KeybindSetting k, int key) {
        k.set(key);
        listening = null;
        ConfigManager.save();
    }

    int drawSettingRows(GuiGraphicsExtractor c, int x, int y, int w, List<Setting<?>> list) {
        boolean show = page == null;
        for (Setting<?> s : list) {
            if (s instanceof HeaderSetting hs) {
                if (page != null) show = hs == page;
                else if (hs.isVisible()) {
                    textScaled(c, hs.name, x + 1, y + 6, TEXT_FAINT, 0.9f);
                    y += 18;
                }
                continue;
            }
            if (!show || !s.isVisible()) continue;
            int top = y;
            if (s instanceof BoolSetting bs) {
                y = rowToggle(c, x, y, w, bs.displayName, bs, bs.on(), bs::toggle);
            } else if (s instanceof NumberSetting ns) {
                y = rowSlider(c, x, y, w, ns);
            } else if (s instanceof RangeSetting rs) {
                y = rowRange(c, x, y, w, rs);
            } else if (s instanceof ModeSetting ms) {
                y = rowMode(c, x, y, w, ms);
            } else if (s instanceof KeybindSetting ks) {
                y = rowBind(c, x, y, w, ks.displayName, ks);
            } else if (s instanceof TextSetting ts) {
                y = rowText(c, x, y, w, ts);
            } else if (s instanceof ItemListSetting items) {
                actionButton(c, x, y + 2, w, 20, items.name + "  ·  " + items.get().size() + " selected",
                    () -> Minecraft.getInstance().gui.setScreen(new ItemPickerScreen(this, items)));
                y += 26;
            } else if (s instanceof ColorSetting cs) {
                y = rowColor(c, x, y, w, cs);
            }
            if (GuiSettings.SHOW_DESC.on() && !s.description.isEmpty() && hover(x, top, w, y - top)) hint = s.description;
        }
        return y;
    }

    private static final int OPTION_H = 20;

    int menuAccent() {
        int color = accent();
        return Colors.lerp(color, TEXT, 0.46f);
    }

    int rowMode(GuiGraphicsExtractor c, int x, int y, int w, ModeSetting ms) {
        int bw = Math.clamp(w - tw(ms.displayName) - 8, 76, 94), left = x + w - bw;
        boolean open = dropdown == ms, hot = hover(x, y, w, 24);
        int tint = menuAccent();
        text(c, trim(ms.displayName, w - bw - 6), x, y + 7, hot || open ? TEXT : TEXT_SOFT);
        float over = highlight(ms, hot || open);
        card(c, left, y + 2, bw, 20, 6, Colors.lerp(combo, comboHot, over),
            open ? tint : Colors.lerp(comboEdge, 0xFF828386, over));
        text(c, trim(ms.get(), bw - 24), left + 7, y + 7, hot || open ? TEXT : TEXT_SOFT);
        Icons.draw(c, open ? Icons.UP : Icons.DOWN, x + w - 15, y + 7, open ? tint : hot ? TEXT : TEXT_DIM);
        hit(x, y, w, 24, () -> { dropdown = ms; menuCursor = -1; });
        if (open && y < clipY2 && y + 24 > clipY1) {
            menuX = left;
            menuW = bw;
            int height = ms.modes.length * OPTION_H + 6;
            menuY = y + 26 + height <= dY2 ? y + 26 : y - height - 2;
        }
        return y + 24;
    }

    private int optionAt(double x, double y) {
        if (x < menuX || x >= menuX + menuW || y < menuY + 3) return -1;
        int i = (int) (y - menuY - 3) / OPTION_H;
        return i < dropdown.modes.length ? i : -1;
    }

    private void drawDropdown(GuiGraphicsExtractor c) {
        int h = dropdown.modes.length * OPTION_H + 6, tint = menuAccent();
        int hot = menuCursor >= 0 ? menuCursor : optionAt(mouseX, mouseY);
        rr(c, menuX - 3, menuY, menuW + 6, h + 6, 9, 0x4D000000);
        rr(c, menuX - 1, menuY, menuW + 2, h + 3, 7, 0x88000000);
        card(c, menuX, menuY, menuW, h, 6, list, Colors.lerp(list, tint, 0.4f));
        for (int i = 0; i < dropdown.modes.length; i++) {
            int y = menuY + 3 + i * OPTION_H;
            String value = dropdown.modes[i];
            boolean checked = dropdown.is(value);
            if (hot == i || checked) rr(c, menuX + 3, y, menuW - 6, OPTION_H, 3, Colors.alpha(tint, hot == i ? 51 : 26));
            if (checked) {
                rr(c, menuX + 7, y + 5, 10, 10, 2, tint);
                UiAtlas.sprite(c, Icons.CHECK.ordinal(), menuX + 7, y + 5, 10, 0xFF08090A);
            }
            text(c, trim(value, menuW - 29), menuX + 22, y + 5, hot == i || checked ? TEXT : TEXT_SOFT);
        }
    }

    private void closeDropdown(int choice) {
        if (choice >= 0 && choice != dropdown.index()) {
            dropdown.set(dropdown.modes[choice]);
            ConfigManager.save();
        }
        dropdown = null;
    }

    void sliderValue(GuiGraphicsExtractor c, int x, int y, int w, String name, String value, Setting<?> key) {
        int bw = Math.max(key instanceof RangeSetting ? 76 : 48, tw(value) + 12);
        text(c, trim(name, w - bw - 6), x, y + 4, TEXT_SOFT);
        field(c, key, x + w - bw, y, bw, 15, 6, 4, value, "");
    }

    void applyChannel(NumberSetting number) {
        if (palette == null) return;
        int index = channels.indexOf(number);
        if (index == 4) palette.rainbowSpeed = number.dbl();
        else if (index >= 0) {
            palette.setChannel(index, number.intValue());
            if (index != 3) palette.rainbow = false;
        }
    }

    int rowSlider(GuiGraphicsExtractor c, int x, int y, int w, NumberSetting number) {
        sliderValue(c, x, y, w, number.displayName, number.display(), number);
        int ty = y + 20;
        int knob = x + (int) Math.round((w - 6) * Math.clamp(number.progress(), 0, 1));
        rr(c, x, ty, w, 2, 1, track);
        rr(c, x, ty, knob - x + 3, 2, 1, accent());
        float over = highlight(number, hover(x, y + 15, w, 12));
        if (over > 0) rr(c, knob - 3, ty - 5, 12, 12, 6, Colors.alpha(accent(), Math.round(over * 55)));
        rr(c, knob, ty - 2, 6, 6, 3, accent());
        hit(x, y + 15, w, 12, () -> {}, null, mx -> {
            number.setProgress((mx - x - 3) / (w - 6));
            applyChannel(number);
        });
        return y + 29;
    }

    int rowRange(GuiGraphicsExtractor c, int x, int y, int w, RangeSetting rs) {
        sliderValue(c, x, y, w, rs.displayName, rs.display(), rs);
        int ty = y + 20;
        int low = x + (int) Math.round((w - 6) * rs.progress(rs.get().low()));
        int high = x + (int) Math.round((w - 6) * rs.progress(rs.get().high()));
        rr(c, x, ty, w, 2, 1, track);
        rr(c, low + 3, ty, Math.max(2, high - low), 2, 1, accent());
        float over = highlight(rs, hover(x, y + 15, w, 12));
        int nearest = mouseX < (low + high) / 2 + 3 ? low : high;
        if (over > 0) rr(c, nearest - 3, ty - 5, 12, 12, 6, Colors.alpha(accent(), Math.round(over * 55)));
        rr(c, low, ty - 2, 6, 6, 3, accent());
        rr(c, high, ty - 2, 6, 6, 3, accent());
        hit(x, y + 15, w, 12, () -> {}, null, mx -> {
            int v = rs.at(Math.clamp((mx - x - 3) / (w - 6), 0.0, 1.0));
            if (dragAnchor == null) dragAnchor = rs.farEnd(v);
            rs.setEnds(v, dragAnchor);
        });
        return y + 29;
    }

    int rowText(GuiGraphicsExtractor c, int x, int y, int w, TextSetting ts) {
        text(c, ts.displayName, x, y + 3, TEXT_SOFT);
        if (focus == ts) {
            String length = edit.value().length() + " / " + ts.maxLength;
            textScaled(c, length, x + w - tws(length, 0.78f), y + 4, TEXT_DIM, 0.78f);
        }
        field(c, ts, x, y + 14, w, 20, 7, 22, ts.get(), ts.description);
        if (!(focus == ts ? edit.value() : ts.get()).isEmpty()) clearButton(c, x + w - 19, y + 16, ts);
        return y + 38;
    }

    private static final int[] PRESETS = {
        0xFFFF4D4D, 0xFFFF9F1C, 0xFFFFD93D, 0xFF4DFF88, 0xFF35E0E0, 0xFF4D9DFF, 0xFFA066FF, 0xFFFF66D9, 0xFFFFFFFF, 0xFF8A8D94
    };

    int rowColor(GuiGraphicsExtractor c, int x, int y, int w, ColorSetting cs) {
        boolean hot = hover(x, y, w, 22);
        text(c, trim(cs.name, w - 102), x, y + 7, hot ? TEXT : TEXT_SOFT);
        hit(x, y, w, 22, () -> { palette = cs; resetUntil = 0; });
        field(c, cs, x + w - 96, y + 2, 64, 18, 6, 3, cs.hex(), "#RRGGBB");
        card(c, x + w - 28, y + 3, 28, 16, 5, 0xFF000000 | cs.rgb(), hot ? TEXT : 0x55FFFFFF);
        if (cs.a < 255) rr(c, x + w - 26, y + 17, Math.round(24 * cs.a / 255f), 2, 1, TEXT);
        return y + 23;
    }

    /** Fixed-size replacement for the settings pane. The originating page keeps its scroll position. */
    private void drawPalette(GuiGraphicsExtractor c, int x, int y, int w, int h, ColorSetting cs) {
        int top = drawerFrame(c, x, y, w, h, cs.name, "Color editor", cs::reset);
        int px = x + 12, pw = w - 24;
        actionButton(c, px, top, 45, 20, "< Back", () -> { palette = null; resetUntil = 0; });
        field(c, cs, px + 51, top, pw - 96, 20, 7, 5, cs.hexA(), "#RRGGBBAA");
        card(c, px + pw - 40, top, 40, 20, 5, 0xFF000000 | cs.rgb(), borderSelected);
        int cy = top + 29;
        for (int i = 0; i < PRESETS.length; i++) {
            int left = px + i * (pw + 3) / PRESETS.length;
            int sw = px + (i + 1) * (pw + 3) / PRESETS.length - 3 - left;
            int col = PRESETS[i];
            card(c, left, cy, sw, 15, 4, col, hover(left, cy, sw, 15) ? TEXT : 0x44FFFFFF);
            hit(left, cy, sw, 15, () -> { cs.setArgb(Colors.alpha(col, cs.a)); cs.rainbow = false; });
        }
        cy += 23;
        for (int i = 0; i < channels.size(); i++) {
            NumberSetting channel = channels.get(i);
            if (i == 4) cy = rowToggle(c, px, cy, pw, "Rainbow", cs, cs.rainbow, () -> cs.rainbow = !cs.rainbow);
            channel.set(i == 4 ? cs.rainbowSpeed : cs.channel(i));
            cy = rowSlider(c, px, cy, pw, channel);
        }
    }

    void field(GuiGraphicsExtractor c, Object key, int x, int y, int w, int h, int left, int right,
                       String value, String hint) {
        if (y + h <= clipY1 || y >= clipY2) return;
        boolean active = key == focus, hot = hover(x, y, w, h);
        boolean numeric = key instanceof NumberSetting || key instanceof RangeSetting;
        float over = numeric ? 0 : highlight(key, hot || active);
        int edge = active ? invalid ? 0xFFF3838F : 0xCFFFFFFF : Colors.lerp(0x21FFFFFF, 0x56FFFFFF, over);
        int radius = key instanceof Field ? h / 2 : 6;
        if (active || !numeric) card(c, x, y, w, h, radius, active ? input : Colors.lerp(inputIdle, inputHot, over), edge);
        else if (hot) rr(c, x, y, w, h, 4, 0x1BFFFFFF);
        int tx = x + left, ty = y + (h - 8) / 2, space = w - left - right;
        if (active) edit.draw(c, font, tx, ty, space, hint, TEXT);
        else if (numeric) text(c, value, x + w - tw(value), ty, hot ? TEXT : TEXT_DIM);
        else text(c, trim(value.isEmpty() ? hint : value, space), tx, ty, value.isEmpty() ? TEXT_DIM : TEXT);
        hits.add(new Hit(x, Math.max(y, clipY1), x + w, Math.min(y + h, clipY2), null, null, null, key, tx));
    }

    void clearButton(GuiGraphicsExtractor c, int x, int y, Object key) {
        if (hover(x, y, 16, 16)) rr(c, x, y, 16, 16, 5, 0x23FFFFFF);
        text(c, "×", x + 4, y + 4, TEXT_DIM);
        hit(x, y, 16, 16, () -> clearField(key));
    }

    private void clearField(Object key) {
        startEdit(key);
        edit.input.selectAll();
        edit.input.insertText("");
        edited();
    }

    private void startEdit(Object key) {
        if (focus == key) return;
        finishEdit(false);
        focus = key;
        invalid = false;
        edit = switch (key) {
            case Field f when f == Field.SEARCH -> new MenuEdit(search, 64, s -> true);
            case Field f when f == Field.PROFILE -> new MenuEdit(profileInput, 32, s -> s.matches("[A-Za-z0-9 _.-]*"));
            case Field f -> new MenuEdit(friendInput, 16, s -> s.matches("[A-Za-z0-9_]*"));
            case Friends.Friend f -> new MenuEdit(f.alias, Friends.MAX_ALIAS, s -> s.indexOf('\u00A7') < 0);
            case NumberSetting n -> new MenuEdit(n.digits(), 14, s -> s.matches("[-0-9.,]*"));
            case RangeSetting r -> new MenuEdit(r.get().low() + "-" + r.get().high(), 19, s -> s.matches("[0-9-]*"));
            case ColorSetting cs -> new MenuEdit(palette == cs ? cs.hexA() : cs.hex(), 9, s -> s.matches("#?[A-Fa-f0-9]{0,8}"));
            case TextSetting t -> new MenuEdit(t.get(), t.maxLength, s -> true);
            default -> throw new IllegalArgumentException("Unsupported field");
        };
    }

    private void edited() {
        invalid = false;
        if (focus == Field.SEARCH) filter(edit.value());
        if (focus == Field.FRIEND) { friendInput = edit.value(); status = ""; }
        if (focus == Field.PROFILE) { profileInput = edit.value(); status = armed = ""; }
    }

    /** Enter keeps an invalid draft visible. Clicking away leaves the last valid setting intact. */
    boolean finishEdit(boolean keepInvalid) {
        if (focus == null) return true;
        String value = edit.value().strip();
        boolean valid = switch (focus) {
            case NumberSetting n -> {
                if (!n.parse(value)) yield false;
                applyChannel(n);
                yield true;
            }
            case RangeSetting r -> r.parse(value);
            case ColorSetting cs -> {
                if (value.equals(palette == cs ? cs.hexA() : cs.hex())) yield true;
                if (!cs.setHex(value)) yield false;
                cs.rainbow = false;
                yield true;
            }
            case TextSetting t -> { t.set(value); yield true; }
            case Friends.Friend f -> { Friends.aliasAndSave(f, value); yield true; }
            default -> true;
        };
        if (!valid && keepInvalid) { invalid = true; return false; }
        if (valid && focus instanceof Setting<?>) ConfigManager.save();
        cancelEdit();
        return true;
    }

    private void cancelEdit() {
        focus = null;
        edit = null;
        invalid = false;
        activeDrag = null;
    }

    private void nextField(int step) {
        int current = step > 0 ? -1 : 0;
        if (focus != null) {
            for (int i = 0; i < hits.size(); i++) if (hits.get(i).field == focus) current = i;
        }
        if (!finishEdit(true)) return;
        for (int i = 1; i <= hits.size(); i++) {
            Hit hit = hits.get(Math.floorMod(current + step * i, hits.size()));
            if (hit.field == null) continue;
            startEdit(hit.field);
            edit.input.selectAll();
            break;
        }
    }

    // ------------------------------------------------------------------ input

    void clickSound() {
        float volume = GuiSettings.CLICK_SOUND.flt() / 100;
        if (volume > 0) minecraft.getSoundManager().play(SimpleSoundInstance.forUI(CLICK, 1, volume));
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent click, boolean doubled) {
        double mx = click.x() / uiScale, my = click.y() / uiScale;
        int button = click.button();
        if (dropdown != null) {
            closeDropdown(button == GLFW.GLFW_MOUSE_BUTTON_LEFT ? optionAt(mx, my) : -1);
            return true;
        }
        if (listening != null) {
            // left and right click stay free for the game; here they cancel, and a right click also clears
            if (button != GLFW.GLFW_MOUSE_BUTTON_LEFT) bindTo(listening, button == GLFW.GLFW_MOUSE_BUTTON_RIGHT ? -1 : button);
            listening = null;
            return true;
        }
        mouseX = (int) mx; mouseY = (int) my;
        pressed = button == GLFW.GLFW_MOUSE_BUTTON_LEFT;
        for (int i = hits.size() - 1; i >= 0; i--) {
            Hit h = hits.get(i);
            if (!h.contains(mx, my)) continue;
            if (h.field != null) {
                if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
                    boolean fresh = focus != h.field;
                    startEdit(h.field);
                    if (doubled || fresh && (h.field instanceof NumberSetting || h.field instanceof RangeSetting || h.field instanceof ColorSetting))
                        edit.input.selectAll();
                    else edit.point(font, mx - h.textX, !fresh && click.hasShiftDown());
                    activeDrag = h;
                } else if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT && (h.field instanceof TextSetting || h.field instanceof Field)) {
                    clearField(h.field);
                }
                return true;
            }
            finishEdit(false);
            if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
                h.click.run();
                if (h.drag != null) { activeDrag = h; h.drag.accept(mx); }
            } else if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT && h.rightClick != null) h.rightClick.run();
            return true;
        }
        finishEdit(false);
        return super.mouseClicked(click, doubled);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent click, double dx, double dy) {
        if (rotating != null) {
            rotating.rotatePreview(click, dx / uiScale, dy / uiScale);
            return true;
        }
        if (activeDrag == null) return super.mouseDragged(click, dx, dy);
        double mx = click.x() / uiScale;
        mouseY = (int) (click.y() / uiScale);
        if (activeDrag.field != null) edit.point(font, mx - activeDrag.textX, true);
        else activeDrag.drag.accept(mx);
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent click) {
        pressed = false;
        if (rotating != null) { rotating = null; return true; }
        if (activeDrag == null) return super.mouseReleased(click);
        if (activeDrag.drag != null && !scrolling) ConfigManager.save();
        activeDrag = null;
        scrolling = false;
        dragAnchor = null;
        return true;
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double hAmount, double vAmount) {
        if (dropdown != null) { dropdown = null; return true; }
        mx /= uiScale; my /= uiScale;
        if (activeDrag != null || rotating != null) return true;
        double delta = -vAmount * 22;
        if (mx >= dX1 && mx < dX2) {
            if (palette == null && drawer == Drawer.MODULE && selected instanceof Disguise d
                    && capePage >= 0 && my >= dY1 + 82 && my <= dY2) {
                int pages = Math.ceilDiv(d.cape.modes.length - 1, CAPES_PER_PAGE);
                capePage = Math.clamp(capePage - (int) Math.signum(vAmount), 0, pages - 1);
            } else if (palette == null && my >= dY1 && my <= dY2 && drawerMax > 0) {
                if (focus instanceof Setting<?>) finishEdit(false);
                drawerScroll = Math.clamp(drawerScroll + delta, 0, drawerMax);
            }
        } else if (mx >= listX && mx < dX1 && my >= listY && my <= listBottom)
            listScroll = Math.clamp(listScroll + delta, 0, listMax);
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent input) {
        int key = input.key();
        if (listening != null) {
            if (key == GLFW.GLFW_KEY_ESCAPE || key == GLFW.GLFW_KEY_BACKSPACE || key == GLFW.GLFW_KEY_DELETE) bindTo(listening, -1);
            else if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) listening = null;
            else if (key > GLFW.GLFW_MOUSE_BUTTON_LAST) bindTo(listening, key);
            return true;
        }
        if (key == GLFW.GLFW_KEY_F && input.hasControlDown()) {
            dropdown = null;
            startEdit(Field.SEARCH);
            edit.input.selectAll();
            return true;
        }
        if (key == GLFW.GLFW_KEY_TAB) {
            dropdown = null;
            nextField(input.hasShiftDown() ? -1 : 1);
            return true;
        }
        if (dropdown != null) {
            if (key == GLFW.GLFW_KEY_UP || key == GLFW.GLFW_KEY_DOWN) {
                int current = menuCursor < 0 ? dropdown.index() : menuCursor;
                menuCursor = Math.floorMod(current + (key == GLFW.GLFW_KEY_UP ? -1 : 1), dropdown.modes.length);
            } else if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER || key == GLFW.GLFW_KEY_SPACE) {
                closeDropdown(menuCursor);
            } else if (key == GLFW.GLFW_KEY_ESCAPE) dropdown = null;
            return true;
        }
        // The search has the focus from the start, so the keys that close the menu must not need a second press.
        boolean unused = focus == Field.SEARCH && search.isEmpty() && palette == null
            && (key == GLFW.GLFW_KEY_ESCAPE || PitufosClient.openGuiKey.matches(input) && GLFW.glfwGetKeyName(key, 0) == null);
        if (focus != null && !unused) {
            if (key == GLFW.GLFW_KEY_ESCAPE) {
                if (focus == Field.SEARCH) filter("");
                cancelEdit();
            } else if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
                Object target = focus;
                if (!finishEdit(true)) return true;
                if (target == Field.FRIEND) {
                    submitFriend();
                    startEdit(Field.FRIEND);
                } else if (target == Field.PROFILE) {
                    submitProfile();
                } else if (target == Field.SEARCH && !search.isBlank() && !results.isEmpty()) {
                    selectModule(results.getFirst());
                    listScroll = 0;
                }
            } else {
                String old = edit.value();
                edit.input.keyPressed(input);
                if (!old.equals(edit.value())) edited();
            }
            return true;
        }
        if (key == GLFW.GLFW_KEY_ESCAPE && palette != null) { palette = null; resetUntil = 0; return true; }
        if (key == GLFW.GLFW_KEY_ESCAPE && !search.isEmpty()) { filter(""); return true; }
        if (key == GLFW.GLFW_KEY_ESCAPE || PitufosClient.openGuiKey.matches(input)) { onClose(); return true; }
        return super.keyPressed(input);
    }

    @Override
    public boolean charTyped(CharacterEvent input) {
        if (edit == null) return super.charTyped(input);
        String old = edit.value();
        edit.input.charTyped(input);
        if (!old.equals(edit.value())) edited();
        return true;
    }
}
