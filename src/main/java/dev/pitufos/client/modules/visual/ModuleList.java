package dev.pitufos.client.modules.visual;

import dev.pitufos.client.PitufosClient;
import dev.pitufos.client.config.GuiSettings;
import dev.pitufos.client.gui.Icons;
import dev.pitufos.client.gui.UiAtlas;
import dev.pitufos.client.module.Category;
import dev.pitufos.client.module.Module;
import dev.pitufos.client.setting.BoolSetting;
import dev.pitufos.client.setting.ModeSetting;
import dev.pitufos.client.setting.Setting;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;

/** Lists the active modules in a corner of the screen, longest line first. */
public final class ModuleList extends Module {
    private static final int MARGIN = 4, ROW = 11, HEADER = 16, LOGO = 12, GAP = 3;
    private static final int TEXT = 0xFFFFFFFF, MODE = 0xFFB0B2B6, SHADOW = 0xB0000000;
    private static final float TITLE = 1.2f;
    /** Height of one vanilla row of effect icons in the top right corner. */
    private static final int EFFECTS = 26;

    private final ModeSetting side = add(new ModeSetting("Side", "Left", "Left", "Right").desc("Corner of the screen. On the right it can reach the scoreboard."));
    private final BoolSetting modes = add(new BoolSetting("Show Modes", true).desc("Shows each module's mode next to its name."));

    private record Line(String name, String mode, int nameWidth, int width) {}
    /** Rebuilt by the first frame after a tick; null until then. */
    private List<Line> lines;
    private int top;

    public ModuleList() {
        super("Module List", "Shows your active modules on the screen.", Category.VISUAL, "Screen");
        HudElementRegistry.attachElementAfter(VanillaHudElements.CROSSHAIR,
            Identifier.fromNamespaceAndPath(PitufosClient.MOD_ID, "module_list"), (gui, delta) -> draw(gui));
    }

    @Override public void onDisable() {
        lines = null;
        UiAtlas.releaseWorld(this);
    }

    @Override public void onTick() {
        lines = null;
        top = MARGIN;
        if (mc.player == null || side.is("Left")) return;
        boolean good = false, bad = false;
        for (var effect : mc.player.getActiveEffects()) {
            if (!effect.showIcon()) continue;
            if (effect.getEffect().value().isBeneficial()) good = true; else bad = true;
        }
        // Vanilla keeps the first row for good effects, even when only bad ones are shown.
        if (bad) top += 2 * EFFECTS; else if (good) top += EFFECTS;
    }

    private void draw(GuiGraphicsExtractor gui) {
        if (!isEnabled() || mc.player == null) return;
        UiAtlas.prepareWorld(this);
        if (lines == null) lines = build();
        boolean right = side.is("Right");
        int edge = gui.guiWidth() - MARGIN, accent = GuiSettings.ACCENT.argb() | 0xFF000000;
        int x = right ? edge - LOGO - GAP - UiAtlas.width(PitufosClient.NAME, TITLE) : MARGIN, y = top;
        UiAtlas.sprite(gui, Icons.LOGO.ordinal(), x, y - 1, LOGO, accent);
        text(gui, PitufosClient.NAME, x + LOGO + GAP, y, accent, TITLE);
        y += HEADER;
        for (int i = 0; i < lines.size(); i++, y += ROW) {
            Line line = lines.get(i);
            x = right ? edge - line.width : MARGIN;
            text(gui, line.name, x, y, TEXT, 1);
            if (!line.mode.isEmpty()) text(gui, line.mode, x + line.nameWidth + GAP, y, MODE, 1);
        }
    }

    private static void text(GuiGraphicsExtractor gui, String text, int x, int y, int color, float scale) {
        UiAtlas.text(gui, text, x + 1, y + 1, SHADOW, scale);
        UiAtlas.text(gui, text, x, y, color, scale);
    }

    private List<Line> build() {
        List<Line> out = new ArrayList<>();
        for (Module m : PitufosClient.modules().all()) {
            if (!m.isEnabled() || m == this) continue;
            String mode = modes.on() ? mode(m) : "";
            int name = UiAtlas.width(m.displayName, 1);
            out.add(new Line(m.displayName, mode, name, mode.isEmpty() ? name : name + GAP + UiAtlas.width(mode, 1)));
        }
        out.sort(Comparator.comparingInt(Line::width).reversed());
        return out;
    }

    private static String mode(Module m) {
        for (Setting<?> s : m.settings) if (s instanceof ModeSetting mode && mode.name.equals("Mode")) return mode.get();
        return "";
    }
}
