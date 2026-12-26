package dev.pitufos.client.modules.combat;

import dev.pitufos.client.config.Friends;
import dev.pitufos.client.mixin.MinecraftAccessor;
import dev.pitufos.client.modules.misc.AntiBot;
import dev.pitufos.client.rotation.Rotations;
import dev.pitufos.client.setting.NumberSetting;
import dev.pitufos.client.setting.RangeSetting;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Predicate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.ServerExplosion;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

/** Checks behind "Combat rules (Grim)" in CLAUDE.md, shared by the combat modules. */
final class CombatRules {
    private static final Minecraft mc = Minecraft.getInstance();

    /** Random wait in whole ticks; 0 ms is no wait at all. */
    static int ticks(RangeSetting ms) { return (ms.roll() + 49) / 50; }

    static int ticks(NumberSetting ms) { return (ms.intValue() + 49) / 50; }

    /** A random delay in milliseconds that starts at {@code def}. The game acts once per tick, every 50 ms. */
    static RangeSetting ms(String name, int def, int max) { return new RangeSetting(name, def, def, 0, max).suffix(" ms"); }

    /** How often something happens at all. */
    static NumberSetting chance() { return new NumberSetting("Chance", 100, 0, 100, 1).suffix("%"); }

    static boolean roll(NumberSetting chance) { return ThreadLocalRandom.current().nextDouble(100) < chance.dbl(); }

    /** Updates the crosshair target now; the last pick is from a rendered frame, between two ticks. */
    static void pick() { ((MinecraftAccessor) mc).pitufos$pick(1f); }

    /** Degrees between the camera and {@code point}. */
    static double angle(LocalPlayer p, Vec3 point) {
        Vec3 to = point.subtract(p.getEyePosition()).normalize();
        return Math.toDegrees(Math.acos(Math.clamp(p.getLookAngle().dot(to), -1, 1)));
    }

    /** A block at {@code pos} would touch the player now or within the next two ticks. */
    static boolean inPath(AABB box, Vec3 motion, BlockPos pos) {
        return box.expandTowards(motion.x * 2, 0, motion.z * 2).inflate(0.05).intersects(new AABB(pos));
    }

