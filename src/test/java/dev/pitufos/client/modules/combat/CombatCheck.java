package dev.pitufos.client.modules.combat;

import com.google.gson.JsonPrimitive;
import dev.pitufos.client.setting.NumberSetting;
import dev.pitufos.client.setting.RangeSetting;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class CombatCheck {
    public static void run() {
        check(CombatRules.ticks(new RangeSetting("", 0, 0, 0, 500)) == 0, "0 ms must not wait");
        check(CombatRules.ticks(new RangeSetting("", 101, 101, 0, 500)) == 3, "Milliseconds must round up to ticks");
        AABB player = new AABB(0.2, 64, 0.2, 0.8, 65.8, 0.8);
        check(CombatRules.inPath(player, Vec3.ZERO, new BlockPos(0, 64, 0)), "Block inside the player");
        check(!CombatRules.inPath(player, Vec3.ZERO, new BlockPos(1, 64, 0)), "Block next to a still player");
        check(CombatRules.inPath(player, new Vec3(0.2, 0, 0), new BlockPos(1, 64, 0)), "Block in front of a walking player");
        check(!CombatRules.inPath(player, new Vec3(-0.2, 0, 0), new BlockPos(1, 64, 0)), "Block behind a walking player");

        // Head yaw 0 looks south (+z).
        check(AutoShieldBreaker.faces(0, new Vec3(1, 0, 2)) && !AutoShieldBreaker.faces(0, new Vec3(1, 0, -2)), "Shield covers the front half");

        check(SafeAnchor.blastDamage(0, 1, 10) == 71 && SafeAnchor.blastDamage(5, 0, 10) == 1 && SafeAnchor.blastDamage(11, 1, 10) == 0,
            "Anchor damage must match vanilla");
        // Anchor at 0 64 0, player three blocks east: a block at 1 64 0 hides feet and head, one behind the anchor hides nothing.
        List<Vec3> body = List.of(new Vec3(3.2, 64, 0.5), new Vec3(3.2, 65.8, 0.5));
        Vec3 anchor = Vec3.atCenterOf(new BlockPos(0, 64, 0));
        check(SafeAnchor.openRays(body, anchor, new AABB(new BlockPos(1, 64, 0))) == 0, "Cover between player and anchor");
        check(SafeAnchor.openRays(body, anchor, new AABB(new BlockPos(-1, 64, 0))) == 2, "Cover behind the anchor");
        ballistics();
        aimPoint();
        keyTaps();
        check(CombatRules.ticks(new NumberSetting("", 150, 0, 500, 50)) == 3, "Timeouts are in milliseconds too");
        RangeSetting old = CombatRules.ms("", 0, 1000);
        old.load(new JsonPrimitive(5));
        check(old.get().equals(new RangeSetting.Range(250, 250)), "Saved ticks must become milliseconds");
        // A player launched off the ground who holds a movement key: two packets of two ticks each give the whole flight.
        Vec3 move = new Vec3(0.3, 0.9, -0.2), key = new Vec3(0, 0, 0.02), feet = Vec3.ZERO;
        Vec3[] flight = new Vec3[14];
        for (int i = 0; i < flight.length; i++) {
            flight[i] = feet;
            feet = feet.add(move);
            move = new Vec3(move.x * 0.91 + key.x, (move.y - 0.08) * 0.98, move.z * 0.91 + key.z);
        }
        Track.Motion seen = Track.Motion.air(flight[2], flight[4].subtract(flight[2]), 2, Vec3.ZERO);
        check(flight[4].add(seen.after(9)).distanceTo(flight[13]) < 0.001, "Flight not predicted: " + flight[4].add(seen.after(9)) + " for " + flight[13]);
        check("perfect".equals(JumpReset.verdict(0)) && "early (-50 ms)".equals(JumpReset.verdict(-1)) && "late (+150 ms)".equals(JumpReset.verdict(3))
            && JumpReset.verdict(4) == null && JumpReset.verdict(-2) == null, "Jump Reset compares -1 to +3 ticks");

        check(CombatRules.smashBonus(1.5) == 0 && CombatRules.smashBonus(3) == 12 && CombatRules.smashBonus(8) == 22 && CombatRules.smashBonus(20) == 34, "Mace damage per block of fall");
        // From 2 blocks up at 0.84 per tick the charge lands in the second tick, with the feet still above the floor.
        double burst = AntiFallDamage.burstHeight(2, 1.62, -0.84, -0.78);
        check(burst > 0.2 && burst < 0.3 && AntiFallDamage.burstHeight(0.5, 1.62, -0.84, -0.78) <= 0, "Burst before the landing");

        AABB standing = new AABB(0.2, 64, 0.2, 0.8, 65.8, 0.8);
        check(AutoCobweb.catches(new BlockPos(0, 64, 0), standing) && !AutoCobweb.catches(new BlockPos(1, 64, 0), standing), "Web at the feet, not beside them");
        check(!AutoCobweb.catches(new BlockPos(0, 65, 0), standing), "Web at the head is not under the player");
        check(AutoCobweb.catches(new BlockPos(0, 63, 0), standing) && !AutoCobweb.catches(new BlockPos(0, 62, 0), standing), "Web one block below a falling player");
    }

    private static void ballistics() {
        Vec3 eye = new Vec3(0.5, 65.52, 0.5);
        // Ground everywhere below y 64: the path ends there.
        List<Vec3> flat = Ballistics.arrowPath(eye, new Vec3(0, -0.4, 1), (a, b) -> b.y < 64 ? a.lerp(b, (a.y - 64) / (a.y - b.y)) : null);
        check(Math.abs(flat.getLast().y - 64) < 1e-6 && Math.abs(flat.get(2).y - (65.52 - 0.4 - 0.446)) < 1e-6, "Arrow: move, drag, then gravity");
        BlockPos spot = Ballistics.cartSpot(flat, 3, pos -> pos.getY() == 64);
        check(new BlockPos(0, 64, 3).equals(spot), "Flat ground: cart in front of the arrow, not " + spot);
        check(Ballistics.cartSpot(flat, 3, pos -> false) == null, "No fitting spot");
        List<Vec3> fast = Ballistics.arrowPath(eye, new Vec3(0, 0, 3), (a, b) -> null);
        check(Ballistics.cartSpot(fast, 3, pos -> pos.getZ() < 6) == null, "A full draw leaves the reach before the cart exists");
        // Downhill: ground at 61 in front of a ledge. Uphill: ground at 65 from z 3 on.
        List<Vec3> down = Ballistics.arrowPath(eye, new Vec3(0, -0.9, 0.7), (a, b) -> b.y < 61 ? a.lerp(b, (a.y - 61) / (a.y - b.y)) : null);
        check(Ballistics.cartSpot(down, 3, pos -> pos.getY() == 61) != null, "Downhill");
        List<Vec3> up = Ballistics.arrowPath(eye, new Vec3(0, 0.05, 1), (a, b) -> null);
        BlockPos high = Ballistics.cartSpot(up, 3, pos -> pos.getY() == 65 && pos.getZ() >= 3);
        check(high != null, "Uphill");

        Vec3 enemy = new Vec3(3, 70, 20);
        Vec3 aim = Ballistics.pearlAim(eye, Vec3.ZERO, tick -> enemy);
        AABB box = new AABB(enemy, enemy).inflate(0.3);
        check(aim != null && Ballistics.pearlHit(eye, aim, Vec3.ZERO, tick -> box, (a, b) -> false) > 0, "Pearl: the solved aim must hit");
        check(Ballistics.pearlHit(eye, aim, Vec3.ZERO, tick -> box, (a, b) -> b.z > 10) == -1, "Pearl: a wall stops it");
        check(Ballistics.pearlAim(eye, Vec3.ZERO, tick -> new Vec3(0, 64, 500)) == null, "Pearl: out of range");
    }

    private static void aimPoint() {
        AABB body = new AABB(0.2, 64, 2.2, 0.8, 65.8, 2.8);
        check(SilentAura.point(new Vec3(0, 65, 0), body).distanceTo(new Vec3(0.5, 65, 2.5)) < 1e-6, "Aim at eye height on the body");
        check(SilentAura.point(new Vec3(0, 80, 0), body).y < 65.8 && SilentAura.point(new Vec3(0, 50, 0), body).y > 64, "Aim stays on the body");
        // The path that is drawn and the solved pearl must agree: it passes the point the pearl was aimed at.
        Vec3 eye = new Vec3(0.5, 65.52, 0.5), enemy = new Vec3(3, 70, 20);
        List<Vec3> pearl = Ballistics.path(eye, Ballistics.pearlAim(eye, Vec3.ZERO, tick -> enemy).scale(1.5), 0.03, 0.99, false, 80, (a, b) -> null);
        check(pearl.stream().anyMatch(at -> at.distanceTo(enemy) < 0.6), "Drawn pearl path misses the solved target");
    }

    private static void keyTaps() {
        Input running = new Input(true, false, true, false, false, false, true);
        check(KeyTaps.apply(running) == running, "No request: same keys");
        KeyTaps.letGo = 1;
        KeyTaps.back = 2;
        Input first = KeyTaps.apply(running), second = KeyTaps.apply(running);
        check(!first.forward() && first.backward() && first.left() && !first.sprint() && second.backward() && !second.forward(), "Back for two ticks");
        check(KeyTaps.apply(running) == running, "Keys come back by themselves");
        KeyTaps.jump = 1;
        check(KeyTaps.apply(running).jump() && KeyTaps.apply(running) == running, "One jump input");
    }

    private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
}
