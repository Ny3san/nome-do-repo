package dev.pitufos.client.config;

import dev.pitufos.client.setting.*;
import java.util.List;
import net.minecraft.client.Minecraft;

/** Settings of the ClickGUI itself (shown in the "Client settings" drawer). */
public final class GuiSettings {
    public static final NumberSetting TRANSLUCENCY = new NumberSetting("Translucency", 97, 30, 100, 1).suffix("%");
    public static final NumberSetting DIM = new NumberSetting("Background Dim", 90, 0, 90, 1).suffix("%");
    public static final BoolSetting FOG = new BoolSetting("Fog", false);
    public static final BoolSetting PARTICLES = new BoolSetting("Particles", true);
    public static final BoolSetting REDUCE_MOTION = new BoolSetting("Reduce Motion", false)
        .desc("Keep the menu still. Also follows Minecraft's Screen Effects at zero.");
    public static final BoolSetting SHOW_PERF = new BoolSetting("Show FPS / VSync", true);
    public static final BoolSetting SHOW_DESC = new BoolSetting("Show Descriptions", true);
    public static final NumberSetting CLICK_SOUND = new NumberSetting("Click Sound", 50, 0, 100, 5).suffix("%")
        .desc("Volume of the on/off switches in this menu. 0 is silent.");
    public static final ColorSetting ACCENT = new ColorSetting("Accent Color", "#FFFFFF");

    public static final List<Setting<?>> ALL = List.of(TRANSLUCENCY, DIM, FOG, PARTICLES, REDUCE_MOTION, SHOW_PERF, SHOW_DESC, CLICK_SOUND, ACCENT);

    /** Which of the two menus opens. Not in ALL: loading or resetting a config must not swap the interface. */
    public static final BoolSetting V2 = new BoolSetting("Pitufos v2", false);

    public static boolean reducedMotion() {
        return REDUCE_MOTION.on() || Minecraft.getInstance().options.screenEffectScale().get() == 0;
    }

    private GuiSettings() {}
}
