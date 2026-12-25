package dev.pitufos.client.modules.combat;

import dev.pitufos.client.memory.Layers;
import dev.pitufos.client.module.Category;
import dev.pitufos.client.module.Module;
import dev.pitufos.client.setting.BoolSetting;
import dev.pitufos.client.setting.NumberSetting;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Turns the real camera towards an enemy, only in frames in which the player moves the mouse too. */
public final class AimAssist extends Module {
    /** {@code Entity.turn} takes mouse units of this many degrees. */
    private static final double MOUSE_UNIT = 0.15;
    /** Longest frame that counts, so a pause in the mouse movement is not made up for in one jump. */
    private static final double LONGEST_FRAME = 0.05;
    /** Part of the way left per second is e^-this: the turn slows down as it arrives. */
    private static final double EASE = 8;
    private static AimAssist instance;

    private final NumberSetting range = add(new NumberSetting("Range", 4.5, 3, 8, 0.1).suffix(" blocks").desc("Farthest player to aim at."));
    private final NumberSetting fov = add(new NumberSetting("FOV", 45, 5, 180, 5).suffix("°")
        .desc("How far from your crosshair a player may be. The closest one to the crosshair is picked."));
    private final NumberSetting speed = add(new NumberSetting("Speed", 120, 10, 720, 10).suffix("°/s").desc("Fastest turn. It gets slower close to the player."));
    private final BoolSetting vertical = add(new BoolSetting("Vertical", true).desc("Also turns up and down."));
    private final BoolSetting stop = add(new BoolSetting("Stop On Player", true)
        .desc("Stops once your crosshair is on the player. Off: goes on to the middle of the body."));
    private final BoolSetting weapon = add(new BoolSetting("Weapon Only", true).desc("Only with a sword, axe, mace, spear or trident in your hand."));

    private Player target;
    private long last;

    public AimAssist() {
        super("AimAssist", "Helps your camera onto a player while you move the mouse. Never moves it on its own.", Category.COMBAT, "Sword");
        instance = this;
        addBindMode();
        Layers.onRelease(Layers.Layer.WORLD, () -> target = null);
    }

    @Override public void onDisable() { target = null; }

    @Override
    public void onPreTick() {
        LocalPlayer p = mc.player;
        target = AnchorMacro.playing(p) && !mc.gameMode.isDestroying() && (!weapon.on() || isWeapon(p.getMainHandItem()))
            ? CombatRules.aimed(p, range.dbl(), fov.dbl()) : null;
    }

    private static boolean isWeapon(ItemStack held) {
        return held.is(ItemTags.SWORDS) || held.is(ItemTags.AXES) || held.is(ItemTags.SPEARS) || held.is(Items.MACE) || held.is(Items.TRIDENT);
    }

    /** Mixin hook: the mouse turns the player in this frame. */
    public static void mouseMoved(LocalPlayer p) { if (instance.target != null) instance.help(p); }

    private void help(LocalPlayer p) {
        long now = System.nanoTime();
        double seconds = Math.min((now - last) / 1e9, LONGEST_FRAME);
        last = now;
        float partial = mc.getDeltaTracker().getGameTimeDeltaPartialTick(true);
        Vec3 eye = p.getEyePosition(partial);
        AABB box = target.getBoundingBox().move(target.getPosition(partial).subtract(target.position()));
        // The closest point a little inside the body: on it, there is nothing left to turn.
        Vec3 to = (stop.on() ? CombatRules.nearLine(eye, p.getLookAngle(), box.deflate(0.05)) : SilentAura.point(eye, box)).subtract(eye);
        double yaw = Mth.wrapDegrees(Math.toDegrees(Math.atan2(to.z, to.x)) - 90 - p.getYRot());
        double pitch = vertical.on() ? -Math.toDegrees(Math.atan2(to.y, to.horizontalDistance())) - p.getXRot() : 0;
        double left = Math.hypot(yaw, pitch);
        if (left < 0.01) return;
        double part = Math.min(1 - Math.exp(-EASE * seconds), speed.dbl() * seconds / left);
        p.turn(yaw * part / MOUSE_UNIT, pitch * part / MOUSE_UNIT);
    }
}
