package dev.pitufos.client.modules.movement;

import dev.pitufos.client.module.Category;
import dev.pitufos.client.module.Module;
import dev.pitufos.client.setting.BoolSetting;
import dev.pitufos.client.setting.KeybindSetting;
import dev.pitufos.client.setting.ModeSetting;
import net.minecraft.world.entity.player.Input;

/** Holds the sprint key for you. Vanilla still decides when sprinting is possible (hunger, sneaking, item use, water). */
public final class ToggleSprint extends Module {
    private static ToggleSprint instance;

    private final ModeSetting mode = add(new ModeSetting("Mode", "Auto", "Auto", "Toggle", "Vanilla"));
    private final BoolSetting onlyForward = add(new BoolSetting("OnlyForward", true).desc("Lets go of sprint when you are not walking forward."));
    private final BoolSetting notInvisible = add(new BoolSetting("Not While Invisible", false)
        .desc("Lets go of sprint while you are invisible, so its particles do not show you."));
    private final KeybindSetting force = add(new KeybindSetting("Force Toggle", -1, this, this::flip));

    private boolean sprinting;

    private void flip() {
        if (!isEnabled() || !mode.is("Toggle")) return;
        sprinting = !sprinting;
        if (!sprinting && mc.player != null) mc.player.setSprinting(false);
    }

    public ToggleSprint() {
        super("Toggle Sprint", "Sprint automatically or tap the sprint key to toggle.", Category.MOVEMENT, "Ground");
        instance = this;
        onlyForward.visibleWhen(() -> !mode.is("Vanilla"));
        notInvisible.visibleWhen(() -> !mode.is("Vanilla"));
        force.visibleWhen(() -> mode.is("Toggle"));
    }

    @Override public void onEnable() {
        // Discard presses from before the module was enabled.
        if (mc.options != null) while (mc.options.keySprint.consumeClick()) {}
    }

    @Override public void onDisable() {
        if ((mode.is("Auto") || sprinting) && mc.player != null) mc.player.setSprinting(false);
        sprinting = false;
    }

    /** Called with the keys vanilla just read. */
    public static Input apply(Input keys) {
        ToggleSprint m = instance;
        if (m == null || !m.isEnabled()) return keys;
        // A tap can start and end between ticks. The queued press works with both vanilla key modes.
        boolean playing = mc.gui.screen() == null;
        while (mc.options.keySprint.consumeClick()) if (playing) m.flip();
        if (!m.mode.is("Toggle")) m.sprinting = false;
        if (!playing || m.mode.is("Vanilla")) return keys;
        boolean hidden = m.notInvisible.on() && mc.player != null && mc.player.isInvisible();
        return withSprint(keys, (m.mode.is("Auto") || m.sprinting) && !hidden, m.onlyForward.on());
    }

    static Input withSprint(Input keys, boolean active, boolean onlyForward) {
        boolean sprint = active && (!onlyForward || keys.forward() && !keys.backward());
        return sprint == keys.sprint() ? keys : new Input(keys.forward(), keys.backward(), keys.left(), keys.right(), keys.jump(), keys.shift(), sprint);
    }
}