    /** Where a click on {@code target} puts the block in {@code slot}; null when it cannot or must not go there. */
    static BlockPos spot(LocalPlayer p, int slot, HitResult target) {
        ItemStack stack = p.getInventory().getItem(slot);
        if (!(target instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK
                || !(stack.getItem() instanceof BlockItem item)) return null;
        var clicked = mc.level.getBlockState(hit.getBlockPos());
        // These react to the click instead of taking a block.
        if (!p.isShiftKeyDown() && (clicked.is(Blocks.RESPAWN_ANCHOR) || clicked.getMenuProvider(mc.level, hit.getBlockPos()) != null)) return null;
        BlockPlaceContext placement = new BlockPlaceContext(p, InteractionHand.MAIN_HAND, stack, hit);
        BlockPos pos = placement.getClickedPos();
        return placement.canPlace() && mc.level.isUnobstructed(item.getBlock().defaultBlockState(), pos, CollisionContext.empty())
            && !inPath(p.getBoundingBox(), p.getDeltaMovement(), pos) ? pos : null;
    }

    /** Point in reach and in sight whose click puts the block in {@code slot} at {@code pos}, or null. */
    static Vec3 aimPoint(LocalPlayer p, int slot, BlockPos pos) {
        Vec3 eye = p.getEyePosition();
        for (Direction side : Direction.values()) {
            if (mc.level.getBlockState(pos.relative(side)).isAir()) continue;
            Vec3 point = Vec3.atCenterOf(pos).relative(side, 0.51);
            BlockHitResult hit = mc.level.clip(new ClipContext(eye, point, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, p));
            if (pos.equals(spot(p, slot, hit)) && eye.distanceTo(hit.getLocation()) <= p.blockInteractionRange()) return point;
        }
        return null;
    }

    /** The block the camera looks at, whatever a silent rotation aims at. */
    static BlockHitResult look(LocalPlayer p) {
        Vec3 eye = p.getEyePosition();
        return mc.level.clip(new ClipContext(eye, eye.add(p.getLookAngle().scale(p.blockInteractionRange())),
            ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, p));
    }

    /** Point of {@code block} in reach and in sight, also once {@code cover} (or null) is a full block; null when there is none. */
    static Vec3 visiblePoint(LocalPlayer p, BlockPos block, BlockPos cover) {
        Vec3 eye = p.getEyePosition();
        for (Direction side : Direction.values()) for (int u = -1; u <= 1; u++) for (int v = -1; v <= 1; v++) {
            Direction.Axis axis = side.getAxis();
            Vec3 point = Vec3.atCenterOf(block).relative(side, 0.49)
                .add(axis == Direction.Axis.X ? 0 : u * 0.35, axis == Direction.Axis.Y ? 0 : (axis == Direction.Axis.X ? u : v) * 0.35,
                    axis == Direction.Axis.Z ? 0 : v * 0.35);
            BlockHitResult hit = mc.level.clip(new ClipContext(eye, point, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, p));
            if (hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(block)
                    && eye.distanceTo(hit.getLocation()) <= p.blockInteractionRange()
                    && (cover == null || new AABB(cover).clip(eye, hit.getLocation()).isEmpty())) return point;
        }
        return null;
    }

    /** Twice the crystal's explosion power: the blast reaches this far. */
    static final double CRYSTAL_BLAST = 12;

    /** A crystal at {@code at} would leave {@code p} with {@code margin} health or less, totems aside. */
    static boolean lethal(LocalPlayer p, Vec3 at, double margin) {
        double enough = p.getHealth() + p.getAbsorptionAmount() - margin;
        // In full view first: that costs no ray, and cover only lowers it.
        return crystalDamage(p, at, 1) >= enough && crystalDamage(p, at, ServerExplosion.getSeenPercent(at, p)) >= enough;
    }

    private static double crystalDamage(LocalPlayer p, Vec3 at, double exposure) {
        if (p.distanceToSqr(at) > CRYSTAL_BLAST * CRYSTAL_BLAST) return 0;
        return SafeAnchor.damage(p, at, CRYSTAL_BLAST, exposure, mc.level.damageSources().explosion(null, null));
    }

    /** What is left of {@code damage} after Resistance, Protection and the {@code special} enchantment with its points per level. */
    static float resisted(Player p, float damage, ResourceKey<Enchantment> special, int perLevel) {
        var resistance = p.getEffect(MobEffects.RESISTANCE);
        if (resistance != null) damage *= Math.max(0, 1 - 0.2f * (resistance.getAmplifier() + 1));
        int points = 0;
        for (EquipmentSlot slot : EquipmentSlot.values()) if (slot.getType() == EquipmentSlot.Type.HUMANOID_ARMOR) {
            ItemStack armor = p.getItemBySlot(slot);
            points += enchantment(armor, Enchantments.PROTECTION) + perLevel * enchantment(armor, special);
        }
        return net.minecraft.world.damagesource.CombatRules.getDamageAfterMagicAbsorb(damage, points);
    }

    /** Critical hit with {@code weapon} on {@code p}, with what a mace adds after {@code fallen} blocks. Effects of the attacker are unknown. */
    static double hitDamage(LocalPlayer p, Player attacker, ItemStack weapon, double fallen) {
        if (p.getAbilities().invulnerable) return 0;
        double damage = 1;
        for (var entry : weapon.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY).modifiers())
            if (entry.attribute().is(Attributes.ATTACK_DAMAGE)) damage += entry.modifier().amount();
        if (weapon.is(Items.MACE)) damage += smashBonus(fallen) + 0.5 * enchantment(weapon, Enchantments.DENSITY) * fallen;
        int sharpness = enchantment(weapon, Enchantments.SHARPNESS);
        damage = damage * 1.5 + (sharpness == 0 ? 0 : 0.5 + 0.5 * sharpness);
        double armor = p.getArmorValue() * (1 - 0.15 * enchantment(weapon, Enchantments.BREACH));
        float left = net.minecraft.world.damagesource.CombatRules.getDamageAfterAbsorb(p, (float) damage,
            mc.level.damageSources().playerAttack(attacker), (float) armor, (float) p.getAttributeValue(Attributes.ARMOR_TOUGHNESS));
        return resisted(p, left, Enchantments.PROTECTION, 0);
    }

