package dev.pitufos.client.modules.combat;

import dev.pitufos.client.setting.KeybindSetting;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

/** One key per item: swaps to it, throws it where the player looks and goes back. */
public final class QuickThrow extends Combo {
    /** A key pressed while another sequence runs still counts for this many ticks. */
    private static final int LATE_TICKS = 4;

    /** What the pressed key throws, the first one found; null when no key waits. */
    private Item[] wanted;
    private int wait;

    public QuickThrow() {
        super("QuickThrow", "One key each to throw an ender pearl, a wind charge or a splash potion from your hotbar.", "Spear x Mace", false);
        key("Pearl Key", "Throws an ender pearl.", Items.ENDER_PEARL);
        key("Wind Charge Key", "Throws a wind charge.", Items.WIND_CHARGE);
        key("Potion Key", "Throws a splash or lingering potion, whatever its effect.", Items.SPLASH_POTION, Items.LINGERING_POTION);
        add(delay);
        addSwapBack();
    }

    private void key(String name, String description, Item... items) {
        add(new KeybindSetting(name, -1, this, () -> {
            if (!isEnabled()) return;
            wanted = items;
            wait = CombatRules.ticks(delay);
        })).desc(description);
    }

    @Override
    public void onPreTick() {
        if (wanted != null && (!ready(mc.player) || --wait < -LATE_TICKS)) wanted = null;
        super.onPreTick();
    }

    @Override
    void watch(LocalPlayer p) {
        if (wanted == null || wait >= 0) return;
        Item[] items = wanted;
        wanted = null;
        int slot = AnchorMacro.NO_SLOT;
        for (Item item : items) if (slot == AnchorMacro.NO_SLOT) slot = AnchorMacro.findInHotbar(p, item);
        if (slot == AnchorMacro.NO_SLOT) fail("no " + items[0].getDefaultInstance().getHoverName().getString() + " in your hotbar");
        else if (p.getCooldowns().isOnCooldown(p.getInventory().getItem(slot))) fail("still on cooldown");
        else {
            swap.to(p, slot);
            CombatRules.useHeld(p);
        }
    }

    @Override void step(LocalPlayer p) {}
}
