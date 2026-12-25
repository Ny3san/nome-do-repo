package dev.pitufos.client.modules.combat;

import dev.pitufos.client.rotation.Rotations;
import dev.pitufos.client.setting.NumberSetting;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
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
    private static final int LAND_TICKS = 15;
    /** Least health at once that only a potion gives. */
    private static final float POTION_STEP = 2;

    private final NumberSetting health = add(new NumberSetting("Health", 10, 1, 20, 0.5).suffix(" HP"));

    private float lowest;
    private int wait = -1;

    public AutoPot() {
        super("AutoPot", "Throws a splash potion of healing at your feet when your health is low.", "UHC", false);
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
        int slot = healing(p);
        Vec3 feet = p.position();
        if (slot == AnchorMacro.NO_SLOT || mc.level.clip(new ClipContext(feet.add(0, 0.1, 0), feet.subtract(0, SPLASH, 0), ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, p)).getType() == HitResult.Type.MISS) return; // it would break too far below
        wait = LAND_TICKS;
        Rotations.silent(p, p.getEyePosition().add(Vec3.directionFromRotation(89.9f, p.getYRot())), 180);
        swap.to(p, slot);
        CombatRules.useHeld(p);
    }

    private static int healing(LocalPlayer p) {
        for (int i = 0; i < 9; i++) {
            ItemStack stack = p.getInventory().getItem(i);
            var potion = stack.get(DataComponents.POTION_CONTENTS);
            if (!stack.is(Items.SPLASH_POTION) || potion == null) continue;
            for (var effect : potion.getAllEffects()) if (effect.is(MobEffects.INSTANT_HEALTH)) return i;
        }
        return AnchorMacro.NO_SLOT;
    }

    @Override void step(LocalPlayer p) {}
}