    /** {@code MaceItem.getAttackDamageBonus}: 4 per block for the first 3 blocks, then 2 up to 8, then 1. */
    static double smashBonus(double fallen) {
        if (fallen <= AutoMace.SMASH_FALL) return 0;
        return fallen <= 3 ? 4 * fallen : fallen <= 8 ? 12 + 2 * (fallen - 3) : 22 + fallen - 8;
    }

    /** Farthest floor that is looked for below a falling player. */
    private static final double FLOOR = 40;

    /** Blocks between the player's feet and the floor below; infinite when it is far or water takes the fall. */
    static double drop(LocalPlayer p) {
        double drop = -Entity.collideBoundingBox(p, new Vec3(0, -FLOOR, 0), p.getBoundingBox(), mc.level, List.of()).y;
        BlockHitResult below = mc.level.clip(new ClipContext(p.position(), p.position().subtract(0, FLOOR, 0), ClipContext.Block.COLLIDER, ClipContext.Fluid.WATER, p));
        return drop >= FLOOR || !mc.level.getFluidState(below.getBlockPos()).isEmpty() ? Double.POSITIVE_INFINITY : drop;
    }

    /** First inventory slot from {@code from} to before {@code to} whose item is {@code wanted}, or NO_SLOT. 0 to 8 is the hotbar. */
    static int find(LocalPlayer p, int from, int to, Predicate<ItemStack> wanted) {
        for (int i = from; i < to; i++) if (wanted.test(p.getInventory().getItem(i))) return i;
        return AnchorMacro.NO_SLOT;
    }

    /** A module clicks right now, not the player. */
    static boolean clicking;

    /** Clicks the block under the crosshair with the held item, like a vanilla right click. */
    static boolean use(LocalPlayer p, BlockHitResult hit) {
        boolean used;
        clicking = true;
        try {
            used = mc.gameMode.useItemOn(p, InteractionHand.MAIN_HAND, hit).consumesAction();
        } finally {
            clicking = false;
        }
        if (used) p.swing(InteractionHand.MAIN_HAND);
        while (mc.options.keyUse.consumeClick()) {} // nor a press of this tick, with the slot the module selected
        MinecraftAccessor client = (MinecraftAccessor) mc;
        client.pitufos$rightClickDelay(Math.max(client.pitufos$rightClickDelay(), 2)); // a held use button must not click again
        return used;
    }

    /** Uses the held item in the air, with the silent rotation when one is active. */
    static void useHeld(LocalPlayer p) {
        Rotations.apply();
        try {
            if (mc.gameMode.useItem(p, InteractionHand.MAIN_HAND).consumesAction() && !p.isUsingItem()) p.swing(InteractionHand.MAIN_HAND);
        } finally {
            Rotations.restore();
        }
    }

    static boolean enemy(LocalPlayer p, Player other) {
        return other != p && other.isAlive() && !other.isSpectator() && !p.isAlliedTo(other) && !Friends.has(other) && !AntiBot.isBot(other);
    }

    /** Ticks from now until a click sent now counts on the server, as seen from the positions it sent, plus the ping. */
    static int late(LocalPlayer p) { return LATE + ping(p); }

    private static int ping(LocalPlayer p) {
        var info = p.connection.getPlayerInfo(p.getUUID());
        return info == null ? 0 : Math.clamp(Math.round(info.getLatency() / 50f), 0, 10);
    }

    /** A hit sent now deals damage: by the time it arrives, the immunity from the last one is over. */
    static boolean vulnerable(LocalPlayer p, LivingEntity target) { return target.hurtTime <= ping(p); }
    private static final int LATE = 2;

    /** The closest enemy an explosion can hurt; null when there is none within {@code range}. */
    static Player closest(LocalPlayer p, double range) {
        Player best = null;
        double least = range * range;
        for (Player other : mc.level.players()) {
            double distance = other.distanceToSqr(p);
            if (distance > least || other.isCreative() || !enemy(p, other)) continue;
            least = distance;
            best = other;
        }
        return best;
    }

