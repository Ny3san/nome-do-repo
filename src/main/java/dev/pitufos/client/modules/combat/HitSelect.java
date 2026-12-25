package dev.pitufos.client.modules.combat;

import dev.pitufos.client.module.Category;
import dev.pitufos.client.module.Module;
import dev.pitufos.client.setting.BoolSetting;
import dev.pitufos.client.setting.NumberSetting;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Player;

/** Drops the player's clicks on opponents whose hit would be wasted. Must run before the modules that take those clicks. */
public final class HitSelect extends Module {
    private final BoolSetting onlyVulnerable = add(new BoolSetting("Only Vulnerable", true)
        .desc("Drops clicks while the opponent still takes no damage from the last hit."));
    private final BoolSetting crits = add(new BoolSetting("Wait For Crits", false)
        .desc("In a jump, drops clicks until you fall."));
    private final NumberSetting chance = add(CombatRules.chance().desc("How many of those clicks are dropped."));

    public HitSelect() {
        super("HitSelect", "Your clicks on a player only go through when the hit counts.", Category.COMBAT, "Sword");
    }

    @Override
    public void onPreTick() {
        LocalPlayer p = mc.player;
        if (!AnchorMacro.canAct(p)) return;
        Player target = AutoShieldBreaker.crosshairPlayer(p);
        if (target == null || !(onlyVulnerable.on() && !CombatRules.vulnerable(p, target) || crits.on() && !critOrGround(p))
            || !CombatRules.roll(chance)) return;
        while (mc.options.keyAttack.consumeClick()) {}
    }

    /** False only on the way up: a hit there is no critical one, and waiting for the fall makes it one. */
    static boolean critOrGround(LocalPlayer p) {
        return p.onGround() || p.fallDistance > 0 || p.isInWater() || p.onClimbable() || p.isPassenger() || p.getAbilities().flying;
    }
}
