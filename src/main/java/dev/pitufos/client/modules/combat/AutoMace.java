package dev.pitufos.client.modules.combat;

import dev.pitufos.client.module.Category;
import dev.pitufos.client.module.Module;
import dev.pitufos.client.modules.misc.AntiBot;
import dev.pitufos.client.setting.*;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;

/**
 * While falling next to another player, pulls a mace out of the hotbar so the
 * smash attack is ready. Optionally switches back after landing.
 */
public class AutoMace extends Module {
    private final NumberSetting minHeight = add(new NumberSetting("Min Fall Height", 5.0, 1.5, 60.0, 0.5).suffix(" blocks")
        .desc("Fall distance required before the mace is pulled out."));
    private final NumberSetting range = add(new NumberSetting("Player Range", 5.0, 2.0, 12.0, 0.5).suffix(" blocks")
        .desc("A player must be at least this close."));
    private final BoolSetting onlyBelow = add(new BoolSetting("Only Below", false).desc("Only trigger when the player is below you."));
    private final BoolSetting ignoreTeam = add(new BoolSetting("Ignore Teammates", true));
    private final BoolSetting ignoreCreative = add(new BoolSetting("Ignore Creative", true));
    private final BoolSetting switchBack = add(new BoolSetting("Switch Back", true).desc("Return to the previous slot after landing."));
    private final NumberSetting backDelay = add(new NumberSetting("Switch Back Delay", 5, 0, 40, 1).suffix(" ticks"));
    private final BoolSetting notElytra = add(new BoolSetting("Ignore While Gliding", true));

    private int previousSlot = -1;
    private int landedTicks;

    public AutoMace() {
        super("AutoMace", "Pulls up a mace from your hotbar when falling next to a player.", Category.COMBAT, "Weapons");
        backDelay.visibleWhen(switchBack::on);
    }

    @Override public void onDisable() { previousSlot = -1; landedTicks = 0; }

    @Override public void onTick() {
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) return;

        if (previousSlot != -1 && p.onGround()) {
            // landed: give the smash a moment, then restore the old slot
            if (landedTicks++ >= backDelay.intValue() && switchBack.on()) {
                p.getInventory().setSelectedSlot(previousSlot);
                previousSlot = -1;
                landedTicks = 0;
            } else if (!switchBack.on()) {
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
        if (!hasTarget(p)) return;

        int slot = findMace(p);
        if (slot == -1) return;
        if (previousSlot == -1) previousSlot = p.getInventory().getSelectedSlot();
        p.getInventory().setSelectedSlot(slot);
    }

    private boolean hasTarget(LocalPlayer self) {
        double r2 = range.dbl() * range.dbl();
        for (Player other : mc.level.players()) {
            if (other == self || !other.isAlive() || other.isSpectator()) continue;
            if (ignoreCreative.on() && other.isCreative()) continue;
            if (ignoreTeam.on() && self.isAlliedTo(other)) continue;
            if (onlyBelow.on() && other.getY() >= self.getY()) continue;
            if (self.distanceToSqr(other) <= r2 && !AntiBot.isBot(other)) return true;
        }
        return false;
    }

    private int findMace(LocalPlayer p) {
        for (int i = 0; i < 9; i++) if (p.getInventory().getItem(i).is(Items.MACE)) return i;
        return -1;
    }
}
