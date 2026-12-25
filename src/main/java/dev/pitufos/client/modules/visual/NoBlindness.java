package dev.pitufos.client.modules.visual;

import dev.pitufos.client.module.Category;
import dev.pitufos.client.module.Module;
import dev.pitufos.client.setting.BoolSetting;

/** Read by the fog, camera and HUD mixins. The status effects themselves stay on the player. */
public final class NoBlindness extends Module {
    private static NoBlindness instance;

    private final BoolSetting blindness = add(new BoolSetting("NoBlindness", true).desc("Removes the blindness fog and darkness."));
    private final BoolSetting nausea = add(new BoolSetting("NoNausea", true).desc("Removes the nausea and portal wobble and overlay."));

    public NoBlindness() {
        super("No Blindness / No Nausea", "Removes the screen effects of blindness, nausea and portals", Category.VISUAL, "Screen");
        instance = this;
    }

    public static boolean blindness() { return instance != null && instance.isEnabled() && instance.blindness.on(); }
    public static boolean nausea() { return instance != null && instance.isEnabled() && instance.nausea.on(); }
}
