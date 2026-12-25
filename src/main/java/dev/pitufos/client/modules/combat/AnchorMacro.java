package dev.pitufos.client.modules.combat;

import dev.pitufos.client.config.Friends;
import dev.pitufos.client.memory.Layers;
import dev.pitufos.client.mixin.MinecraftAccessor;
import dev.pitufos.client.module.Category;
import dev.pitufos.client.module.Module;
import dev.pitufos.client.rotation.Rotations;
import dev.pitufos.client.setting.*;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Hold the use button on a respawn anchor: charges it, detonates it and returns to the anchor slot, once per press.
 * It never places the anchor. The cover block of {@link SafeAnchor} counts as its anchor. Based on Horizon Client's AnchorMacro (MIT, see NOTICE.md).
 */
public final class AnchorMacro extends Module {
    private static final int HOTBAR_SIZE = 9;
    static final int NO_SLOT = -1;
    static final int NO_ANCHOR = -1;
    private static final double BLAST_RANGE = 10;
    /** Half the side of the box around the anchor that Protect Loot checks. */
    private static final double LOOT_RANGE = 10;

    /** Anchors the player placed; {@link SafeAnchor} reads it. */
    static final LongSet OWN_ANCHORS = new LongOpenHashSet();

    private final RangeSetting switchDelay = add(delay("Switch Delay", "Wait before switching to the glowstone or the explosion slot."));
    private final RangeSetting glowstoneDelay = add(delay("Glowstone Delay", "Wait before charging the anchor."));
    private final RangeSetting explodeDelay = add(delay("Explode Delay", "Wait before detonating the anchor."));
    private final NumberSetting explosionSlot = add(new NumberSetting("Explosion Slot", 1, 1, 9, 1)
        .desc("Slot for the detonating click. If it holds a block, another slot is used."));
    private final BoolSetting switchBack = add(new BoolSetting("Switch Back", true)
        .desc("Returns to the anchor slot after detonating."));
    private final RangeSetting switchBackDelay = add(delay("Switch Back Delay", "Wait before returning to the anchor slot."));
    private final BoolSetting protectLoot = add(new BoolSetting("Protect Loot", true)
        .desc("Does not detonate near dropped armor, swords or totems."));
    private final BoolSetting perfectTiming = add(new BoolSetting("Perfect Timing", false)
        .desc("Detonates when players near the anchor can take damage again."));
    private final BoolSetting antiSuicide = add(new BoolSetting("Anti Suicide", true)
        .desc("Does not detonate an anchor that would kill you, unless a totem is in your offhand."));
    private final BoolSetting pauseOnKill = add(new BoolSetting("Pause On Kill", false)
        .desc("Pauses when another loaded player dies, at any distance."));
    private final NumberSetting pauseDelay = add(new NumberSetting("Pause Delay", 2, 0.5, 10, 0.5).suffix(" s")
        .desc("How long Pause On Kill lasts."));

    private final Set<UUID> dead = new HashSet<>();
    /** This press reached an anchor: vanilla gets no clicks until the button is released. */
    private boolean engaged;
    private boolean charged, exploded;
    private int waited, waitTicks, pausedFor;
    /** Ticks until the switch back; -1 when none is due. */
    private int backIn = -1;
    /** Slot this module selected and has not left yet. */
    private int usedSlot = NO_SLOT;
    /** The silent rotation around a cover block is ours. */
    private boolean aimed;

