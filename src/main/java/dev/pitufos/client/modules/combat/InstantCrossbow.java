package dev.pitufos.client.modules.combat;

import dev.pitufos.client.module.Category;
import dev.pitufos.client.module.Module;
import dev.pitufos.client.setting.BoolSetting;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Takes a loaded crossbow in hand and puts it away after the shot. No {@link Combo}: totems must keep working while it is out. */
public final class InstantCrossbow extends Module {
    private final BoolSetting fromInventory = add(new BoolSetting("From Inventory", true)
        .desc("Without a loaded crossbow in your hotbar, takes one from your inventory."));
    private final BoolSetting moving = add(Borrow.whileMoving());

    private final SlotSwap swap = new SlotSwap();
    private final Borrow borrow = new Borrow();
    private boolean pressed, out;

    public InstantCrossbow() {
        super("InstantCrossbow", "The bind takes your loaded crossbow in hand. It goes back after the shot, or when you press again.", Category.COMBAT, "UHC");
        moving.visibleWhen(fromInventory::on);
    }

    @Override
    public void onKeybind() {
        setEnabled(true);
        pressed = true;
    }

    @Override
    public void onDisable() {
        pressed = out = false;
        if (mc.player != null) {
            swap.back(mc.player);
            borrow.back(mc.player, moving.on());
        } else swap.forget();
        borrow.forget(); // when no click was allowed
    }

    @Override
    public void onPreTick() {
        LocalPlayer p = mc.player;
        boolean press = pressed;
        pressed = false;
        if (p == null) {
            onDisable();
            return;
        }
        if (!AnchorMacro.canAct(p)) return;
        if (out) {
            if (!press && !swap.stolen(p) && (borrow.pending() || swap.pending()) && loaded(p.getMainHandItem())) return;
            press = out = false;
            swap.back(p);
        }
        if (borrow.pending()) borrow.back(p, moving.on());
        else if (press) take(p);
    }

    private void take(LocalPlayer p) {
        int slot = CombatRules.find(p, 0, 9, InstantCrossbow::loaded);
        int stored = slot == AnchorMacro.NO_SLOT && fromInventory.on() ? CombatRules.find(p, 9, 36, InstantCrossbow::loaded) : AnchorMacro.NO_SLOT;
        if (slot != AnchorMacro.NO_SLOT) swap.to(p, slot);
        else if (stored == AnchorMacro.NO_SLOT) tell("no loaded crossbow");
        else if (!borrow.take(p, stored, moving.on())) tell("stand still to take it from your inventory");
        out = swap.pending() || borrow.pending();
    }

    private void tell(String why) {
        mc.player.sendOverlayMessage(Component.literal(displayName + ": " + why));
    }

    private static boolean loaded(ItemStack stack) {
        var arrows = stack.get(DataComponents.CHARGED_PROJECTILES);
        return stack.is(Items.CROSSBOW) && arrows != null && !arrows.isEmpty();
    }
}
