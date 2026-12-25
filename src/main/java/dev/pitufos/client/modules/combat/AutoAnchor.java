package dev.pitufos.client.modules.combat;

import dev.pitufos.client.config.Friends;
import dev.pitufos.client.module.Category;
import dev.pitufos.client.module.Module;
import dev.pitufos.client.rotation.Rotations;
import dev.pitufos.client.setting.BoolSetting;
import dev.pitufos.client.setting.NumberSetting;
import dev.pitufos.client.setting.RangeSetting;
import java.util.function.Predicate;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Places, charges and detonates respawn anchors around the closest enemy, one click per tick. {@link SafeAnchor} covers
 * them when it is on, so it must run before this module in {@code ModuleManager}.
 */
public final class AutoAnchor extends Module {
    /** Longest wait for an anchor that may not explode yet, or for the server to remove a detonated one. */
    private static final int STALL_TICKS = 20;
    /** Longest wait for the next click before the slot goes back. */
    private static final int IDLE_TICKS = 10;

    private final NumberSetting range = add(new NumberSetting("Target Range", 8, 2, 12, 0.5).suffix(" blocks")
        .desc("Farthest enemy to use anchors on."));
    private final NumberSetting minDamage = add(new NumberSetting("Min Damage", 6, 0, 30, 0.5).suffix(" HP")
        .desc("Least damage an anchor must do to the enemy, after armor."));
    private final NumberSetting maxSelf = add(new NumberSetting("Max Self Damage", 8, 0, 30, 0.5).suffix(" HP")
        .desc("Most damage an anchor may do to you, after armor and the cover block of Safe Anchor."));
    private final BoolSetting antiSuicide = add(new BoolSetting("Anti Suicide", true).desc("Never uses an anchor that would kill you."));
    private final BoolSetting place = add(new BoolSetting("Place", true).desc("Off: only uses anchors that are already there."));
    private final RangeSetting placeDelay = add(CombatRules.ms("Place Delay", 0, 500).desc("Random wait before the next anchor."));
    private final RangeSetting chargeDelay = add(CombatRules.ms("Charge Delay", 0, 500).desc("Random wait before the glowstone."));
    private final RangeSetting explodeDelay = add(CombatRules.ms("Explode Delay", 0, 500).desc("Random wait before the detonating click."));
    private final BoolSetting onlyVulnerable = add(new BoolSetting("Only Vulnerable", false)
        .desc("Waits with the explosion while the enemy still takes no damage from the last one."));
    private final BoolSetting swapBack = add(new BoolSetting("Swap Back", true).desc("Returns to the previous slot afterwards."));

    private final SlotSwap swap = new SlotSwap();
    /** Tick of the last click, and the first tick for the next one. */
    private int tick, clickedAt, readyAt;
    /** Anchor that is left alone until {@link #skipUntil}: it was detonated, or it may not explode. */
    private BlockPos skipped;
    private int skipUntil, heldFor;
    private boolean aimed;

    public AutoAnchor() {
        super("AutoAnchor", "Places, charges and detonates anchors near an enemy. Turn Safe Anchor on too, to cover you. Waits while you hold right click.",
            Category.COMBAT, "Crystal");
        placeDelay.visibleWhen(place::on);
        addBindMode();
    }

    @Override
    public void onDisable() {
        putBack(mc.player);
        stopAiming();
        skipped = null;
    }

    private void putBack(LocalPlayer p) {
        if (p != null && swapBack.on()) swap.back(p); else swap.forget();
    }

    private void stopAiming() {
        if (aimed && !SafeAnchor.covering()) Rotations.clear();
        aimed = false;
    }