    public AnchorMacro() {
        super("AnchorMacro", "Hold right click on an anchor to charge and detonate it.", Category.COMBAT, "Crystal");
        switchBackDelay.visibleWhen(switchBack::on);
        pauseDelay.visibleWhen(pauseOnKill::on);
        Layers.onRelease(Layers.Layer.WORLD, OWN_ANCHORS::clear);
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            BlockPos placed = level.isClientSide() && player == mc.player ? placedAnchor(player, hand, hit) : null;
            if (placed != null) OWN_ANCHORS.add(placed.asLong());
            return InteractionResult.PASS;
        });
    }

    private static RangeSetting delay(String name, String description) {
        RangeSetting setting = CombatRules.ms(name, 0, 1000);
        setting.desc(description);
        return setting;
    }

    @Override
    public void onDisable() {
        release();
        usedSlot = NO_SLOT;
        dead.clear();
        pausedFor = 0;
        backIn = -1;
    }

    private void release() {
        engaged = charged = exploded = false;
        waited = 0;
        stopAiming();
    }

    @Override
    public void onPreTick() {
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) {
            onDisable();
            return;
        }
        if (pausedFor > 0) pausedFor--;
        if (pauseOnKill.on() && someoneDied()) pausedFor = (int) (pauseDelay.dbl() * 20);

        if (backIn >= 0 && backIn-- == 0) returnToAnchor(p);
        if (exploded) stopAiming();
        if (!mc.options.keyUse.isDown()) {
            if (backIn < 0 && switchBack.on()) returnToAnchor(p); // let go half way
            release();
            return;
        }
        if (engaged) blockVanillaUse();
        if (pausedFor > 0 || backIn >= 0 || !canAct(p)) return;
        if (SafeAnchor.covering()) { // it aims at the cover spot meanwhile
            engage();
            return;
        }

        BlockHitResult look = CombatRules.look(p);
        if (look.getType() != HitResult.Type.BLOCK) return;
        BlockPos pos = SafeAnchor.anchorBehind(look.getBlockPos());
        int charge = chargeAt(pos);
        if (charge == NO_ANCHOR || friendAtAnchor(pos) || !engaged && holdsFoodOrShield(p)) return;
        engage();
        if (SafeAnchor.holds(p, pos, charge)) return;
        BlockHitResult hit = aim(p, pos, !pos.equals(look.getBlockPos()));
        if (hit == null) return;

        if (charge == 0 && !charged) {
            int slot = findInHotbar(p, Items.GLOWSTONE);
            if (slot == NO_SLOT) {
                mc.player.sendOverlayMessage(Component.literal("Anchor Macro: no glowstone in your hotbar"));
                return;
            }
            if (!ready(p, slot, glowstoneDelay)) return;
            CombatRules.use(p, hit);
            charged = true;
        } else if (charge > 0 && !exploded) {
            int slot = explosionSlot(p, explosionSlot.intValue() - 1);
            if (protectLoot.on() && lootNear(pos)) {
                mc.player.sendOverlayMessage(Component.literal("Protect Loot: not detonating near dropped gear"));
                return;
            }
            if (antiSuicide.on() && SafeAnchor.deadly(p, pos)) {
                mc.player.sendOverlayMessage(Component.literal("Anti Suicide: this anchor would kill you"));
                return;
            }
            if (perfectTiming.on() && AutoHitCrystal.playerNear(Vec3.atCenterOf(pos), other -> !CombatRules.vulnerable(p, other))) return;
            // Vanilla does not detonate while the other hand could still charge the anchor.
            if (slot == NO_SLOT || p.getOffhandItem().is(Items.GLOWSTONE) || !ready(p, slot, explodeDelay)) return;
            CombatRules.use(p, hit);
            exploded = true;
            usedSlot = slot;
            if (switchBack.on()) backIn = CombatRules.ticks(switchBackDelay); else usedSlot = NO_SLOT;
        }
    }

    private void engage() {
        engaged = true;
        blockVanillaUse();
    }

    /** The held button must not click with the slots this module selects. */
    private static void blockVanillaUse() {
        while (mc.options.keyUse.consumeClick()) {}
        MinecraftAccessor client = (MinecraftAccessor) mc;
        client.pitufos$rightClickDelay(Math.max(client.pitufos$rightClickDelay(), 2));
    }

    /** The crosshair's hit on {@code anchor}, or null. Turns silently only when the cover block hides it from the camera. */
    private BlockHitResult aim(LocalPlayer p, BlockPos anchor, boolean covered) {
        if (covered) {
            Vec3 point = CombatRules.visiblePoint(p, anchor, null);
            if (point == null) return null;
            Rotations.silent(p, point);
            aimed = true;
        }
        CombatRules.pick();
        return mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(anchor) ? hit : null;
    }

    private void stopAiming() {
        if (aimed && !SafeAnchor.covering()) Rotations.clear();
        aimed = false;
    }

    /** Selects {@code slot} after Switch Delay; true once {@code delay} has passed on it too. */
    private boolean ready(LocalPlayer p, int slot, RangeSetting delay) {
        if (p.getInventory().getSelectedSlot() != slot) {
            if (waits(switchDelay)) return false;
            p.getInventory().setSelectedSlot(slot);
            usedSlot = slot;
            waited = 0;
        }
        if (waits(delay)) return false;
        waited = 0;
        return true;
    }

    /** Rolls the delay once, then counts it down. */
    private boolean waits(RangeSetting delay) {
        if (waited == 0) waitTicks = CombatRules.ticks(delay);
        return waited++ < waitTicks;
    }

    private void returnToAnchor(LocalPlayer p) {
        boolean left = p.getInventory().getSelectedSlot() != usedSlot; // the player picked another slot
        usedSlot = NO_SLOT;
        if (left) return;
        int slot = findInHotbar(p, Items.RESPAWN_ANCHOR);
        if (slot != NO_SLOT) p.getInventory().setSelectedSlot(slot);
    }

    /** Another player died since the last call. */
    private boolean someoneDied() {
        boolean found = false;
        for (Player other : mc.level.players()) {
            if (other == mc.player) continue;
            if (other.isDeadOrDying()) found |= dead.add(other.getUUID());
            else dead.remove(other.getUUID());
        }
        return found;
    }

    private static boolean holdsFoodOrShield(LocalPlayer p) {
        return foodOrShield(p.getMainHandItem()) || foodOrShield(p.getOffhandItem());
    }

    private static boolean foodOrShield(ItemStack stack) { return stack.has(DataComponents.FOOD) || stack.is(Items.SHIELD); }

    private static boolean lootNear(BlockPos pos) {
        return !mc.level.getEntitiesOfClass(ItemEntity.class, new AABB(pos).inflate(LOOT_RANGE), drop -> {
            ItemStack stack = drop.getItem();
            return stack.is(ItemTags.ARMOR_ENCHANTABLE) || stack.is(ItemTags.SWORDS) || stack.is(Items.TOTEM_OF_UNDYING);
        }).isEmpty();
    }

    // ---- Shared with Safe Anchor ----

    static BlockPos placedAnchor(Player player, InteractionHand hand, BlockHitResult hit) {
        ItemStack held = player.getItemInHand(hand);
        if (!held.is(Items.RESPAWN_ANCHOR)) return null;
        if (player.level().getBlockState(hit.getBlockPos()).is(Blocks.RESPAWN_ANCHOR) && !player.isShiftKeyDown()) return null;
        BlockPlaceContext placement = new BlockPlaceContext(player, hand, held, hit);
        return placement.canPlace() ? placement.getClickedPos() : null;
    }

    static boolean canAct(LocalPlayer p) { return playing(p) && !p.isUsingItem() && !Combo.busy(); }

    static boolean playing(LocalPlayer p) {
        return p != null && mc.level != null && mc.gameMode != null && mc.gui.screen() == null
            && mc.mouseHandler.isMouseGrabbed() && p.isAlive() && !p.isSpectator() && !p.isHandsBusy();
    }

    static int chargeAt(BlockPos pos) {
        BlockState state = mc.level.getBlockState(pos);
        return state.is(Blocks.RESPAWN_ANCHOR) ? state.getValue(RespawnAnchorBlock.CHARGE) : NO_ANCHOR;
    }

    static boolean friendAtAnchor(BlockPos pos) {
        return Friends.inBlastRange(mc.level, Vec3.atCenterOf(pos), BLAST_RANGE);
    }

    /** {@code preferred}, unless it holds a block and another slot does not; never glowstone, which would charge the anchor. */
    private static int explosionSlot(LocalPlayer p, int preferred) {
        if (!isBlock(p, preferred)) return preferred;
        for (int i = 0; i < HOTBAR_SIZE; i++) if (!isBlock(p, i)) return i;
        if (!p.getInventory().getItem(preferred).is(Items.GLOWSTONE)) return preferred;
        for (int i = 0; i < HOTBAR_SIZE; i++) if (!p.getInventory().getItem(i).is(Items.GLOWSTONE)) return i;
        return NO_SLOT;
    }

    private static boolean isBlock(LocalPlayer p, int slot) { return p.getInventory().getItem(slot).getItem() instanceof BlockItem; }

    static int findInHotbar(LocalPlayer p, Item item) {
        if (p.getMainHandItem().is(item)) return p.getInventory().getSelectedSlot();
        for (int i = 0; i < HOTBAR_SIZE; i++) if (p.getInventory().getItem(i).is(item)) return i;
        return NO_SLOT;
    }
}
