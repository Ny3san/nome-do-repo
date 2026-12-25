package dev.pitufos.client.modules.movement;

import dev.pitufos.client.memory.Layers;
import dev.pitufos.client.module.Category;
import dev.pitufos.client.module.Module;
import dev.pitufos.client.setting.BoolSetting;
import dev.pitufos.client.setting.HeaderSetting;
import dev.pitufos.client.setting.ModeSetting;
import dev.pitufos.client.setting.NumberSetting;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;

public final class Fly extends Module {
    private static final float VANILLA_SPEED = 0.05f;
    private static final int DOUBLE_TAP_TICKS = 7; // same window as creative

    private final HeaderSetting hFlight = add(new HeaderSetting("Flight"));
    private final ModeSetting mode = add(new ModeSetting("Mode", "Vanilla", "Vanilla", "3D", "Creative", "Jetpack", "Glide")
        .desc("Vanilla: creative-style. 3D: fly where you look. Creative: double-tap jump. Jetpack: hold jump. Glide: slow fall."));
    private final NumberSetting speed = add(new NumberSetting("Speed", 1, 0.5, 10, 0.5).suffix("x")
        .desc("Flight speed. Sprinting doubles it, as in creative.").visibleWhen(this::hovering));
    private final NumberSetting vertical = add(new NumberSetting("Vertical Speed", 1, 0.5, 10, 0.5).suffix("x")
        .desc("Speed going up and down.").visibleWhen(this::hovering));
    private final HeaderSetting hControl = add(new HeaderSetting("Controls").visibleWhen(this::hovering));
    private final BoolSetting noInertia = add(new BoolSetting("No Inertia", false).desc("Stop as soon as the keys are released.")
        .visibleWhen(() -> mode.is("Vanilla")));
    private final BoolSetting doubleJump = add(new BoolSetting("Double Jump Toggle", true)
        .desc("Tap jump twice to stop or resume flying.").visibleWhen(this::hovering));
    private final BoolSetting antiKick = add(new BoolSetting("Anti Kick", true)
        .desc("Dips every 2 seconds so vanilla servers don't kick you for floating.").visibleWhen(this::hovering));
    private final NumberSetting maxVelocity = add(new NumberSetting("Max Velocity", 0.5, 0.1, 2, 0.1)
        .desc("Fastest the jetpack climbs, in blocks per tick.").visibleWhen(() -> mode.is("Jetpack")));
    private final NumberSetting acceleration = add(new NumberSetting("Acceleration", 0.15, 0.05, 0.5, 0.05)
        .desc("Climb speed the jetpack gains each tick.").visibleWhen(() -> mode.is("Jetpack")));
    private final NumberSetting ascend = add(new NumberSetting("Ascend", 0.3, 0.05, 1, 0.05)
        .desc("Glide speed while holding jump.").visibleWhen(() -> mode.is("Glide")));
    private final NumberSetting descend = add(new NumberSetting("Descend", 0.1, 0.05, 1, 0.05)
        .desc("Glide fall speed.").visibleWhen(() -> mode.is("Glide")));

    private boolean suspended, jumpWasDown;
    private int tapTicks;
    private float baseSpeed = VANILLA_SPEED;
    private LocalPlayer player;
    private boolean wasFlying;
    private boolean permitted;
    private boolean granted; // we set mayfly ourselves (Creative mode)
    private String activeMode;
    private int kickTicks;
    private volatile UUID localFlyer;

