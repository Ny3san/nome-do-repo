package dev.pitufos.client.rotation;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.Vec3;

/**
 * Silent rotation: the crosshair pick, the movement packets and the walking physics use it, the camera does not.
 * {@code MinecraftMixin}, {@code LocalPlayerMixin}, {@code PlayerMixin}, {@code LivingEntityMixin} and {@code KeyboardInputMixin}
 * swap it in. The physics must agree with the packets, or GrimAC flags Simulation.
 * shortcut: no effect on yaw while riding (vanilla uses the head yaw there), handle it if a module needs it.
 */
public final class Rotations {
    private static final float MAX_STEP = 90f;
    /** Ticks the rotation outlives its last request, so short waits between clicks do not flick back. */
    private static final int HOLD_TICKS = 3;
    /** Makes {@code Math.round} snap to the nearest of the 8 key directions: 0.5 / sin(22.5°). */
    private static final double DIAGONAL = 1.30656;

    private static float yaw, pitch;
    private static int ticksLeft;
    private static float realYaw, realPitch;
    private static boolean applied;
    /** The player walks where the silent rotation looks, so a sprint survives any turn. */
    private static boolean forward;

    /** Called once per client tick, before any module can request a rotation. */
    public static void tick() { if (ticksLeft > 0 && --ticksLeft == 0) forward = false; }

    public static boolean silentActive() { return ticksLeft > 0; }

    public static void clear() {
        ticksLeft = 0;
        forward = false;
    }

    /** Until the rotation ends, the forward key is held instead of the keys that keep the player's own direction. */
    public static void keepForward() { forward = true; }

    /** Turns towards {@code point}, at most {@link #MAX_STEP} degrees per call. Call every tick while needed. */
    public static void silent(LocalPlayer p, Vec3 point) { silent(p, point, MAX_STEP); }

    public static void silent(LocalPlayer p, Vec3 point, float maxStep) {
        if (!silentActive()) {
            yaw = p.getYRot();
            pitch = p.getXRot();
        }
        Vec3 d = point.subtract(p.getEyePosition());
        yaw = Mth.approachDegrees(yaw, (float) Math.toDegrees(Math.atan2(d.z, d.x)) - 90f, maxStep);
        pitch = Mth.approach(pitch, (float) -Math.toDegrees(Math.atan2(d.y, d.horizontalDistance())), maxStep);
        ticksLeft = HOLD_TICKS;
    }

    private static boolean walks(Object entity) {
        LocalPlayer p = Minecraft.getInstance().player;
        return entity == p && p != null && silentActive() && !p.isPassenger();
    }

    /** Mixin hook: around the player's jump and travel. Other entities (and the server thread) pass through. */
    public static void applyWalking(Object entity) { if (walks(entity)) apply(); }

    public static void restoreWalking(Object entity) { if (walks(entity)) restore(); }

    /** Mixin hook: the keys that, under the silent yaw, walk closest to where {@code in} walks under the camera yaw. */
    public static Input walkKeys(Object input, Input in) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (!walks(p) || p.input != input) return in;
        if (forward) return new Input(true, false, false, false, in.jump(), in.shift(), in.sprint());
        int ahead = (in.forward() ? 1 : 0) - (in.backward() ? 1 : 0);
        int left = (in.left() ? 1 : 0) - (in.right() ? 1 : 0);
        if (ahead == 0 && left == 0) return in;
        double angle = Math.atan2(left, ahead) + Math.toRadians(yaw - p.getYRot());
        long f = Math.round(Math.cos(angle) * DIAGONAL), l = Math.round(Math.sin(angle) * DIAGONAL);
        return new Input(f > 0, f < 0, l > 0, l < 0, in.jump(), in.shift(), in.sprint());
    }

    /** Mixin hook: the player has the silent rotation until {@link #restore()}. */
    public static void apply() {
        LocalPlayer p = Minecraft.getInstance().player;
        if (!silentActive() || p == null) return;
        realYaw = p.getYRot();
        realPitch = p.getXRot();
        p.setYRot(yaw);
        p.setXRot(pitch);
        applied = true;
    }

    public static void restore() {
        if (!applied) return;
        applied = false;
        LocalPlayer p = Minecraft.getInstance().player;
        p.setYRot(realYaw);
        p.setXRot(realPitch);
    }

    private Rotations() {}
}