    /** The enemy closest to the crosshair, in sight and at most {@code degrees} off it; null when there is none. */
    static Player aimed(LocalPlayer p, double range, double degrees) {
        Player best = null;
        for (Player other : mc.level.players()) {
            double angle = angle(p, nearLine(p.getEyePosition(), p.getLookAngle(), other.getBoundingBox()));
            if (angle > degrees || other.distanceToSqr(p) > range * range || !enemy(p, other) || !p.hasLineOfSight(other)) continue;
            degrees = angle;
            best = other;
        }
        return best;
    }

    /** The point of {@code box} next to the line from {@code eye} along {@code look}, so any part of a body counts as looked at. */
    static Vec3 nearLine(Vec3 eye, Vec3 look, AABB box) {
        Vec3 at = eye.add(look.scale(eye.distanceTo(box.getCenter())));
        return new Vec3(Math.clamp(at.x, box.minX, box.maxX), Math.clamp(at.y, box.minY, box.maxY), Math.clamp(at.z, box.minZ, box.maxZ));
    }

    /** What the server adds to a throw: the player's last move, without the vertical part on the ground. */
    static Vec3 carried(LocalPlayer p) { return p.position().subtract(p.xo, p.onGround() ? p.getY() : p.yo, p.zo); }

    static int enchantment(ItemStack stack, ResourceKey<Enchantment> key) {
        for (var entry : stack.getEnchantments().entrySet()) if (entry.getKey().is(key)) return entry.getIntValue();
        return 0;
    }

    /**
     * Point on a face of {@code pos} whose click is {@code good}, in reach and with no block or entity in the way; null
     * when there is none. {@code depth} is the distance from the center: above 0.5 clicks the neighbors, below it the block itself.
     */
    static Vec3 clearPoint(LocalPlayer p, BlockPos pos, double depth, Predicate<BlockHitResult> good) {
        Vec3 eye = p.getEyePosition();
        for (Direction side : Direction.values()) for (int u = -1; u <= 1; u++) for (int v = -1; v <= 1; v++) {
            Direction.Axis axis = side.getAxis();
            Vec3 point = Vec3.atCenterOf(pos).relative(side, depth).add(axis == Direction.Axis.X ? 0 : u * 0.4,
                axis == Direction.Axis.Y ? 0 : (axis == Direction.Axis.X ? u : v) * 0.4, axis == Direction.Axis.Z ? 0 : v * 0.4);
            BlockHitResult hit = mc.level.clip(new ClipContext(eye, point, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, p));
            Vec3 end = hit.getLocation();
            if (hit.getType() == HitResult.Type.BLOCK && eye.distanceTo(end) <= p.blockInteractionRange() && good.test(hit)
                    && mc.level.getEntities(p, new AABB(eye, end), EntitySelector.CAN_BE_PICKED.and(
                        e -> e.getBoundingBox().inflate(e.getPickRadius()).clip(eye, end).isPresent())).isEmpty()) return point;
        }
        return null;
    }

    /** Puts the block in {@code slot} at {@code pos}. With {@code aim} it first turns there silently, else the player has to aim. */
    static boolean place(LocalPlayer p, SlotSwap swap, int slot, BlockPos pos, boolean aim) {
        return click(p, swap, slot, aim ? clearPoint(p, pos, 0.51, hit -> pos.equals(spot(p, slot, hit))) : null,
            hit -> pos.equals(spot(p, slot, hit)));
    }

    /** Clicks the block under the crosshair with {@code slot} if it is {@code good}, turning to {@code point} first when it is not. */
    static boolean click(LocalPlayer p, SlotSwap swap, int slot, Vec3 point, Predicate<BlockHitResult> good) {
        pick();
        if (!looksAt(good)) {
            if (point == null) return false;
            Rotations.silent(p, point);
            pick();
            if (!looksAt(good)) return false;
        }
        swap.to(p, slot);
        return use(p, (BlockHitResult) mc.hitResult);
    }

    private static boolean looksAt(Predicate<BlockHitResult> good) {
        return mc.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK && good.test(hit);
    }

    private CombatRules() {}
}
