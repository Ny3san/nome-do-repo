package dev.pitufos.client.modules.combat;

import dev.pitufos.client.rotation.Rotations;
import dev.pitufos.client.setting.NumberSetting;
import dev.pitufos.client.setting.RangeSetting;
import java.util.List;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Throws a pearl up and a wind charge after it. The charge keeps its speed, so it overtakes the pearl; the pearl then
 * hits it and teleports the player up there. Both flights are computed from the throw, which no ping changes.
 */
public final class PearlCatch extends Combo {
    /** Straight up has no direction to turn to. */
    private static final double STEEPEST = 89.9;

    private final NumberSetting angle = add(new NumberSetting("Angle", 90, 40, 90, 1).suffix("°"));
    private final RangeSetting chargeDelay = add(CombatRules.ms("Wind Charge Delay", 120, 500));

    private List<Vec3> pearl;
    private int flown, wait;

    public PearlCatch() {
        super("PearlCatch", "Press the bind: throws a pearl up and a wind charge into it, which takes you high up for a mace hit.", "Spear x Mace", true);
        angle.desc("90 is straight up. Less also takes you forward, the way you look.");
        chargeDelay.desc("Random time between the two throws. Longer takes you higher: 0 about 10 blocks, 120 about 20.");
        add(delay);
        addSwapBack();
    }

    @Override
    void watch(LocalPlayer p) {
        int slot = AnchorMacro.findInHotbar(p, Items.ENDER_PEARL), charge = AnchorMacro.findInHotbar(p, Items.WIND_CHARGE);
        if (slot == AnchorMacro.NO_SLOT) fail("no ender pearl in your hotbar");
        else if (charge == AnchorMacro.NO_SLOT) fail("no wind charge in your hotbar");
        else if (p.getCooldowns().isOnCooldown(p.getInventory().getItem(slot))
                || p.getCooldowns().isOnCooldown(p.getInventory().getItem(charge))) fail("still on cooldown");
        else {
            Vec3 look = Vec3.directionFromRotation((float) -Math.min(angle.dbl(), STEEPEST), p.getYRot());
            wait = CombatRules.ticks(chargeDelay);
            pearl = Ballistics.pearlPath(p.getEyePosition().subtract(0, 0.1, 0), look, CombatRules.carried(p), (from, to) -> {
                var hit = mc.level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
                return hit.getType() == HitResult.Type.MISS ? null : hit.getLocation();
            });
            if (Ballistics.chargeAim(pearl, wait + 1, p.getEyePosition(), CombatRules.carried(p)) == null) {
                fail("a block is in the way of the pearl");
                return;
            }
            flown = 0;
            throwAt(p, slot, look);
            begin(wait + 2);
        }
    }

    @Override
    void step(LocalPlayer p) {
        flown++;
        if (wait-- > 0) return;
        int slot = AnchorMacro.findInHotbar(p, Items.WIND_CHARGE);
        Vec3 aim = Ballistics.chargeAim(pearl, flown, p.getEyePosition(), CombatRules.carried(p));
        if (slot == AnchorMacro.NO_SLOT || aim == null) {
            fail("the wind charge cannot reach the pearl");
            return;
        }
        throwAt(p, slot, aim);
        end("thrown");
    }

    private void throwAt(LocalPlayer p, int slot, Vec3 look) {
        Rotations.silent(p, p.getEyePosition().add(look.scale(8)), 180);
        swap.to(p, slot);
        CombatRules.useHeld(p);
    }

    @Override void stopped() { pearl = null; }
}
