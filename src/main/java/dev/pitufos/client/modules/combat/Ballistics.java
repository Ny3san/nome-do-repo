package dev.pitufos.client.modules.combat;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;
import java.util.function.BiPredicate;
import java.util.function.IntFunction;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Flight of arrows and ender pearls through air, tick by tick like {@code AbstractArrow} and {@code ThrowableProjectile}.
 * shortcut: no water drag, so shots through water land short; add it if a module needs that.
 */
public final class Ballistics {
    /** Longest flight that is followed. */
    static final int MAX_TICKS = 80;
    private static final double DRAG = 0.99, ARROW_GRAVITY = 0.05, PEARL_GRAVITY = 0.03, PEARL_SPEED = 1.5;

    static List<Vec3> arrowPath(Vec3 from, Vec3 velocity, BiFunction<Vec3, Vec3, Vec3> clip) {
        return path(from, velocity, ARROW_GRAVITY, DRAG, true, MAX_TICKS, clip);
    }

    /**
     * Position after each tick, from the start to the block it hits. {@code clip} gives the hit between two points, or null.
     * Arrows and tridents ({@code arrow}) move before they slow down and fall, everything else after.
     */
    public static List<Vec3> path(Vec3 from, Vec3 velocity, double gravity, double drag, boolean arrow, int ticks, BiFunction<Vec3, Vec3, Vec3> clip) {
        List<Vec3> path = new ArrayList<>();
        path.add(from);
        for (int tick = 0; tick < ticks; tick++) {
            if (!arrow) velocity = velocity.subtract(0, gravity, 0).scale(drag);
            Vec3 to = from.add(velocity), hit = clip.apply(from, to);
            path.add(hit == null ? to : hit);
            if (hit != null) break;
            from = to;
            if (arrow) velocity = velocity.scale(drag).subtract(0, gravity, 0);
        }
        return path;
    }

    /** Hitbox of a minecart that was just put on a flat rail at {@code pos}. */
    static AABB cartBox(BlockPos pos) {
        double x = pos.getX() + 0.5, y = pos.getY() + 0.0625, z = pos.getZ() + 0.5;
        return new AABB(x - 0.49, y, z - 0.49, x + 0.49, y + 0.7, z + 0.49);
    }

    /** First spot whose cart the arrow flies into on move {@code firstMove} or later (1 is the first); null when there is none. */
    static BlockPos cartSpot(List<Vec3> path, int firstMove, Predicate<BlockPos> fits) {
        BlockPos last = null;
        for (int move = firstMove; move < path.size(); move++) for (int part = 0; part <= 16; part++) {
            Vec3 point = path.get(move - 1).lerp(path.get(move), part / 16.0);
            BlockPos pos = BlockPos.containing(point);
            if (pos.equals(last) || !cartBox(pos).contains(point)) continue;
            last = pos;
            // An arrow that is already inside, with the margin of its age, passes through.
            if (cartBox(pos).inflate(Math.clamp((move - 2) / 20.0, 0, 0.3)).contains(path.get(move - 1))) continue;
            if (fits.test(pos)) return pos;
        }
        return null;
    }

    /** Direction to throw a pearl so it meets {@code target} (its position after n ticks); null when it is out of range. */
    static Vec3 pearlAim(Vec3 from, Vec3 carried, IntFunction<Vec3> target) {
        double drag = 1, travel = 0, drop = 0;
        for (int tick = 1; tick <= MAX_TICKS; tick++) {
            drag *= DRAG;
            travel += drag;
            drop += travel * PEARL_GRAVITY;
            Vec3 needed = target.apply(tick).subtract(from).add(0, drop, 0).scale(1 / travel).subtract(carried);
            if (needed.length() <= PEARL_SPEED) return needed.normalize();
        }
        return null;
    }

    static List<Vec3> pearlPath(Vec3 from, Vec3 look, Vec3 carried, BiFunction<Vec3, Vec3, Vec3> clip) {
        return path(from, look.scale(PEARL_SPEED).add(carried), PEARL_GRAVITY, DRAG, false, MAX_TICKS, clip);
    }

    /**
     * Direction to throw a wind charge so it meets a pearl that already flew {@code flown} ticks of {@code pearl}; null
     * when the pearl lands first. The charge is as fast as a new pearl and never slows down.
     */
    static Vec3 chargeAim(List<Vec3> pearl, int flown, Vec3 from, Vec3 carried) {
        for (int tick = 1; flown + tick < pearl.size() - 1; tick++) {
            Vec3 needed = pearl.get(flown + tick).subtract(from).scale(1.0 / tick).subtract(carried);
            if (needed.length() <= PEARL_SPEED) return needed.normalize();
        }
        return null;
    }

    /** Ticks until a pearl thrown along {@code look} touches {@code target}, or -1 when it hits a block first or misses. */
    static int pearlHit(Vec3 from, Vec3 look, Vec3 carried, IntFunction<AABB> target, BiPredicate<Vec3, Vec3> blocked) {
        Vec3 velocity = look.scale(PEARL_SPEED).add(carried);
        for (int tick = 1; tick <= MAX_TICKS; tick++) {
            velocity = velocity.subtract(0, PEARL_GRAVITY, 0).scale(DRAG);
            Vec3 to = from.add(velocity);
            // Vanilla: the box grows with the pearl's age, and a target that moved over the pearl since the last tick is passed through.
            AABB box = target.apply(tick).inflate(Math.clamp((tick - 2) / 20.0, 0, 0.3));
            Vec3 touch = box.contains(from) ? null : box.clip(from, to).orElse(null);
            if (touch != null) return blocked.test(from, touch) ? -1 : tick;
            if (blocked.test(from, to)) return -1;
            from = to;
        }
        return -1;
    }

    private Ballistics() {}
}