    @Override
    public void onPreTick() {
        LocalPlayer p = mc.player;
        tick++;
        // Anchors charge spawns in the Nether instead of exploding. Sneaking, a click would place a block.
        Player target = AnchorMacro.canAct(p) && !mc.options.keyUse.isDown() && !p.isShiftKeyDown() && mc.level.dimension() != Level.NETHER
            ? CombatRules.closest(p, range.dbl()) : null;
        if (target == null) {
            stopAiming();
            putBack(p);
            return;
        }
        if (swap.stolen(p)) swap.forget();
        if (tick - clickedAt > IDLE_TICKS) {
            stopAiming();
            putBack(p);
        }
        // Safe Anchor is at work, or another module aims.
        if (SafeAnchor.covering() || Rotations.silentActive() && !aimed || tick < readyAt) return;
        if (skipped != null && (tick >= skipUntil || AnchorMacro.chargeAt(skipped) == AnchorMacro.NO_ANCHOR)) skipped = null;

        BlockPos anchor = best(p, target, true, pos -> !pos.equals(skipped) && AnchorMacro.chargeAt(pos) != AnchorMacro.NO_ANCHOR
            && CombatRules.visiblePoint(p, pos, null) != null);
        if (anchor != null) {
            use(p, target, anchor);
            return;
        }
        int slot = AnchorMacro.findInHotbar(p, Items.RESPAWN_ANCHOR);
        if (!place.on() || slot == AnchorMacro.NO_SLOT || AnchorMacro.findInHotbar(p, Items.GLOWSTONE) == AnchorMacro.NO_SLOT) return;
        BlockPos spot = best(p, target, false, pos -> mc.level.getBlockState(pos).canBeReplaced()
            && CombatRules.clearPoint(p, pos, 0.51, hit -> pos.equals(CombatRules.spot(p, slot, hit))) != null);
        if (spot != null && CombatRules.place(p, swap, slot, spot, true)) clicked(chargeDelay);
    }

    private void use(LocalPlayer p, Player target, BlockPos anchor) {
        int charge = AnchorMacro.chargeAt(anchor);
        if (SafeAnchor.holds(p, anchor, charge)) {
            if (++heldFor > STALL_TICKS) skip(anchor);
            return;
        }
        heldFor = 0;
        if (charge > 0 && onlyVulnerable.on() && !CombatRules.vulnerable(p, target)) return;
        // Vanilla does not detonate while the other hand could still charge the anchor.
        int slot = charge == 0 ? AnchorMacro.findInHotbar(p, Items.GLOWSTONE)
            : p.getOffhandItem().is(Items.GLOWSTONE) ? AnchorMacro.NO_SLOT : AnchorMacro.explosionSlot(p, p.getInventory().getSelectedSlot());
        Predicate<BlockHitResult> onAnchor = hit -> hit.getBlockPos().equals(anchor);
        if (slot == AnchorMacro.NO_SLOT || !CombatRules.click(p, swap, slot, CombatRules.clearPoint(p, anchor, 0.49, onAnchor), onAnchor)) return;
        clicked(charge == 0 ? explodeDelay : placeDelay);
        if (charge > 0) skip(anchor); // it stands until the server answers
    }

    private void skip(BlockPos anchor) {
        skipped = anchor;
        skipUntil = tick + STALL_TICKS;
        heldFor = 0;
    }

    private void clicked(RangeSetting next) {
        aimed = true;
        clickedAt = tick;
        readyAt = tick + 1 + CombatRules.ticks(next);
    }

    /** Where an anchor hurts the target most within the limits; {@code works} is asked last. An anchor that {@code stands} has its cover already. */
    private BlockPos best(LocalPlayer p, Player target, boolean stands, Predicate<BlockPos> works) {
        BlockPos best = null, feet = p.blockPosition();
        double most = minDamage.dbl();
        int reach = (int) Math.ceil(p.blockInteractionRange());
        for (BlockPos at : BlockPos.betweenClosed(feet.offset(-reach, -reach, -reach), feet.offset(reach, reach + 1, reach))) {
            if (stands ? AnchorMacro.chargeAt(at) == AnchorMacro.NO_ANCHOR : !mc.level.getBlockState(at).canBeReplaced() || !touches(at)) continue;
            if (SafeAnchor.fullDamage(target, at) < most) continue; // no ray needed: cover only lowers it
            double damage = SafeAnchor.damage(target, at);
            if (damage < most || damage == most && best != null) continue;
            BlockPos pos = at.immutable();
            double self = SafeAnchor.fullDamage(p, pos);
            if (tooMuch(p, self)) self = SafeAnchor.coveredDamage(p, pos);
            if (tooMuch(p, self) || Friends.inBlastRange(mc.level, Vec3.atCenterOf(pos), SafeAnchor.BLAST) || !works.test(pos)) continue;
            most = damage;
            best = pos;
        }
        return best;
    }

    /** Some block next to {@code at} can be clicked to place there. */
    private static boolean touches(BlockPos at) {
        for (Direction side : Direction.values()) if (!mc.level.getBlockState(at.relative(side)).canBeReplaced()) return true;
        return false;
    }

    private boolean tooMuch(LocalPlayer p, double self) {
        return self > maxSelf.dbl() || antiSuicide.on() && self >= p.getHealth() + p.getAbsorptionAmount();
    }
}