    public Fly() {
        super("Fly", "Flight with several modes. Jump to rise, sneak to descend.", Category.MOVEMENT, "Air");
        Layers.onRelease(Layers.Layer.WORLD, this::release);
        // Only the hosted player needs fall tracking on the integrated server.
        // Never grant or persist a flight permission in the world save.
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            UUID id = localFlyer;
            if (id == null || !server.isSingleplayer()) return;
            var host = server.getPlayerList().getPlayer(id);
            if (host != null) host.resetFallDistance();
        });
    }

    @Override public void onTick() {
        var current = mc.player;
        if (current == null || mc.level == null || !current.isAlive()) {
            release();
            return;
        }
        if (current.isPassenger() || current.isSpectator()) {
            release();
            return;
        }
        if (!mode.get().equals(activeMode)) {
            release();
            activeMode = mode.get();
        }
        var abilities = current.getAbilities();
        if (current != player) {
            baseSpeed = abilities.getFlyingSpeed();
            suspended = false;
        }
        boolean serverMayfly = abilities.mayfly && !granted;
        if (current != player || permitted != serverMayfly) {
            player = current;
            permitted = serverMayfly;
            wasFlying = abilities.flying;
        }
        localFlyer = mc.hasSingleplayerServer() ? current.getUUID() : null;
        if (mode.is("Creative")) {
            if (!abilities.mayfly) abilities.mayfly = granted = true;
            return;
        }
        var keys = current.input.keyPresses;
        if (tapTicks > 0) tapTicks--;
        boolean toggle = hovering() && doubleJump.on();
        if (toggle && keys.jump() && !jumpWasDown) {
            if (tapTicks > 0) {
                suspended = !suspended;
                tapTicks = 0;
            } else tapTicks = DOUBLE_TAP_TICKS;
        }
        jumpWasDown = keys.jump();
        if (!toggle) suspended = false;

        // keep fall protection after a mid-air stop, until the player lands
        localFlyer = mc.hasSingleplayerServer() && (!suspended || !current.onGround()) ? current.getUUID() : null;
        // Vanilla cancels flight on landing. Wait for takeoff to avoid toggling every ground tick.
        boolean fly = hovering() && !suspended && (abilities.flying || !current.onGround() || keys.jump());
        if (abilities.flying != fly) {
            abilities.flying = fly;
            if (permitted) current.onUpdateAbilities();
        }
        // 3D sets the whole velocity itself, so vanilla's input acceleration is off
        abilities.setFlyingSpeed(!fly ? baseSpeed : mode.is("3D") ? 0 : VANILLA_SPEED * speed.flt());

        var motion = current.getDeltaMovement();
        double x = motion.x, y = motion.y, z = motion.z;
        if (mode.is("Jetpack")) {
            if (keys.jump()) current.setDeltaMovement(x, Math.min(y + acceleration.dbl(), maxVelocity.dbl()), z);
            return;
        }
        if (mode.is("Glide")) {
            if (!current.onGround()) current.setDeltaMovement(x, keys.jump() ? ascend.dbl() : -descend.dbl(), z);
            return;
        }
        if (!fly) return;

        int up = (keys.jump() ? 1 : 0) - (keys.shift() ? 1 : 0);
        if (mode.is("3D")) {
            int forward = (keys.forward() ? 1 : 0) - (keys.backward() ? 1 : 0);
            int right = (keys.right() ? 1 : 0) - (keys.left() ? 1 : 0);
            double boost = 0.5 * (current.isSprinting() ? 2 : 1);
            Vec3 move = current.getLookAngle().scale(forward)
                .add(Vec3.directionFromRotation(0, current.getYRot() + 90).scale(right))
                .normalize().scale(boost * speed.dbl());
            x = move.x;
            y = move.y + up * 0.375 * vertical.dbl();
            z = move.z;
        } else {
            // next tick vanilla adds 3 * flyingSpeed before moving, so aim for the difference
            if (up != 0) y = up * (0.375 * vertical.dbl() - 3 * abilities.getFlyingSpeed());
            else if (noInertia.on()) y = 0;
            if (noInertia.on() && !keys.forward() && !keys.backward() && !keys.left() && !keys.right()) x = z = 0;
        }
        // the server counts a tick as floating unless it drops more than 0.03125; it kicks after 80
        kickTicks = (kickTicks + 1) % 40;
        if (antiKick.on() && up >= 0 && kickTicks < 3 && !current.onGround()) y = kickTicks == 0 ? -0.04 : kickTicks == 1 ? 0.04 : 0;
        current.setDeltaMovement(x, y, z);
    }

    private boolean hovering() { return mode.is("Vanilla") || mode.is("3D"); }

    @Override public void onDisable() { release(); }

    private void release() {
        localFlyer = null;
        if (player != null && player == mc.player && !player.isSpectator()) {
            var abilities = player.getAbilities();
            abilities.setFlyingSpeed(baseSpeed);
            if (granted) {
                abilities.mayfly = abilities.instabuild;
                abilities.flying &= abilities.mayfly;
            }
            if (abilities.mayfly == permitted && abilities.flying != wasFlying) {
                abilities.flying = wasFlying;
                if (permitted) player.onUpdateAbilities();
            }
        }
        player = null;
        granted = false;
        activeMode = null;
        suspended = false;
        tapTicks = 0;
    }
}
