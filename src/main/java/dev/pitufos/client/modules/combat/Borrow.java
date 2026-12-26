package dev.pitufos.client.modules.combat;

import dev.pitufos.client.setting.BoolSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.Item;

/** An item that a module takes out of the inventory into the hotbar, with the click of a number key, and puts back the same way. */
final class Borrow {
    private int from = -1, to;
    private Item item;

    static BoolSetting whileMoving() {
        return new BoolSetting("While Moving", false)
            .desc("Also clicks your inventory while you walk. Nobody can do that by hand, so servers can detect it.");
    }

    /** Rule 2 in CLAUDE.md: inventory clicks only while the player stands still. */
    static boolean allowed(LocalPlayer p, boolean moving) {
        return p.containerMenu == p.inventoryMenu && p.inventoryMenu.getCarried().isEmpty()
            && (moving || p.onGround() && !p.isSprinting() && p.input.keyPresses.equals(Input.EMPTY));
    }

    /** Swaps an inventory slot with a hotbar slot. From 9 on both use the same numbers. */
    static void click(LocalPlayer p, int slot, int hotbar) {
        Minecraft.getInstance().gameMode.handleContainerInput(p.inventoryMenu.containerId, slot, hotbar, ContainerInput.SWAP, p);
    }

    /** Takes the item of inventory slot {@code slot} into the hand. False when no click is allowed now. */
    boolean take(LocalPlayer p, int slot, boolean moving) {
        if (!allowed(p, moving)) return false;
        from = slot;
        to = p.getInventory().getSelectedSlot();
        item = p.getInventory().getItem(slot).getItem();
        click(p, from, to);
        return true;
    }

    boolean pending() { return from != -1; }

    /** Puts everything back once a click is allowed; not in the tick of a use. Leaves the slots alone when the player sorted them. */
    void back(LocalPlayer p, boolean moving) {
        if (!pending() || !allowed(p, moving)) return;
        var held = p.getInventory().getItem(to);
        if (held.isEmpty() || held.is(item)) click(p, from, to);
        forget();
    }

    void forget() { from = -1; }
}
