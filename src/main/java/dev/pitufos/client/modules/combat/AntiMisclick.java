package dev.pitufos.client.modules.combat;

import dev.pitufos.client.module.Category;
import dev.pitufos.client.module.Module;
import dev.pitufos.client.setting.BoolSetting;
import java.util.Set;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;

/** Swallows right clicks of the player that cost a fight. Nothing is sent for them. Clicks of the other modules pass. */
public final class AntiMisclick extends Module {
    private static final Set<Item> FIGHT = Set.of(Items.MACE, Items.TRIDENT, Items.END_CRYSTAL, Items.OBSIDIAN, Items.RESPAWN_ANCHOR,
        Items.GLOWSTONE, Items.TOTEM_OF_UNDYING);

    private final BoolSetting chest = add(new BoolSetting("Ender Chest", true)
        .desc("Does not open ender chests while you hold a weapon, a totem or something for crystals and anchors."));
    private final BoolSetting glowstone = add(new BoolSetting("Loose Glowstone", true)
        .desc("Glowstone in your hand only goes into respawn anchors, never on the ground."));
    private final BoolSetting charge = add(new BoolSetting("Double Charge", true)
        .desc("Does not charge an anchor that already has a charge: one is enough."));

    public AntiMisclick() {
        super("AntiMisclick", "Blocks right clicks that go wrong in a crystal fight.", Category.COMBAT, "Crystal");
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> isEnabled() && level.isClientSide() && player == mc.player
            && !CombatRules.clicking && wrong(player, player.getItemInHand(hand), hit) ? InteractionResult.FAIL : InteractionResult.PASS);
    }

    private boolean wrong(Player p, ItemStack held, BlockHitResult hit) {
        // Sneaking puts the held block against it instead.
        if (!p.isShiftKeyDown() && mc.level.getBlockState(hit.getBlockPos()).is(Blocks.ENDER_CHEST)) return chest.on() && fights(held);
        if (!held.is(Items.GLOWSTONE)) return false;
        int charges = p.isShiftKeyDown() ? AnchorMacro.NO_ANCHOR : AnchorMacro.chargeAt(hit.getBlockPos());
        return charges == AnchorMacro.NO_ANCHOR ? glowstone.on() : charges > 0 && charge.on();
    }

    private static boolean fights(ItemStack held) {
        return FIGHT.contains(held.getItem()) || held.is(ItemTags.SWORDS) || held.is(ItemTags.AXES) || held.is(ItemTags.SPEARS);
    }
}
