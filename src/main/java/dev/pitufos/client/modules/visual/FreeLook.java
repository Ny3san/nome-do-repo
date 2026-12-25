package dev.pitufos.client.modules.visual;

import dev.pitufos.client.memory.Layers;
import dev.pitufos.client.module.Category;
import dev.pitufos.client.module.Module;
import dev.pitufos.client.setting.BoolSetting;
import net.minecraft.client.CameraType;
import net.minecraft.client.player.LocalPlayer;

/** The mouse turns only the camera. The player keeps looking, walking and hitting the old way. */
public final class FreeLook extends Module {
    private static FreeLook active;

    private final BoolSetting thirdPerson = add(new BoolSetting("Third Person", true).desc("Shows you from behind meanwhile."));

    private LocalPlayer owner;
    /** View to go back to; null when it was not changed. */
    private CameraType before;
    private float yaw, pitch;

    public FreeLook() {
        super("FreeLook", "Look around without turning your player. Nothing changes for the server.", Category.VISUAL, "World");
        addBindMode("Hold");
        Layers.onRelease(Layers.Layer.WORLD, () -> setEnabled(false));
    }

    public static FreeLook active() {
        return active != null && active.owner == mc.player && mc.getCameraEntity() == mc.player && Freecam.active() == null ? active : null;
    }

    @Override public void onEnable() {
        owner = mc.player;
        if (owner == null) {
            setEnabled(false);
            return;
        }
        yaw = owner.getYRot();
        pitch = owner.getXRot();
        if (thirdPerson.on() && mc.options.getCameraType() != CameraType.THIRD_PERSON_BACK) {
            before = mc.options.getCameraType();
            mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
        }
        active = this;
    }

    @Override public void onDisable() {
        // F5 meanwhile was the player's choice.
        if (before != null && mc.options.getCameraType() == CameraType.THIRD_PERSON_BACK) mc.options.setCameraType(before);
        before = null;
        active = null;
        owner = null;
    }

    public void turn(double dx, double dy) {
        yaw += (float) dx * 0.15f;
        pitch = Math.clamp(pitch + (float) dy * 0.15f, -90f, 90f);
    }

    public float yaw() { return yaw; }
    public float pitch() { return pitch; }
}
