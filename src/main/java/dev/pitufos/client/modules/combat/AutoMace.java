package dev.pitufos.client.modules.combat;

import dev.pitufos.client.config.Friends;
import dev.pitufos.client.module.Category;
import dev.pitufos.client.module.Module;
import dev.pitufos.client.modules.misc.AntiBot;
import dev.pitufos.client.rotation.Rotations;
import dev.pitufos.client.setting.*;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;

/**
 * While falling next to another player, swaps to a hotbar mace and smashes in the same tick.
 * With Auto Hit Off it only pulls the mace out, and switches back after landing.
 */
public class AutoMace extends Module {
    private static final String OFF = "Off", CROSSHAIR = "Crosshair", SILENT = "Silent Aim";
    /** Longest immunity after a hit; a second smash in it would be wasted. */
    private static final int REST_TICKS = 10;

    private final HeaderSetting hTrigger = add(new HeaderSetting("Trigger"));
    private final NumberSetting minHeight = add(new NumberSetting("Min Fall Height", 2.0, 1.5, 60.0, 0.5).suffix(" blocks")
        .desc("Fall distance required before the mace is pulled out."));
    private final NumberSetting range = add(new NumberSetting("Player Range", 5.0, 2.0, 12.0, 0.5).suffix(" blocks")
        .desc("A player must be at least this close."));
    private final BoolSetting onlyBelow = add(new BoolSetting("Only Below", false).desc("Only trigger when the player is below you."));
    private final HeaderSetting hHit = add(new HeaderSetting("Hit"));
    private final ModeSetting autoHit = add(new ModeSetting("Auto Hit", SILENT, OFF, CROSSHAIR, SILENT)
        .desc("Swaps to the mace and smashes in the same tick, first with an axe on a shield. Off: only pulls out the mace. Crosshair: the player you aim at. Silent Aim: turns to the closest one in Player Range."));
    private final HeaderSetting hIgnore = add(new HeaderSetting("Ignore"));
    private final BoolSetting ignoreTeam = add(new BoolSetting("Ignore Teammates", true));
    private final BoolSetting ignoreCreative = add(new BoolSetting("Ignore Creative", true));
    private final BoolSetting notElytra = add(new BoolSetting("Ignore While Gliding", true));
    private final HeaderSetting hAfterLanding = add(new HeaderSetting("After Landing"));
    private final BoolSetting switchBack = add(new BoolSetting("Switch Back", true).desc("Return to the previous slot after landing."));
    private final RangeSetting backDelay = add(CombatRules.ms("Switch Back Delay", 250, 2000));

    /** {@code MaceItem.canSmashAttack}: at or below this fall a mace hits like any weapon. */
    static final double SMASH_FALL = 1.5;

    private int previousSlot = -1;
    private int landedTicks, waitTicks, rest;
    private final SlotSwap swap = new SlotSwap();
    private boolean aimed;

    public AutoMace() {
        super("AutoMace", "Smashes the player below you while you fall, and stuns a shield with an axe first.", Category.COMBAT, "Spear x Mace");
        backDelay.visibleWhen(switchBack::on);
    }

    @Override public void onDisable() {
        previousSlot = -1;
        landedTicks = rest = 0;
        if (mc.player != null) swap.back(mc.player); else swap.forget();
        stopAiming();
    }

    @Override public void onPreTick() {
        LocalPlayer p = mc.player;
        if (rest > 0) rest--;
        if (p == null || mc.level == null) {
            swap.forget();
            return;
        }
        swap.back(p);
        if (autoHit.is(OFF) || rest > 0 || !AnchorMacro.canAct(p) || p.onGround() || p.isFallFlying() || p.fallDistance < minHeight.dbl()
                || AnchorMacro.findInHotbar(p, Items.MACE) == AnchorMacro.NO_SLOT) {
            stopAiming();
            return;
        }
        if (autoHit.is(SILENT)) {
            Player target = closest(p);
            if (target == null) {
                stopAiming();
                return;
            }
            aimed = true;
            if (!SilentAura.lock(p, target, 180)) return;
        }
        if (smash(p, swap, p.fallDistance)) {
            rest = REST_TICKS;
            stopAiming();
        }
    }

