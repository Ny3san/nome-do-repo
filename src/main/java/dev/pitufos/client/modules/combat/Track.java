package dev.pitufos.client.modules.combat;

import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.IntFunction;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.Vec3;

/**
 * Where another player is going, from the positions the server sent: what the client draws trails them by some ticks.
 * shortcut: every packet counts as two ticks, which is off for a moment when a hit makes the server send an extra one.
 */
public final class Track {
    private static final Map<Player, Track> ALL = new WeakHashMap<>();
    /** No position for this many ticks: the player stands still, since the server sends every second tick while they move. */
    private static final int STILL = 5;
    /** Vanilla player movement in the air per tick, and the most a held movement key adds to it. */
    private static final double GRAVITY = 0.08, FALL_DRAG = 0.98, AIR_DRAG = 0.91, KEYS = 0.026;
    /** How far ahead walls and the floor are looked for, and the height of a wall nobody jumps on. */
    private static final double SEARCH = 64, WALL = 1.1;

    private Vec3 at, before = Vec3.ZERO, last = Vec3.ZERO;
    /** Packets in a row that fit a free flight. */
    private int flown;
    /** Keys of a player who ran before the jump. */
    private Vec3 run = Vec3.ZERO;
    private int seen;
    /** Height where the current fall started. */
    private double peak;

    /** Called for every position the server sends for {@code player}. */
    public static void packet(Player player, Vec3 position) {
        Track track = ALL.computeIfAbsent(player, key -> new Track());
        track.before = track.at == null || player.tickCount - track.seen >= STILL ? Vec3.ZERO : track.last;
        track.last = track.at == null ? Vec3.ZERO : position.subtract(track.at);
        double gravity = Motion.gravity(track.before, track.last);
        track.flown = gravity >= 0 && gravity <= GRAVITY && track.last.y != 0 ? track.flown + 1 : 0;
        if (track.flown == 0) {
            boolean ran = Math.abs(track.before.y) < 0.01 && track.before.horizontalDistance() > 0.2;
            track.run = ran ? track.before.multiply(1, 0, 1).normalize().scale(KEYS) : Vec3.ZERO;
        }
        if (track.at == null || position.y >= track.at.y || player.onGround()) track.peak = position.y;
        track.at = position;
        track.seen = player.tickCount;
    }

    /** How far {@code player} is n ticks after now from where the client shows them, if they keep going like in the last packets. */
    static IntFunction<Vec3> of(Player player) {
        Track track = ALL.get(player);
        if (track == null || player.tickCount - track.seen >= STILL) return tick -> Vec3.ZERO;
        int age = player.tickCount - track.seen;
        Vec3 from = track.at, shown = player.position();
        boolean ground = player.onGround() && Math.abs(track.last.y) < 0.01;
        Motion motion = ground ? new Motion(track.last.multiply(0.5, 0, 0.5), Vec3.ZERO, 0, 1) : Motion.air(track.before, track.last, track.flown, track.run);
        Vec3 flat = motion.speed.multiply(1, 0, 1);
        double room = flat.length() < 0.01 ? SEARCH : free(player, from.add(0, WALL, 0), flat.normalize().scale(SEARCH));
        double drop = ground ? 0 : free(player, from, new Vec3(0, -SEARCH, 0));
        return tick -> {
            Vec3 way = motion.after(tick + age);
            double far = way.horizontalDistance(), kept = far > room ? room / far : 1;
            return from.subtract(shown).add(way.x * kept, Math.max(way.y, -drop), way.z * kept);
        };
    }

    /** Blocks {@code player} fell since the highest point; the server sends no fall distance. */
    static double fallen(Player player) {
        Track track = ALL.get(player);
        return track == null || player.onGround() ? 0 : track.peak - track.at.y;
    }

    private static double free(Player player, Vec3 from, Vec3 way) {
        var hit = player.level().clip(new ClipContext(from, from.add(way), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
        return hit.isInside() ? 0 : from.distanceTo(hit.getLocation()); // vanilla starts a little ahead: into the floor, for feet on it
    }

    /** The move of the last tick, what the held keys add per tick, gravity and the horizontal drag. */
    record Motion(Vec3 speed, Vec3 keys, double gravity, double drag) {
        /** Gravity between the moves of two packets, a little above zero with Slow Falling; outside 0 to GRAVITY it was a jump or a launch. */
        static double gravity(Vec3 before, Vec3 last) {
            double gravity = (before.y * FALL_DRAG * FALL_DRAG - last.y) / (2 * FALL_DRAG * (1 + FALL_DRAG));
            return Math.abs(gravity - GRAVITY) < 0.005 ? GRAVITY : Math.abs(gravity) < 0.005 ? 0 : gravity;
        }

        /** From the moves of the last two packets, two ticks each, after {@code flown} packets of free flight; {@code run} until those tell the keys. */
        static Motion air(Vec3 before, Vec3 last, int flown, Vec3 run) {
            double drag2 = AIR_DRAG * AIR_DRAG;
            Vec3 keys = last.subtract(before.scale(drag2)).multiply(1, 0, 1).scale(1 / (2 * (1 + AIR_DRAG)));
            double gravity = flown > 0 ? gravity(before, last) : GRAVITY;
            if (flown < 2) keys = run; // the ground still slowed the first move
            else if (keys.length() > KEYS) keys = keys.normalize().scale(KEYS);
            Vec3 first = last.subtract(keys).scale(1 / (1 + AIR_DRAG));
            double firstY = (last.y + FALL_DRAG * gravity) / (1 + FALL_DRAG);
            return new Motion(new Vec3(last.x - first.x, last.y - firstY, last.z - first.z), keys, gravity, AIR_DRAG);
        }

        Vec3 after(int ticks) {
            Vec3 way = Vec3.ZERO, move = speed;
            for (int i = 0; i < ticks; i++) {
                move = new Vec3(move.x * drag + keys.x, (move.y - gravity) * FALL_DRAG, move.z * drag + keys.z);
                way = way.add(move);
            }
            return way;
        }
    }
}
