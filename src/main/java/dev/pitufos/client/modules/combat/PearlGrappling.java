package dev.pitufos.client.modules.combat;

import dev.pitufos.client.PitufosClient;
import dev.pitufos.client.rotation.Rotations;
import dev.pitufos.client.memory.Layers;
import dev.pitufos.client.setting.BoolSetting;
import dev.pitufos.client.setting.NumberSetting;
import java.util.function.IntFunction;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Throws a pearl at the player closest to the crosshair. The mace is a later step, decided by where the pearl really put
 * the player: that can be beside or below the opponent, and a smash needs a new fall of more than 1.5 blocks.
 */
public final class PearlGrappling extends Combo {
    private final NumberSetting fov = add(new NumberSetting("FOV", 45, 1, 180, 1).suffix("°"));
    private final NumberSetting range = add(new NumberSetting("Target Range", 40, 5, 60, 1).suffix(" blocks"));
    private final BoolSetting predict = add(new BoolSetting("Predict", true));
    private final BoolSetting mace = add(new BoolSetting("Mace Hit", false));
    private final NumberSetting window = add(new NumberSetting("Mace Timeout", 1000, 50, 2000, 50).suffix(" ms"));

    /** Heights on the body to aim at, from its middle, and how far off vanilla's random spread puts most pearls. */
    private static final double[] BODY = {0, -0.4, 0.4, -0.7, 0.7};
    private static final double SPREAD = 0.012;

    private Player target;
    private boolean arrived;
    /** Where the last tick ended; the server moved the player if the next one starts elsewhere. */
    private Vec3 tickEnd;
    /** Highest point since the teleport, because the client keeps the fall from before it. */
    private double top;

    public PearlGrappling() {
        super("PearlGrappling", "Look at a player and press the bind: throws a pearl at them.", "Spear x Mace", true);
        fov.desc("How far from your crosshair a player may be. The closest one to the crosshair is picked.");
        range.desc("Farthest player to throw at.");
        predict.desc("Aims where a moving player will be, with your ping. Off: where you see them.");
        mace.desc("After the teleport, smashes the player you aim at once you fall far enough.");
        window.desc("Time after the teleport in which the smash may happen.").visibleWhen(mace::on);
        add(delay);
        addSwapBack();
        Layers.onRelease(Layers.Layer.WORLD, () -> target = null);
    }

    @Override
    void watch(LocalPlayer p) {
        target = CombatRules.aimed(p, range.dbl(), fov.dbl());
        int pearl = AnchorMacro.findInHotbar(p, Items.ENDER_PEARL);
        if (pearl == AnchorMacro.NO_SLOT) fail("no ender pearl in your hotbar");
        else if (p.getCooldowns().isOnCooldown(p.getInventory().getItem(pearl))) fail("the pearl is on cooldown");
        else if (target == null) fail("no player in your FOV");
        else {
            Vec3 aim = predict.on() ? aim(p, Track.of(target), CombatRules.late(p)) : null;
            if (aim == null) aim = aim(p, tick -> Vec3.ZERO, 0);
            if (aim == null) {
                fail("the pearl cannot reach " + target.getName().getString());
                return;
            }
            Rotations.silent(p, p.getEyePosition().add(aim.scale(8)));
            swap.to(p, pearl);
            CombatRules.useHeld(p);
            PitufosClient.LOGGER.debug("PearlGrappling: thrown at {}", target.getName().getString());
            if (!mace.on()) return;
            arrived = false;
            tickEnd = null;
            begin(Ballistics.MAX_TICKS);
        }
    }

    /** Direction whose pearl meets the target after it moved along {@code way}; null when it is out of range or a block is in between. */
    private Vec3 aim(LocalPlayer p, IntFunction<Vec3> way, int late) {
        Vec3 from = p.getEyePosition().subtract(0, 0.1, 0), moved = p.position().subtract(p.xo, p.yo, p.zo);
        Vec3 carried = p.onGround() ? moved.multiply(1, 0, 1) : moved, center = target.getBoundingBox().getCenter();
        Vec3 best = null;
        int most = 0;
        for (double up : BODY) {
            Vec3 aim = Ballistics.pearlAim(from, carried, tick -> center.add(0, up, 0).add(way.apply(tick + late)));
            if (aim == null) continue;
            Vec3 side = aim.cross(new Vec3(0, 1, 0)).normalize(), over = side.cross(aim);
            int hits = 0;
            for (Vec3 off : new Vec3[] {Vec3.ZERO, side, side.reverse(), over, over.reverse()})
                if (Ballistics.pearlHit(from, aim.add(off.scale(SPREAD)), carried, tick -> target.getBoundingBox().move(way.apply(tick + late)),
                    (a, b) -> mc.level.clip(new ClipContext(a, b, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p)).getType() != HitResult.Type.MISS) > 0) hits++;
            if (hits > most) {
                most = hits;
                best = aim;
            }
        }
        return best;
    }

    @Override
    void step(LocalPlayer p) {
        if (target == null || target.isRemoved() || !target.isAlive()) {
            end("target lost");
            return;
        }
        if (!arrived) {
            returnSlot(p); // the flight is no reason to keep the pearl in hand
            if (tickEnd == null || p.position().distanceToSqr(tickEnd) < 1) return;
            arrived = true;
            top = p.getY();
            PitufosClient.LOGGER.debug("PearlGrappling: arrived {} blocks above the target", p.getY() - target.getY());
            state("waiting for the fall", CombatRules.ticks(window));
            return;
        }
        top = Math.max(top, p.getY());
        if (AutoMace.smash(p, swap, top - p.getY())) end("mace hit sent");
        else if (p.onGround()) end("landed");
    }

    @Override public void onTick() { if (mc.player != null) tickEnd = mc.player.position(); }

    @Override void stopped() { target = null; }
}
