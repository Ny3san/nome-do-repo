package dev.pitufos.client.modules.combat;

import dev.pitufos.client.memory.Layers;
import dev.pitufos.client.mixin.ClientLevelAccessor;
import dev.pitufos.client.module.Category;
import dev.pitufos.client.module.Module;
import dev.pitufos.client.rotation.Rotations;
import dev.pitufos.client.setting.*;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Puts a block between the player and a respawn anchor before it explodes. It never charges or detonates:
 * {@link AnchorMacro} does, once {@link #covering()} and {@link #holds} let it, so this module must run before it in
 * {@code ModuleManager}.
 */
public final class SafeAnchor extends Module {
    private static final String LEGIT = "Legit", BLATANT = "Blatant";
    private static final String AFTER_CHARGE = "After Charge", NONE = "None", SILENT = "Silent", GLOWSTONE = "Glowstone";
    /** Farthest anchor whose near side is still in reach. */
    private static final int SCAN = 6;
    /** Longest try to get the crosshair on the cover spot. */
    private static final int STALL_TICKS = 20;
    /** Twice the anchor's explosion power: the blast reaches this far. */
    static final double BLAST = 10;

    private static SafeAnchor instance;
    private static boolean covering;
    /** Block action that placed the last cover, and the last one the server answered. */
    private static int placeSequence, answeredSequence;

    { addBindMode(); }

    private final ModeSetting mode = add(new ModeSetting("Mode", BLATANT, LEGIT, BLATANT)
        .desc("Legit covers the anchor you place or charge. Blatant covers nearby anchors itself."));
    private final BoolSetting onlyOnGround = add(new BoolSetting("Only On Ground", true)
        .desc("Only places cover blocks while you are on the ground. Anchor Macro waits until you land."));
    private final BoolSetting onlyOwn = add(new BoolSetting("Only Own", true)
        .desc("Covers only anchors you placed."));
    private final NumberSetting minDamage = add(new NumberSetting("Min Damage", 4.8, 0, 30, 0.1).suffix(" HP")
        .desc("Covers only anchors that would deal at least this damage."));
    private final NumberSetting maxDamage = add(new NumberSetting("Max Damage", 5, 0, 30, 0.1).suffix(" HP")
        .desc("Accepts at most this much damage left after covering. Above it, Anchor Macro does not detonate."));
    private final ModeSetting when = add(new ModeSetting("When", "Before Charge", "Before Charge", AFTER_CHARGE)
        .desc("Covers right after you place the anchor, or only once it is charged."));
    private final RangeSetting delay = add(new RangeSetting("Delay", 20, 37, 0, 500).suffix(" ms")
        .desc("Random wait before each cover block."));
    private final ModeSetting swap = add(new ModeSetting("Swap", "Normal", NONE, "Normal", SILENT)
        .desc("None uses the held item. Normal switches hotbar. Silent never shows the switch."));
    private final BoolSetting swapBack = add(new BoolSetting("Swap Back", true)
        .desc("Returns to the previous slot after the block is placed."));
    private final ModeSetting block = add(new ModeSetting("Block", GLOWSTONE, GLOWSTONE, "Obsidian")
        .desc("Covers with glowstone or obsidian."));
    private final NumberSetting limit = add(new NumberSetting("Limit", 2, 1, 4, 1).suffix(" blocks")
        .desc("Most cover blocks per anchor. The next one is only placed if it still lowers the damage."));
    private final NumberSetting fov = add(new NumberSetting("FOV", 180, 1, 180, 1).suffix("°")
        .desc("Farthest turn from your crosshair to place a cover block."));

    /** Standing cover blocks, each with the anchor it was placed for. */
    private final Long2LongOpenHashMap covers = new Long2LongOpenHashMap();
    private final SlotSwap hotbar = new SlotSwap();
    /** Rays from the player that reach the anchor being measured, and how many were tried. */
    private final List<Vec3> openRays = new ArrayList<>();
    private int rays;

    /** The anchor you placed or charged last, for Legit. */
    private BlockPos used;
    private BlockPos target;
    private boolean clicked;
    private int tickCounter, readyAt;

    public SafeAnchor() {
        super("Safe Anchor", "Covers you from respawn anchor explosions.", Category.COMBAT, "Crystal");
        instance = this;
        when.visibleWhen(() -> mode.is(LEGIT));
        swapBack.visibleWhen(() -> swap.is("Normal"));
        Layers.onRelease(Layers.Layer.WORLD, this::forgetCovers);
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (!level.isClientSide() || player != mc.player) return InteractionResult.PASS;
            BlockPos placed = AnchorMacro.placedAnchor(player, hand, hit);
            if (placed != null) used = placed.immutable();
            else if (AnchorMacro.chargeAt(hit.getBlockPos()) != AnchorMacro.NO_ANCHOR && player.getItemInHand(hand).is(Items.GLOWSTONE))
                used = hit.getBlockPos().immutable();
            return InteractionResult.PASS;
        });
    }

    /** True while an anchor still needs a cover block that this module can place. */
    static boolean covering() { return covering; }

    /**
     * {@link AnchorMacro} must leave this anchor alone: the server has not confirmed the cover, or the explosion would
     * still deal more than Max Damage. Measured on every call, so a lost cover or a step aside counts at once.
     */
    static boolean holds(LocalPlayer p, BlockPos anchor, int charge) {
        return instance.isEnabled() && instance.unsafe(p, anchor, charge);
    }

    /** The anchor that the cover block at {@code pos} was placed for, or {@code pos} itself. */
    static BlockPos anchorBehind(BlockPos pos) {
        long key = pos.asLong();
        return instance.covers.containsKey(key) ? BlockPos.of(instance.covers.get(key)) : pos;
    }

    private boolean unsafe(LocalPlayer p, BlockPos anchor, int charge) {
        if (mc.level.dimension() == Level.NETHER || isBelow(p, anchor) || onlyOwn.on() && !AnchorMacro.OWN_ANCHORS.contains(anchor.asLong())) return false;
        used = anchor.immutable(); // about to be charged or detonated: Legit covers it too
        if (mode.is(LEGIT) && when.is(AFTER_CHARGE) && charge == 0) return false;
        if (unconfirmed()) return true;
        castRays(p, anchor);
        double damage = damage(p, anchor, openRays.size());
        if (damage < minDamage.dbl() || damage <= maxDamage.dbl()) return false;
        String reason = AnchorMacro.findInHotbar(p, coverItem()) == AnchorMacro.NO_SLOT ? "no " + block.get().toLowerCase(Locale.ROOT) + " in your hotbar"
            : Math.round(damage) + " HP is over Max Damage. Step back or raise Limit";
        mc.player.sendOverlayMessage(Component.literal("Safe Anchor: " + reason));
        return true;
    }

    /** This anchor would kill {@code p}, who has no totem in the offhand. */
    static boolean deadly(LocalPlayer p, BlockPos anchor) {
        return !p.getOffhandItem().is(Items.TOTEM_OF_UNDYING) && lethal(p, anchor, 0);
    }

    /** This anchor would leave {@code p} with {@code margin} health or less, totems aside. */
    static boolean lethal(LocalPlayer p, BlockPos anchor, double margin) {
        return mc.level.dimension() != Level.NETHER && damage(p, anchor) >= p.getHealth() + p.getAbsorptionAmount() - margin;
    }

    /** Damage {@code p} takes from an anchor at {@code anchor}, behind the blocks that stand now. */
    static double damage(Player p, BlockPos anchor) {
        instance.castRays(p, anchor);
        return instance.damage(p, anchor, instance.openRays.size());
    }

    /** The same in full view: the most it can be. */
    static double fullDamage(Player p, BlockPos anchor) {
        Vec3 center = Vec3.atCenterOf(anchor);
        return p.distanceToSqr(center) > BLAST * BLAST ? 0 : damage(p, center, BLAST, 1, mc.level.damageSources().badRespawnPointExplosion(center));
    }

    /** The same once this module, if it is on, has placed its best cover block. */
    static double coveredDamage(LocalPlayer p, BlockPos anchor) {
        double damage = damage(p, anchor);
        int slot = AnchorMacro.findInHotbar(p, instance.coverItem());
        if (!instance.isEnabled() || slot == AnchorMacro.NO_SLOT || damage < instance.minDamage.dbl()) return damage;
        Vec3 center = Vec3.atCenterOf(anchor);
        int fewest = instance.openRays.size();
        for (BlockPos pos : BlockPos.betweenClosed(anchor.offset(-1, -1, -1), anchor.offset(1, 1, 1))) {
            if (pos.equals(anchor) || !mc.level.getBlockState(pos).canBeReplaced()) continue;
            int open = openRays(instance.openRays, center, new AABB(pos));
            if (open < fewest && CombatRules.aimPoint(p, slot, pos) != null) fewest = open;
        }
        return instance.damage(p, anchor, fewest);
    }

    private Item coverItem() { return block.is(GLOWSTONE) ? Items.GLOWSTONE : Items.OBSIDIAN; }

    /** The client shows a cover block the server may still refuse. */
    private static boolean unconfirmed() { return answeredSequence < placeSequence; }

    /** The server is done with every block action up to {@code sequence}; refused blocks are gone after this. */
    public static void blocksAcknowledged(int sequence) { answeredSequence = sequence; }

    @Override
    public void onDisable() {
        finishClick(mc.player);
        covering = false;
        target = null;
        forgetCovers();
    }

    private void forgetCovers() {
        covers.clear();
        answeredSequence = placeSequence = 0; // sequences start over in every world
    }

    @Override
    public void onPreTick() {
        tickCounter++;
        covering = false;
        LocalPlayer p = mc.player;
        finishClick(p);
        // Anchors do not explode in the Nether; the attribute behind that is not sent to clients.
        if (!AnchorMacro.canAct(p) || mc.level.dimension() == Level.NETHER) return;
        if (unconfirmed()) return;
        covers.long2LongEntrySet().removeIf(cover -> mc.level.getBlockState(BlockPos.of(cover.getLongKey())).canBeReplaced()
            || AnchorMacro.chargeAt(BlockPos.of(cover.getLongValue())) == AnchorMacro.NO_ANCHOR);
        if (onlyOnGround.on() && !p.onGround()) return;

        BlockPos anchor = worstAnchor(p);
        if (anchor == null) {
            target = null;
            return;
        }
        if (!anchor.equals(target)) {
            target = anchor;
            readyAt = tickCounter + CombatRules.ticks(delay);
        }
        int slot = AnchorMacro.findInHotbar(p, coverItem());
        if (slot == AnchorMacro.NO_SLOT || swap.is(NONE) && slot != p.getInventory().getSelectedSlot()) return;
        BlockPos cover = bestCover(p, slot);
        if (cover == null) return;
        covering = true;
        if (tickCounter < readyAt) return;
        if (tickCounter > readyAt + STALL_TICKS) { // something keeps blocking the crosshair
            readyAt = tickCounter + STALL_TICKS;
            return;
        }

        CombatRules.pick();
        if (!cover.equals(CombatRules.spot(p, slot, mc.hitResult))) {
            Vec3 point = CombatRules.aimPoint(p, slot, cover);
            if (point == null) return;
            Rotations.silent(p, point);
            CombatRules.pick();
            if (!cover.equals(CombatRules.spot(p, slot, mc.hitResult))) return; // still turning
        }
        hotbar.to(p, slot);
        if (CombatRules.use(p, (BlockHitResult) mc.hitResult)) {
            covers.put(cover.asLong(), target.asLong());
            placeSequence = ((ClientLevelAccessor) mc.level).pitufos$predictions().currentSequence();
            answeredSequence = placeSequence - 1;
        }
        if (swap.is(SILENT)) hotbar.back(p);
        else if (!swapBack.on()) hotbar.forget();
        clicked = true;
        readyAt = tickCounter + CombatRules.ticks(delay);
    }

    /** The slot and the rotation go back one tick after the click, once its movement packet is out. */
    private void finishClick(LocalPlayer p) {
        if (!clicked) return;
        Rotations.clear();
        if (p != null) hotbar.back(p); else hotbar.forget();
        clicked = hotbar.pending(); // the totem had the slot: once more in the next tick
    }

    // ---- Choice of anchor and cover ----

    private BlockPos worstAnchor(LocalPlayer p) {
        BlockPos worst = null;
        double most = minDamage.dbl();
        BlockPos feet = p.blockPosition();
        for (BlockPos pos : BlockPos.betweenClosed(feet.offset(-SCAN, -SCAN, -SCAN), feet.offset(SCAN, SCAN, SCAN))) {
            int charge = AnchorMacro.chargeAt(pos);
            if (charge == AnchorMacro.NO_ANCHOR || isBelow(p, pos) || coversOf(pos) >= limit.intValue()) continue;
            if (onlyOwn.on() && !AnchorMacro.OWN_ANCHORS.contains(pos.asLong())) continue;
            if (mode.is(LEGIT) && (!pos.equals(used) || when.is(AFTER_CHARGE) && charge == 0)) continue;
            castRays(p, pos);
            double damage = damage(p, pos, openRays.size());
            if (damage < most) continue;
            most = damage;
            worst = pos.immutable();
        }
        return worst;
    }

    /** A player a layer or more below the anchor gets no cover. Half a block is no layer: slabs, soul sand and paths. */
    static boolean isBelow(LocalPlayer p, BlockPos anchor) { return anchor.getY() - p.getY() > 0.5; }

    private int coversOf(BlockPos anchor) {
        long key = anchor.asLong();
        int count = 0;
        for (long owner : covers.values()) if (owner == key) count++;
        return count;
    }

    /** The free spot touching {@link #target} that leaves the least damage; null when none leaves little enough. */
    private BlockPos bestCover(LocalPlayer p, int slot) {
        castRays(p, target);
        Vec3 center = Vec3.atCenterOf(target);
        boolean lastBlock = coversOf(target) + 1 >= limit.intValue();
        BlockPos best = null;
        int fewest = openRays.size();
        for (BlockPos pos : BlockPos.betweenClosed(target.offset(-1, -1, -1), target.offset(1, 1, 1))) {
            if (pos.equals(target) || !mc.level.getBlockState(pos).canBeReplaced()) continue;
            int open = openRays(openRays, center, new AABB(pos));
            if (open >= fewest || lastBlock && damage(p, target, open) > maxDamage.dbl()) continue;
            Vec3 point = CombatRules.aimPoint(p, slot, pos);
            if (point == null || CombatRules.angle(p, point) > fov.dbl()) continue;
            if (CombatRules.visiblePoint(p, target, pos) == null) continue; // nobody could detonate it any more
            fewest = open;
            best = pos.immutable();
        }
        return best;
    }

    // ---- Damage, as the server computes it ----

    /** Same grid as {@code ServerExplosion.getSeenPercent}. The anchor is gone when it explodes, so it blocks nothing. */
    private void castRays(Player p, BlockPos anchor) {
        openRays.clear();
        rays = 0;
        Vec3 center = Vec3.atCenterOf(anchor);
        AABB box = p.getBoundingBox();
        double xs = 1 / (box.getXsize() * 2 + 1), ys = 1 / (box.getYsize() * 2 + 1), zs = 1 / (box.getZsize() * 2 + 1);
        double xOffset = (1 - Math.floor(1 / xs) * xs) / 2, zOffset = (1 - Math.floor(1 / zs) * zs) / 2;
        for (double x = 0; x <= 1; x += xs) for (double y = 0; y <= 1; y += ys) for (double z = 0; z <= 1; z += zs) {
            Vec3 from = new Vec3(Mth.lerp(x, box.minX, box.maxX) + xOffset, Mth.lerp(y, box.minY, box.maxY),
                Mth.lerp(z, box.minZ, box.maxZ) + zOffset);
            BlockHitResult hit = mc.level.clip(new ClipContext(from, center, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
            rays++;
            if (hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(anchor)) openRays.add(from);
        }
    }

    /** How many of {@code from} still reach {@code center} past a full block at {@code cover}. */
    static int openRays(List<Vec3> from, Vec3 center, AABB cover) {
        int open = 0;
        for (Vec3 start : from) if (cover.clip(start, center).isEmpty()) open++;
        return open;
    }

    /** Damage before difficulty and armor, {@code distance} blocks from an explosion that reaches {@code blast} blocks and sees {@code exposure} of the player. */
    static double blastDamage(double distance, double exposure, double blast) {
        if (distance > blast) return 0;
        double impact = (1 - distance / blast) * exposure;
        return (impact * impact + impact) / 2 * 7 * blast + 1;
    }

    private double damage(Player p, BlockPos anchor, int open) {
        Vec3 center = Vec3.atCenterOf(anchor);
        return damage(p, center, BLAST, rays == 0 ? 0 : open / (double) rays, mc.level.damageSources().badRespawnPointExplosion(center));
    }

    /** Damage {@code p} takes from an explosion at {@code center}, after difficulty, armor and enchantments. */
    static double damage(Player p, Vec3 center, double blast, double exposure, DamageSource source) {
        float damage = (float) blastDamage(Math.sqrt(p.distanceToSqr(center)), exposure, blast);
        Difficulty difficulty = mc.level.getDifficulty();
        if (difficulty == Difficulty.PEACEFUL || p.getAbilities().invulnerable) return 0;
        if (difficulty == Difficulty.EASY) damage = Math.min(damage / 2 + 1, damage);
        if (difficulty == Difficulty.HARD) damage *= 1.5f;

        damage = net.minecraft.world.damagesource.CombatRules.getDamageAfterAbsorb(p, damage,
            source, p.getArmorValue(), (float) p.getAttributeValue(Attributes.ARMOR_TOUGHNESS));
        var resistance = p.getEffect(MobEffects.RESISTANCE);
        if (resistance != null) damage *= Math.max(0, 1 - 0.2f * (resistance.getAmplifier() + 1));
        return net.minecraft.world.damagesource.CombatRules.getDamageAfterMagicAbsorb(damage, blastProtection(p));
    }

    private static int blastProtection(Player p) {
        int points = 0;
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            if (slot.getType() != EquipmentSlot.Type.HUMANOID_ARMOR) continue;
            for (var enchantment : p.getItemBySlot(slot).getEnchantments().entrySet()) {
                if (enchantment.getKey().is(Enchantments.PROTECTION)) points += enchantment.getIntValue();
                if (enchantment.getKey().is(Enchantments.BLAST_PROTECTION)) points += 2 * enchantment.getIntValue();
            }
        }
        return points;
    }
}
