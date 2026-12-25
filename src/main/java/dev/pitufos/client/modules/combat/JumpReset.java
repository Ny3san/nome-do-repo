package dev.pitufos.client.modules.combat;

import dev.pitufos.client.module.Category;
import dev.pitufos.client.module.Module;
import dev.pitufos.client.setting.BoolSetting;
import dev.pitufos.client.setting.ModeSetting;
import dev.pitufos.client.setting.NumberSetting;
import dev.pitufos.client.setting.RangeSetting;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

/** Jumps with the hit that knocks the player back, or measures how well the player does it. */
public final class JumpReset extends Module {
    private static final String AUTO = "Auto", TRAINING = "Training";
    /** Latest jump that is compared, in ticks, and how far off the crosshair an attacker still counts as looked at. */
    private static final int LATEST = 3, TARGET_DEGREES = 60;

    private final ModeSetting mode = add(new ModeSetting("Mode", AUTO, AUTO, TRAINING)
        .desc("Auto: jumps for you. Training: you jump, it shows how long before or after the hit."));
    private final RangeSetting delay = add(CombatRules.ms("Delay", 0, LATEST * 50)
        .desc("Random time after the hit. Above 0 you are usually in the air already, and nothing happens."));
    private final NumberSetting chance = add(CombatRules.chance().desc("How many of the hits you take make you jump."));
    private final BoolSetting onlyTargeting = add(new BoolSetting("Only When Targeting", false)
        .desc("Only jumps while you look at who hit you."));
    private final BoolSetting waterCheck = add(new BoolSetting("Water Check", true)
        .desc("Does not jump while you touch water."));

    private int tick, jumpAt = -1, hitTick = -1, jumpTick = -10;
    private boolean jumping;
    /** The player's own velocity at the end of the last tick: another one means the server sent knockback. */
    private Vec3 moved;

    public JumpReset() {
        super("JumpReset", "Jumps when a player or mob hits you on the ground, for less knockback.", Category.COMBAT, "Sword");
        delay.visibleWhen(() -> mode.is(AUTO));
        chance.visibleWhen(() -> mode.is(AUTO));
        onlyTargeting.visibleWhen(() -> mode.is(AUTO));
        waterCheck.visibleWhen(() -> mode.is(AUTO));
    }

    @Override public void onDisable() { jumpAt = hitTick = -1; }

    @Override
    public void onPreTick() {
        LocalPlayer p = mc.player;
        tick++;
        if (p == null || !AnchorMacro.playing(p)) {
            jumpAt = hitTick = -1;
            return;
        }
        if (hurtNow(p)) {
            if (!mode.is(AUTO)) hitTick = tick;
            else if ((!waterCheck.on() || !p.isInWater()) && (!onlyTargeting.on()
                    || CombatRules.angle(p, p.getLastDamageSource().getEntity().getBoundingBox().getCenter()) <= TARGET_DEGREES)
                    && CombatRules.roll(chance)) jumpAt = tick + CombatRules.ticks(delay);
        }
        if (jumpAt != tick) return;
        jumpAt = -1;
        if (p.onGround()) KeyTaps.jump = 1;
    }

    /** Training: compares the tick of the jump key with the tick of the hit. */
    @Override
    public void onTick() {
        LocalPlayer p = mc.player;
        if (p == null) return;
        moved = p.getDeltaMovement();
        boolean was = jumping;
        jumping = p.input.keyPresses.jump();
        if (jumping && !was) jumpTick = tick;
        if (hitTick < 0 || !mode.is(TRAINING)) return;
        String result = verdict(jumpTick - hitTick);
        if (result == null && tick - hitTick < LATEST) return;
        mc.player.sendOverlayMessage(Component.literal("Jump Reset: " + (result == null ? "no jump" : result)));
        hitTick = -1;
    }

    /** What a jump this many ticks after the hit is called; null outside the compared range of -1 to +3. */
    static String verdict(int offset) {
        if (offset < -1 || offset > LATEST) return null;
        return offset == 0 ? "perfect" : offset < 0 ? "early (-50 ms)" : "late (+" + offset * 50 + " ms)";
    }

    /** A hit with knockback arrived since the last tick. */
    // Not "pushed upwards": someone who landed a tick ago is still in the air for the server, which then sends no lift.
    private boolean hurtNow(LocalPlayer p) {
        DamageSource source = p.getLastDamageSource();
        return p.hurtTime > 0 && p.hurtTime == p.hurtDuration && p.onGround() && p.getDeltaMovement() != moved
            && source != null && source.getEntity() instanceof LivingEntity && !source.is(DamageTypeTags.IS_EXPLOSION);
    }
}
