package dev.pitufos.client.modules.combat;

import dev.pitufos.client.rotation.Rotations;
import dev.pitufos.client.setting.BoolSetting;
import dev.pitufos.client.setting.ModeSetting;
import dev.pitufos.client.setting.NumberSetting;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/**
 * The extra knockback of a sprint hit goes where the server last saw the attacker look. Turns to the side for one tick
 * and sends the hit in the next one. The sprint reset between two hits is up to the player or W-Tap.
 */
public final class KbDisplacement extends Combo {
    private static final String LEFT = "Left", RIGHT = "Right", STRAFE = "Strafe";
    /** Vanilla gives the sprint knockback only above this charge. */
    private static final float SPRINT_CHARGE = 0.9f;

    /** Beyond this no forward key fits the turned walk, and without one the sprint would end. */
    private static final float WALKABLE = 60;

    private final ModeSetting side = add(new ModeSetting("Side", RIGHT, LEFT, RIGHT, STRAFE)
        .desc("Where the opponent should fly, seen from you. Strafe: away from the side you walk to."));
    private final NumberSetting angle = add(new NumberSetting("Angle", 45, 5, 180, 5).suffix("°")
        .desc("How far to the side. 180 pulls the opponent towards you. Above 60 you step that way for one tick."));
    private final NumberSetting chance = add(CombatRules.chance().desc("How many of your sprint hits are turned."));
    private final BoolSetting onlyVulnerable = add(new BoolSetting("Only Vulnerable", true)
        .desc("Skips hits that deal no damage because the last one was too recent."));

    private Player target;
    /** Strafe: the last side, for hits without a strafe key. */
    private boolean right = true;

    public KbDisplacement() {
        super("KbDisplacement", "Your charged sprint hits push the opponent to the side. The hit lands one tick later.", "Sword", false);
    }

    @Override
    void watch(LocalPlayer p) {
        if (!p.isSprinting() || p.getAttackStrengthScale(0.5f) <= SPRINT_CHARGE) return;
        Player other = AutoShieldBreaker.crosshairPlayer(p);
        if (other == null || onlyVulnerable.on() && !CombatRules.vulnerable(p, other) || !mc.options.keyAttack.consumeClick()) return;
        if (!CombatRules.roll(chance)) {
            AutoShieldBreaker.hit(p, other); // the click is taken already
            return;
        }
        target = other;
        var keys = p.input.keyPresses;
        if (!side.is(STRAFE)) right = side.is(RIGHT);
        else if (keys.left() != keys.right()) right = keys.left();
        float yaw = p.getYRot() + (right ? angle.flt() : -angle.flt());
        Rotations.silent(p, p.getEyePosition().add(Vec3.directionFromRotation(p.getXRot(), yaw).scale(8)), 180);
        if (angle.flt() > WALKABLE) Rotations.keepForward();
        begin(1);
    }

    @Override
    void step(LocalPlayer p) {
        Rotations.clear(); // the crosshair is back on the target, the server still has the turned yaw
        if (AutoShieldBreaker.crosshairPlayer(p) != target) {
            end("target left the crosshair");
            return;
        }
        AutoShieldBreaker.hit(p, target);
        end("hit sent");
    }

    @Override
    void stopped() {
        Rotations.clear();
        target = null;
    }
}
