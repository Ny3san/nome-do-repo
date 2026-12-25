package dev.pitufos.client.modules.combat;

import dev.pitufos.client.setting.BoolSetting;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;

/**
 * Swaps to a better weapon for the player's own click and hits in the same tick. The server updates the attack values
 * after the hit, so it mixes the charge of the old weapon with the enchantments of the new one.
 */
public final class HitSwap extends Combo {
    private final BoolSetting axe = add(new BoolSetting("Axe On Shield", true).desc("Hits a shield that faces you with an axe."));
    private final BoolSetting smash = add(new BoolSetting("Mace Smash", true)
        .desc("While you fall more than 1.5 blocks, hits with the mace with the most Density."));
    private final BoolSetting breach = add(new BoolSetting("Breach Swap", true)
        .desc("Otherwise, hits with a mace with Breach, which goes through armor."));
    private final BoolSetting stunSlam = add(new BoolSetting("Stun Slam", false)
        .desc("After an axe hit on a shield, smashes with a mace in the next tick if you fall."));

    private Player target;

    public HitSwap() {
        super("HitSwap", "Your click hits with the best weapon in your hotbar for that moment.", "Spear x Mace", false);
        stunSlam.visibleWhen(axe::on);
        addSwapBack();
    }

    @Override
    void watch(LocalPlayer p) {
        if (p.getMainHandItem().has(DataComponents.PIERCING_WEAPON)) return;
        Player other = AutoShieldBreaker.crosshairPlayer(p);
        if (other == null) return;
        boolean shield = AutoShieldBreaker.shielded(p, other);
        int slot = shield ? axe.on() ? AutoShieldBreaker.findAxe(p) : AnchorMacro.NO_SLOT
            : AutoMace.canSmash(p) ? smash.on() ? mace(p, Enchantments.DENSITY, false) : AnchorMacro.NO_SLOT
            : breach.on() ? mace(p, Enchantments.BREACH, true) : AnchorMacro.NO_SLOT;
        boolean slam = shield && stunSlam.on() && slot != AnchorMacro.NO_SLOT;
        if (slot == AnchorMacro.NO_SLOT || slot == p.getInventory().getSelectedSlot() && !slam || !mc.options.keyAttack.consumeClick()) return;
        swap.to(p, slot);
        AutoShieldBreaker.hit(p, other);
        if (!slam) return;
        target = other;
        begin(1);
    }

    /** Stun Slam: the shield is down now. */
    @Override
    void step(LocalPlayer p) {
        int mace = mace(p, Enchantments.DENSITY, false);
        if (mace == AnchorMacro.NO_SLOT || !AutoMace.canSmash(p) || AutoShieldBreaker.crosshairPlayer(p) != target) {
            end("no smash possible");
            return;
        }
        swap.to(p, mace);
        AutoShieldBreaker.hit(p, target);
        end("smash sent");
    }

    @Override void stopped() { target = null; }

    /** The mace with the highest level of {@code key}, the held one among equals; with {@code needed} it must have it. */
    static int mace(LocalPlayer p, ResourceKey<Enchantment> key, boolean needed) {
        int best = AnchorMacro.NO_SLOT, most = needed ? 0 : -1, held = p.getInventory().getSelectedSlot();
        for (int n = 0; n < 9; n++) {
            int i = (held + n) % 9;
            ItemStack stack = p.getInventory().getItem(i);
            if (!stack.is(Items.MACE)) continue;
            int level = CombatRules.enchantment(stack, key);
            if (level <= most) continue;
            most = level;
            best = i;
        }
        return best;
    }
}
