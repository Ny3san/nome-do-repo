package dev.pitufos.client.config;

import dev.pitufos.client.setting.*;
import java.util.List;

/** Settings of the ClickGUI itself (shown in the "Client settings" drawer). */
public final class GuiSettings {
    public static final NumberSetting TRANSLUCENCY = new NumberSetting("Translucency", 97, 30, 100, 1).suffix("%");
    public static final NumberSetting DIM = new NumberSetting("Background Dim", 90, 0, 90, 1).suffix("%");
    public static final BoolSetting FOG = new BoolSetting("Fog", false);
    public static final BoolSetting PARTICLES = new BoolSetting("Particles", false);
    public static final BoolSetting SHOW_PERF = new BoolSetting("Show FPS / VSync", true);
    public static final BoolSetting SHOW_DESC = new BoolSetting("Show Descriptions", true);
    public static final ColorSetting ACCENT = new ColorSetting("Accent Color", "#FFFFFF");

    public static final List<Setting<?>> ALL = List.of(TRANSLUCENCY, DIM, FOG, PARTICLES, SHOW_PERF, SHOW_DESC, ACCENT);

    private GuiSettings() {}
}
