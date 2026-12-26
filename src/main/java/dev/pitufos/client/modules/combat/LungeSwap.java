package dev.pitufos.client.modules.combat;

import dev.pitufos.client.setting.BoolSetting;
import dev.pitufos.client.setting.NumberSetting;
import dev.pitufos.client.setting.RangeSetting;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.enchantment.Enchantments;

/** Swaps to a Lunge spear and jabs in the same tick. How far the lunge goes is up to the server and the enchantment. */
public final class LungeSwap extends Combo {
    /** {@code lunge.json}: a hungrier player does not lunge. */
    private static final int MIN_FOOD = 7;
    /** Longer than the slowest weapon needs to charge. */
    private static final int CHARGE_TICKS = 40;
    /** Ticks a swap costs, because it starts the charge over. */
    private static final int SWAP_TICKS = 2;
    private static final double BASE_ATTACK_SPEED = 4;
    /** The server takes a jab 5 ticks before the full charge; one tick is left for uneven packets. */
    private static final int EARLY = 4;

    private final RangeSetting lungeDelay = add(CombatRules.ms("Lunge Delay", 0, 1000));
    private final BoolSetting fastCharge = add(new BoolSetting("Fast Charge", true));
    private final BoolSetting mace = add(new BoolSetting("Mace Hit", false));
    private final NumberSetting window = add(new NumberSetting("Mace Timeout", 1000, 50, 2000, 50).suffix(" ms"));

    private boolean lunged;
    private int waitTicks;

    public LungeSwap() {
        super("LungeSwap", "The bind swaps to your Lunge spear and jabs, which throws you forward.", "Spear x Mace", true);
        lungeDelay.desc("Random time between the key and the lunge. 0 lunges at once, or as soon as the server takes the jab, 200 ms before the attack is fully charged.");
        fastCharge.desc("Holds your fastest hotbar item while the attack charges, if that is quicker. It is not used up.");
        mace.desc("After the lunge, smashes the player you aim at once you fall far enough.");
        window.desc("Time after the lunge in which the smash may happen.").visibleWhen(mace::on);
        addSwapBack();
    }

    /** Pressing again during the charge lines up the next lunge; the wait for a mace hit gives way to it. */
    @Override
    public void onKeybind() {
        if (lunged) end("pressed again");
        super.onKeybind();
    }

    @Override void stopped() { lunged = false; }

    @Override
    void watch(LocalPlayer p) {
        if (findSpear(p) == AnchorMacro.NO_SLOT) fail("no spear with Lunge in your hotbar");
        else if (p.isPassenger() || p.isFallFlying() || p.isInWater()) fail("no lunge while riding, gliding or in water");
        else if (p.getFoodData().getFoodLevel() < MIN_FOOD && !p.isCreative()) fail("too hungry to lunge");
        else {
            lunged = false;
            waitTicks = CombatRules.ticks(lungeDelay);
            begin(waitTicks + CHARGE_TICKS);
            step(p);
        }
    }

    @Override
    void step(LocalPlayer p) {
        if (lunged) {
            if (AutoMace.smash(p, swap, p.fallDistance)) end("mace hit sent");
            return;
        }
        int slot = findSpear(p);
        ItemStack spear = slot == AnchorMacro.NO_SLOT ? ItemStack.EMPTY : p.getInventory().getItem(slot);
        var weapon = spear.get(DataComponents.PIERCING_WEAPON);
        if (weapon == null) {
            fail("the spear is gone");
            return;
        }
        if (waitTicks-- > 0 || p.cannotAttackWithItem(spear, EARLY)) {
            // The charge so far in ticks; the client learns the speed of the held item only from the server, so that comes from the item.
            double left = chargeTicks(p.getMainHandItem()) - p.getAttackStrengthScale(0) * p.getCurrentItemAttackStrengthDelay() - EARLY;
            int fast = findFast(p);
            if (fastCharge.on() && chargeTicks(p.getInventory().getItem(fast)) + SWAP_TICKS < left) swap.to(p, fast);
            return;
        }
        swap.to(p, slot);
        while (mc.options.keyAttack.consumeClick()) {} // one hit per tick
        mc.gameMode.piercingAttack(weapon);
        p.swing(InteractionHand.MAIN_HAND);
        lunged = true;
        if (mace.on()) state("lunged, waiting for the fall", CombatRules.ticks(window));
        else end("lunged");
    }

    private static int findSpear(LocalPlayer p) {
        for (int i = 0; i < 9; i++) {
            ItemStack stack = p.getInventory().getItem(i);
            if (stack.is(ItemTags.SPEARS) && CombatRules.enchantment(stack, Enchantments.LUNGE) > 0) return i;
        }
        return AnchorMacro.NO_SLOT;
    }

    private static int findFast(LocalPlayer p) {
        int best = 0;
        for (int i = 1; i < 9; i++) if (chargeTicks(p.getInventory().getItem(i)) < chargeTicks(p.getInventory().getItem(best))) best = i;
        return best;
    }

    /** How long the attack charges while {@code stack} is in hand. */
    private static double chargeTicks(ItemStack stack) {
        double speed = BASE_ATTACK_SPEED;
        for (var entry : stack.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY).modifiers())
            if (entry.attribute().is(Attributes.ATTACK_SPEED)) speed += entry.modifier().amount();
        return 20 / speed;
    }
}