    private void stopAiming() {
        if (aimed) Rotations.clear();
        aimed = false;
    }

    @Override public void onTick() {
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null || p.isUsingItem() || Combo.busy() || swap.pending() || !autoHit.is(OFF)) return; // a swap would end a spear charge

        if (previousSlot != -1 && p.onGround()) {
            // landed: give the smash a moment, then restore the old slot
            // Without the mace in hand, the player already picked another slot.
            if (switchBack.on() && p.getMainHandItem().is(Items.MACE)) {
                if (landedTicks == 0) waitTicks = CombatRules.ticks(backDelay);
                if (landedTicks++ < waitTicks) return;
                p.getInventory().setSelectedSlot(previousSlot);
                previousSlot = -1;
                landedTicks = 0;
            } else {
                previousSlot = -1;
                landedTicks = 0;
            }
            return;
        }
        landedTicks = 0;

        if (p.onGround() || p.isInWater() || p.onClimbable() || p.getAbilities().flying) return;
        if (notElytra.on() && p.isFallFlying()) return;
        if (p.fallDistance < minHeight.dbl()) return;
        if (p.getInventory().getSelectedSlot() >= 0 && p.getMainHandItem().is(Items.MACE)) return;
        if (closest(p) == null) return;

        int slot = HitSwap.mace(p, Enchantments.DENSITY, false);
        if (slot == -1) return;
        if (previousSlot == -1) previousSlot = p.getInventory().getSelectedSlot();
        p.getInventory().setSelectedSlot(slot);
    }

    private Player closest(LocalPlayer self) {
        double r2 = range.dbl() * range.dbl();
        Player best = null;
        for (Player other : mc.level.players()) {
            if (other == self || !other.isAlive() || other.isSpectator() || Friends.has(other)) continue;
            if (ignoreCreative.on() && other.isCreative()) continue;
            if (ignoreTeam.on() && self.isAlliedTo(other)) continue;
            if (onlyBelow.on() && other.getY() >= self.getY()) continue;
            double d2 = self.distanceToSqr(other);
            if (d2 > r2 || AntiBot.isBot(other) || autoHit.is(SILENT) && !self.hasLineOfSight(other)) continue;
            r2 = d2;
            best = other;
        }
        return best;
    }

    static boolean canSmash(LocalPlayer p) { return p.fallDistance > SMASH_FALL && !p.isFallFlying(); }

    /** The shield the axe hit last. An id, because a player keeps its whole world in memory. */
    private static int axedId = -1, axedAt;

    /**
     * Smashes the enemy under the crosshair with the best hotbar mace, or first breaks their shield with an axe: a blocked
     * smash is lost. True once the smash is sent; until then the caller asks again every tick.
     */
    static boolean smash(LocalPlayer p, SlotSwap swap, double fallen) {
        int mace = HitSwap.mace(p, Enchantments.DENSITY, false);
        if (mace == AnchorMacro.NO_SLOT || fallen <= SMASH_FALL || p.isFallFlying()) return false;
        Player target = AutoShieldBreaker.crosshairPlayer(p);
        if (target == null) return false;
        // The client shows the shield for one more round trip after the axe hit.
        int since = p.tickCount - axedAt;
        boolean broken = target.getId() == axedId && since >= 0 && since <= CombatRules.late(p);
        int axe = broken || !AutoShieldBreaker.shielded(p, target) ? AnchorMacro.NO_SLOT : AutoShieldBreaker.findAxe(p);
        swap.to(p, axe == AnchorMacro.NO_SLOT ? mace : axe);
        AutoShieldBreaker.hit(p, target);
        if (axe == AnchorMacro.NO_SLOT) return true;
        axedId = target.getId();
        axedAt = p.tickCount;
        return false;
    }
}
