package dev.pitufos.client.modules.combat;

import dev.pitufos.client.mixin.ContainerScreenAccessor;
import dev.pitufos.client.mixin.GameModeAccessor;
import dev.pitufos.client.module.Category;
import dev.pitufos.client.module.Module;
import dev.pitufos.client.setting.BoolSetting;
import dev.pitufos.client.setting.RangeSetting;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.Items;

public final class OverTotem extends Module {
    /** Longest wait for the server's answer: the client does not predict the swap, and a second one takes the totem out again. */
    private static final int STALL_TICKS = 20;
    /** The hotbar slot of this tick belongs to the totem. */
    private static boolean refilling;

    private final BoolSetting mainHand = add(new BoolSetting("Main Hand", true)
        .desc("Use the empty main hand when the offhand is taken. Off: offhand only."));
    private final BoolSetting refill = add(new BoolSetting("Hotbar Refill", false)
        .desc("Moves a totem from your hotbar to the offhand whenever that is empty. Your attack charge starts over, as with the F key."));
    private final RangeSetting refillDelay = add(CombatRules.ms("Refill Delay", 0, 500).desc("Random time before the totem moves."));

    private final SlotSwap swap = new SlotSwap();
    private int tick, refillAt = -1, askedAt = -STALL_TICKS;

    public OverTotem() {
        super("Over Totem", "Hover a totem to equip it in the offhand, or optionally in an empty main hand.", Category.COMBAT, "Crystal");
        refillDelay.visibleWhen(refill::on);
        // Every frame, right after vanilla updates the hovered slot: a tick would add up to 50 ms.
        ScreenEvents.AFTER_INIT.register((client, opened, width, height) -> {
            if (opened instanceof AbstractContainerScreen<?> screen && !(opened instanceof CreativeModeInventoryScreen)) {
                ScreenEvents.afterExtract(opened).register((s, graphics, mouseX, mouseY, delta) -> {
                    if (isEnabled()) equipHovered(screen);
                });
            }
        });
    }

    static boolean refilling() { return refilling; }

    @Override
    public void onDisable() {
        refilling = false;
        if (mc.player != null) swap.back(mc.player); else swap.forget();
    }

    /** Hotbar Refill: a slot change and the F key's packet, before the movement of this tick. */
    @Override
    public void onPreTick() {
        LocalPlayer p = mc.player;
        tick++;
        refilling = false;
        if (p == null) {
            swap.forget();
            return;
        }
        swap.back(p);
        if (!refill.on() || !p.getOffhandItem().isEmpty()) {
            refillAt = -1;
            askedAt = tick - STALL_TICKS;
            return;
        }
        if (tick - askedAt < STALL_TICKS || !AnchorMacro.canAct(p)) return;
        int slot = AnchorMacro.findInHotbar(p, Items.TOTEM_OF_UNDYING);
        if (slot == AnchorMacro.NO_SLOT) return;
        if (refillAt < 0) refillAt = tick + CombatRules.ticks(refillDelay);
        if (tick < refillAt) return;
        refillAt = -1;
        askedAt = tick;
        refilling = true;
        swap.to(p, slot);
        while (mc.options.keySwapOffhand.consumeClick()) {} // it would take the totem out again
        ((GameModeAccessor) mc.gameMode).pitufos$sendSlot();
        p.connection.send(new ServerboundPlayerActionPacket(ServerboundPlayerActionPacket.Action.SWAP_ITEM_WITH_OFFHAND, BlockPos.ZERO, Direction.DOWN));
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
