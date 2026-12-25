package dev.pitufos.client.modules.visual;

import dev.pitufos.client.memory.Layers;
import dev.pitufos.client.module.Category;
import dev.pitufos.client.module.Module;
import dev.pitufos.client.setting.BoolSetting;
import dev.pitufos.client.setting.NumberSetting;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.KeyboardInput;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;

public final class Freecam extends Module {
    private final NumberSetting speed = add(new NumberSetting("Speed", 1, 0.1, 5, 0.1).suffix("x"));
    private final NumberSetting boost = add(new NumberSetting("Sprint boost", 3, 1, 10, 0.5).suffix("x"));
    private final BoolSetting stopOnHit = add(new BoolSetting("Stop When Hit", true).desc("Returns to your body as soon as you take damage."));
    private static Freecam active;
    private LocalPlayer owner;
    private ClientInput original;
    private final ClientInput idle = new ClientInput();
    private KeyboardInput controls;
    private Vec3 previous, position;
    private float yaw, pitch;
    private int lastHurt;

    public Freecam() {
        super("Freecam", "Move the camera freely. Jump to rise, sneak to descend, sprint to boost.", Category.VISUAL, "World");
        addBindMode();
        Layers.onRelease(Layers.Layer.WORLD, () -> setEnabled(false));
        ClientTickEvents.START_CLIENT_TICK.register(client -> {
            if (active() != this || client.gui.screen() != null) return;
            suppress(client.options.keyAttack);
            suppress(client.options.keyUse);
            suppress(client.options.keyPickItem);
        });
    }

    private static void suppress(KeyMapping key) {
        while (key.consumeClick()) { }
        key.setDown(false);
    }

    public static Freecam active() {
        return active != null && active.owner == mc.player && mc.player.level() == mc.level ? active : null;
    }

    @Override public void onEnable() {
        if (mc.player == null || mc.level == null || mc.getCameraEntity() != mc.player) {
            setEnabled(false);
            return;
        }
        owner = mc.player;
        lastHurt = owner.hurtTime;
        original = owner.input;
        owner.input = idle;
        controls = new KeyboardInput(mc.options);
        previous = position = owner.getEyePosition();
        yaw = owner.getYRot();
        pitch = owner.getXRot();
        active = this;
    }

    @Override public void onDisable() {
        active = null;
        if (owner != null && owner.input == idle) owner.input = original;
        owner = null;
        original = controls = null;
    }

    @Override public void onTick() {
        if (active() != this || !owner.isAlive() || owner.input != idle || mc.getCameraEntity() != owner) {
            setEnabled(false);
            return;
        }
        boolean hit = owner.hurtTime > lastHurt; // it only counts down between two hits
        lastHurt = owner.hurtTime;
        if (hit && stopOnHit.on()) {
            setEnabled(false);
            return;
        }
        previous = position;
        if (mc.gui.screen() != null || mc.isPaused()) return;
        controls.tick();
        var keys = controls.keyPresses;
        var move = controls.getMoveVector();
        double vertical = (keys.jump() ? 1 : 0) - (keys.shift() ? 1 : 0);
        if (move.x == 0 && move.y == 0 && vertical == 0) return;
        double angle = Math.toRadians(yaw);
        double sin = Math.sin(angle), cos = Math.cos(angle);
        double step = speed.dbl() * (keys.sprint() ? boost.dbl() : 1);
        position = position.add(new Vec3(move.x * cos - move.y * sin, vertical,
            move.y * cos + move.x * sin).normalize().scale(step));
    }

    public void turn(double dx, double dy) {
        yaw += (float) dx * 0.15f;
        pitch = Math.clamp(pitch + (float) dy * 0.15f, -90f, 90f);
    }

    public float yaw() { return yaw; }
    public float pitch() { return pitch; }
    public Vec3 position(float partial) { return previous == position ? position : previous.lerp(position, partial); }
}
