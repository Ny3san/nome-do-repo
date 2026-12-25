package dev.pitufos.client.modules.combat;

import dev.pitufos.client.rotation.Rotations;
import dev.pitufos.client.setting.ModeSetting;
import dev.pitufos.client.setting.NumberSetting;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Turns to a nearby player without moving the camera and hits. A hit still needs the turned crosshair on the player, in vanilla reach. */
public final class SilentAura extends AutoHit {
    private static final String CROSSHAIR = "Crosshair", DISTANCE = "Distance", HEALTH = "Health";

    private final ModeSetting priority = add(new ModeSetting("Priority", CROSSHAIR, CROSSHAIR, DISTANCE, HEALTH)
        .desc("Which player goes first: closest to your crosshair, closest to you, or with the least health."));
    private final NumberSetting range = add(new NumberSetting("Aim Range", 4.5, 3, 8, 0.1).suffix(" blocks")
        .desc("Turns to players this close. Hits still need Minecraft's own reach."));
    private final NumberSetting fov = add(new NumberSetting("FOV", 120, 5, 180, 5).suffix("°")
        .desc("How far from your crosshair a player may be."));
    private final NumberSetting speed = add(new NumberSetting("Aim Speed", 90, 5, 180, 5).suffix("°")
        .desc("Most degrees turned per tick."));

    private boolean aimed;

    public SilentAura() {
        super("SilentAura", "Aims at the players around you and hits them. Your camera stays still.");
        addHitRules();
        addBindMode();
    }

    @Override
    Player target(LocalPlayer p) {
        Player next = best(p);
        if (next == null) {
            idle();
            return null;
        }
        aimed = true;
        return lock(p, next, speed.flt()) ? next : null;
    }

    @Override
    void idle() {
        if (aimed) Rotations.clear();
        aimed = false;
    }

    private Player best(LocalPlayer p) {
        if (priority.is(CROSSHAIR)) return CombatRules.aimed(p, range.dbl(), fov.dbl());
        Player best = null;
        double least = Double.MAX_VALUE;
        for (Player other : mc.level.players()) {
            double distance = other.distanceToSqr(p);
            if (distance > range.dbl() * range.dbl() || !CombatRules.enemy(p, other) || !p.hasLineOfSight(other)
                    || CombatRules.angle(p, other.getBoundingBox().getCenter()) > fov.dbl()) continue;
            double score = priority.is(HEALTH) ? other.getHealth() + other.getAbsorptionAmount() : distance;
            if (score >= least) continue;
            least = score;
            best = other;
        }
        return best;
    }

    /** Turns silently towards {@code target}. True when the rotation sent in the last tick is on it already, so a hit fits it. */
    static boolean lock(LocalPlayer p, Player target, float speed) {
        boolean on = AutoShieldBreaker.crosshairPlayer(p) == target;
        Rotations.silent(p, point(p.getEyePosition(), target.getBoundingBox()), speed);
        return on;
    }

    /** The middle of the body, at the height of the eyes when that is on the body. */
    static Vec3 point(Vec3 eye, AABB box) {
        Vec3 center = box.getCenter();
        return new Vec3(center.x, Math.clamp(eye.y, box.minY + 0.1, box.maxY - 0.1), center.z);
    }
}
