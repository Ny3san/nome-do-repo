package dev.pitufos.client.modules.combat;

import dev.pitufos.client.setting.BoolSetting;
import dev.pitufos.client.setting.RangeSetting;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Player;

/** Hits the player under the crosshair. The player aims. */
public final class Triggerbot extends AutoHit {
    private final RangeSetting reaction = add(CombatRules.ms("Reaction", 0, 500)
        .desc("Random time after your crosshair reaches a player."));
    private final BoolSetting secondHit = add(new BoolSetting("Let Them Hit First", false)
        .desc("Waits until you were hit since you started aiming at this player."));

    private Player seen;
    private boolean onTarget, struck;
    private int reactAt;

    public Triggerbot() {
        super("Triggerbot", "Hits the player under your crosshair at once.");
        addHitRules();
        addBindMode();
    }

    @Override
    Player target(LocalPlayer p) {
        Player target = AutoShieldBreaker.crosshairPlayer(p);
        if (p.hurtTime > 0 && p.hurtTime == p.hurtDuration) struck = true;
        if (target == null) {
            onTarget = false;
            return null;
        }
        if (target != seen) {
            seen = target;
            onTarget = struck = false;
        }
        if (!onTarget) {
            onTarget = true;
            reactAt = tick + CombatRules.ticks(reaction);
        }
        return tick >= reactAt && (!secondHit.on() || struck) ? target : null;
    }

    @Override
    void idle() {
        seen = null;
        onTarget = struck = false;
    }
}
