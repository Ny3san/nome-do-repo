package dev.pitufos.client.modules.combat;

import dev.pitufos.client.mixin.ContainerScreenAccessor;
import dev.pitufos.client.module.Category;
import dev.pitufos.client.module.Module;
import dev.pitufos.client.setting.BoolSetting;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.Items;

public final class OverTotem extends Module {
    private final BoolSetting mainHand = add(new BoolSetting("Main Hand", true)
        .desc("Use the empty main hand when the offhand is taken. Off: offhand only."));

    public OverTotem() {
        super("Over Totem", "Hover a totem to equip it in the offhand, or optionally in an empty main hand.", Category.COMBAT, "Crystal");
        // Every frame, right after vanilla updates the hovered slot: a tick would add up to 50 ms.
        ScreenEvents.AFTER_INIT.register((client, opened, width, height) -> {
            if (opened instanceof AbstractContainerScreen<?> screen && !(opened instanceof CreativeModeInventoryScreen)) {
                ScreenEvents.afterExtract(opened).register((s, graphics, mouseX, mouseY, delta) -> {
                    if (isEnabled()) equipHovered(screen);
                });
            }
        });
    }

    private void equipHovered(AbstractContainerScreen<?> screen) {
        var player = mc.player;
        if (player == null || mc.gameMode == null || !player.isAlive() || player.isSpectator()) return;
        var menu = screen.getMenu();
        if (menu != player.containerMenu || !menu.getCarried().isEmpty()) return;
        var access = (ContainerScreenAccessor) screen;
        if (access.pitufos$isQuickCrafting()) return;
        var slot = access.pitufos$hoveredSlot();
        if (slot == null || !slot.isActive() || slot.isFake() || !slot.mayPickup(player)
                || !slot.getItem().is(Items.TOTEM_OF_UNDYING)) return;
        var inventory = player.getInventory();
        // A totem already held in either hand should stay there.
        if (slot.container == inventory && (slot.getContainerSlot() == Inventory.SLOT_OFFHAND
                || slot.getContainerSlot() == inventory.getSelectedSlot())) return;
        int destination = player.getOffhandItem().isEmpty() ? Inventory.SLOT_OFFHAND
            : mainHand.on() && player.getMainHandItem().isEmpty() ? inventory.getSelectedSlot() : -1;
        if (destination < 0) return;
        if (slot.index < 0 || slot.index >= menu.slots.size() || menu.getSlot(slot.index) != slot) return;
        mc.gameMode.handleContainerInput(menu.containerId, slot.index, destination, ContainerInput.SWAP, player);
    }
}
