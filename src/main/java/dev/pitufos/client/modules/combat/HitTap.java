package dev.pitufos.client.modules.combat;

import dev.pitufos.client.module.Category;
import dev.pitufos.client.module.Module;
import dev.pitufos.client.setting.BoolSetting;
import dev.pitufos.client.setting.NumberSetting;
import dev.pitufos.client.setting.RangeSetting;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;

/** Taps a movement key after the player's own hits on players. */
abstract class HitTap extends Module {
    private final RangeSetting hold, reaction;
    private final NumberSetting chance;
    private final BoolSetting onlyVulnerable;
    private int reactIn;

    HitTap(String name, String description, String key, int holdMs, boolean onlySprinting) {
        super(name, description, Category.COMBAT, "Sword");
        hold = add(new RangeSetting("Hold Length", holdMs, holdMs, 50, 500).suffix(" ms")
            .desc(key + " for a random time in this range."));
        reaction = add(CombatRules.ms("Reaction", 0, 500)
            .desc("Random time after the hit before it starts."));
        chance = add(CombatRules.chance().desc("How many of your hits start it."));
        onlyVulnerable = add(new BoolSetting("Only Vulnerable", true)
            .desc("Skips hits that deal no damage because the last one was too recent."));
        AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            if (isEnabled() && player == mc.player && entity instanceof Player target && (!onlySprinting || player.isSprinting())
                    && (!onlyVulnerable.on() || CombatRules.vulnerable(mc.player, target)) && CombatRules.roll(chance)) {
                reactIn = CombatRules.ticks(reaction);
                if (reactIn == 0) tap(CombatRules.ticks(hold));
            }
            return InteractionResult.PASS;
        });
    }

    /** Taps the key for this many ticks; 0 lets go of it. */
    abstract void tap(int ticks);

    @Override
    public void onPreTick() {
        if (reactIn > 0 && --reactIn == 0) tap(CombatRules.ticks(hold));
    }

    @Override
    public void onDisable() {
        reactIn = 0;
        tap(0);
    }
}
