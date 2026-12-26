package dev.pitufos.client.modules.combat;

import dev.pitufos.client.setting.BoolSetting;
import java.util.List;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Holder;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.Items;

/** Throws strength and speed at the player's feet when they run out, from the hotbar or straight from the inventory. */
public final class MacePot extends Combo {
    private static final List<Holder<MobEffect>> EFFECTS = List.of(MobEffects.STRENGTH, MobEffects.SPEED);

    private final BoolSetting fromInventory = add(new BoolSetting("From Inventory", true)
        .desc("Without the potion in your hotbar, takes it from your inventory for the throw."));
    private final BoolSetting moving = add(Borrow.whileMoving());
    private final BoolSetting autoDisable = add(new BoolSetting("Auto Disable", false).desc("Switches the module off once you have both effects."));

    private final Borrow borrow = new Borrow();
    private boolean inHand;
    /** Ticks until a thrown potion has to have worked. */
    private int rest;

    public MacePot() {
        super("MacePot", "Throws strength and speed potions at your feet when you have a mace and the effect ran out.", "Nether Pot", false);
        moving.visibleWhen(fromInventory::on);
        add(delay);
        delay.desc("Random time between two potions, besides the flight.");
        addSwapBack();
    }

    @Override
    public void onPreTick() {
        LocalPlayer p = mc.player;
        if (rest > 0) rest--;
        if (p == null) borrow.forget();
        else if (borrow.pending() && !inHand && AnchorMacro.canAct(p)) {
            borrow.back(p, moving.on()); // the tick after the throw
            return;
        }
        super.onPreTick();
    }

    @Override
    void watch(LocalPlayer p) {
        if (rest > 0) return;
        if (autoDisable.on() && EFFECTS.stream().allMatch(p::hasEffect)) {
            setEnabled(false);
            return;
        }
        if (AnchorMacro.findInHotbar(p, Items.MACE) == AnchorMacro.NO_SLOT || AutoPot.tooHigh(p)) return;
        for (Holder<MobEffect> effect : EFFECTS) {
            if (p.hasEffect(effect)) continue;
            int slot = CombatRules.find(p, 0, 9, stack -> AutoPot.splash(stack, effect));
            if (slot != AnchorMacro.NO_SLOT) {
                pot(p, slot);
                return;
            }
            int stored = fromInventory.on() ? CombatRules.find(p, 9, 36, stack -> AutoPot.splash(stack, effect)) : AnchorMacro.NO_SLOT;
            if (stored == AnchorMacro.NO_SLOT || !borrow.take(p, stored, moving.on())) continue;
            inHand = true;
            begin(2);
            return;
        }
    }

    @Override
    void step(LocalPlayer p) {
        pot(p, p.getInventory().getSelectedSlot());
        end("thrown");
    }

    private void pot(LocalPlayer p, int slot) {
        rest = AutoPot.LAND_TICKS + CombatRules.ticks(delay);
        AutoPot.throwDown(p, swap, slot);
    }

    @Override void stopped() { inHand = false; }

    @Override
    public void onDisable() {
        super.onDisable();
        if (mc.player != null) borrow.back(mc.player, moving.on());
        borrow.forget(); // when no click was allowed
    }
}
