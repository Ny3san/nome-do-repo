package dev.pitufos.client.modules.combat;

import dev.pitufos.client.rotation.Rotations;
import dev.pitufos.client.setting.NumberSetting;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Throws a healing splash potion at the player's feet. */
public final class AutoPot extends Combo {
    /** A splash reaches this far. */
    private static final double SPLASH = 4;
    /** Longest wait for a thrown potion to heal before the next one. */
    static final int LAND_TICKS = 15;
    /** Least health at once that only a potion gives. */
    private static final float POTION_STEP = 2;

    private final NumberSetting health = add(new NumberSetting("Health", 10, 1, 20, 0.5).suffix(" HP"));

    private float lowest;
    private int wait = -1;

    public AutoPot() {
        super("AutoPot", "Throws a splash potion of healing at your feet when your health is low.", "Nether Pot", false);
        health.desc("Throws at this health or below. One heart is 2 HP.");
        delay.desc("Random time after your health gets that low.");
        add(delay);
        addSwapBack();
    }

    @Override
    void watch(LocalPlayer p) {
        if (p.getHealth() > health.dbl()) {
            wait = -1;
            return;
        }
        // The last potion healed, but not enough. Regeneration comes in smaller steps.
        if (wait < 0 || p.getHealth() >= lowest + POTION_STEP) wait = CombatRules.ticks(delay);
        lowest = p.getHealth();
        if (wait > 0) {
            wait--;
            return;
        }
        int slot = CombatRules.find(p, 0, 9, stack -> splash(stack, MobEffects.INSTANT_HEALTH));
        if (slot == AnchorMacro.NO_SLOT || tooHigh(p)) return;
        wait = LAND_TICKS;
        throwDown(p, swap, slot);
    }

    /** The potion would break too far below. */
    static boolean tooHigh(LocalPlayer p) {
        Vec3 feet = p.position();
        return mc.level.clip(new ClipContext(feet.add(0, 0.1, 0), feet.subtract(0, SPLASH, 0), ClipContext.Block.COLLIDER,
            ClipContext.Fluid.NONE, p)).getType() == HitResult.Type.MISS;
    }

    static void throwDown(LocalPlayer p, SlotSwap swap, int slot) {
        Rotations.silent(p, p.getEyePosition().add(Vec3.directionFromRotation(89.9f, p.getYRot())), 180);
        swap.to(p, slot);
        CombatRules.useHeld(p);
    }

    static boolean splash(ItemStack stack, Holder<MobEffect> wanted) {
        var potion = stack.get(DataComponents.POTION_CONTENTS);
        if (!stack.is(Items.SPLASH_POTION) || potion == null) return false;
        for (var effect : potion.getAllEffects()) if (effect.is(wanted)) return true;
        return false;
    }

    @Override void step(LocalPlayer p) {}
}
