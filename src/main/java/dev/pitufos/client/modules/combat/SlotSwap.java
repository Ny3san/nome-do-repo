package dev.pitufos.client.modules.combat;

import net.minecraft.client.player.LocalPlayer;

/** A hotbar swap that can be undone, unless the player picked another slot meanwhile. */
final class SlotSwap {
    private int before = -1, used;

    void to(LocalPlayer p, int slot) {
        int now = p.getInventory().getSelectedSlot();
        if (now == slot) return;
        if (before == -1) before = now;
        used = slot;
        p.getInventory().setSelectedSlot(slot);
    }

    boolean pending() { return before != -1; }

    /** The player left the slot this swap selected. */
    boolean stolen(LocalPlayer p) { return pending() && !OverTotem.refilling() && p.getInventory().getSelectedSlot() != used; }

    void back(LocalPlayer p) {
        if (OverTotem.refilling()) return; // the totem borrows the slot: the next tick goes back
        if (pending() && !stolen(p)) p.getInventory().setSelectedSlot(before);
        forget();
    }

    void forget() { before = -1; }
}
