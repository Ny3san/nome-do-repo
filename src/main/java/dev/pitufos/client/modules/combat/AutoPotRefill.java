package dev.pitufos.client.modules.combat;

import dev.pitufos.client.module.Category;
import dev.pitufos.client.module.Module;
import dev.pitufos.client.setting.BoolSetting;
import dev.pitufos.client.setting.RangeSetting;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Fills the empty hotbar slots with splash potions while the player has the inventory open. */
public final class AutoPotRefill extends Module {
    private final BoolSetting onlyHealing = add(new BoolSetting("Only Healing", true).desc("Leaves other splash potions where they are."));
    private final RangeSetting delay = add(CombatRules.ms("Delay", 0, 500).desc("Random time before each potion."));

    private int tick, refillAt = -1;

    public AutoPotRefill() {
        super("AutoPotRefill", "Fills your empty hotbar slots with splash potions while your inventory is open.", Category.COMBAT, "Nether Pot");
    }

    @Override public void onDisable() { refillAt = -1; }

    @Override
    public void onPreTick() {
        LocalPlayer p = mc.player;
        tick++;
        int empty = AnchorMacro.NO_SLOT, stored = AnchorMacro.NO_SLOT;
        if (p != null && p.isAlive() && mc.gui.screen() instanceof InventoryScreen && p.inventoryMenu.getCarried().isEmpty()) {
            empty = CombatRules.find(p, 0, 9, ItemStack::isEmpty);
            stored = CombatRules.find(p, 9, 36, stack -> onlyHealing.on() ? AutoPot.splash(stack, MobEffects.INSTANT_HEALTH) : stack.is(Items.SPLASH_POTION));
        }
        if (empty == AnchorMacro.NO_SLOT || stored == AnchorMacro.NO_SLOT) {
            refillAt = -1;
            return;
        }
        if (refillAt < 0) refillAt = tick + CombatRules.ticks(delay);
        if (tick < refillAt) return;
        refillAt = -1;
        Borrow.click(p, stored, empty);
    }
}
