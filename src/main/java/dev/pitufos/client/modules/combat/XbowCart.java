package dev.pitufos.client.modules.combat;

import dev.pitufos.client.config.Friends;
import dev.pitufos.client.rotation.Rotations;
import java.util.Comparator;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.minecart.AbstractMinecart;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Rail, fire, TNT minecart, crossbow shot, one per tick. Only a burning arrow detonates the cart and crossbows have no
 * Flame, so the arrow flies through a fire right in front of the cart.
 */
public final class XbowCart extends Combo {
    private static final double TARGET_RANGE = 7, FOV = 60, BLAST_RANGE = 17;
    /** Ticks the shot may wait for a clear line, for example until a player steps out of it. */
    private static final int SHOT_TICKS = 10;

    private BlockPos spot, fire;
    private int stage;

    public XbowCart() {
        super("XbowCart", "Press the bind near a player: rail, fire and TNT minecart at their feet, then your loaded crossbow. Needs flint and steel.", "Cart", true);
        add(delay);
        addSwapBack();
    }

    @Override
    void watch(LocalPlayer p) {
        Player target = CombatRules.aimed(p, TARGET_RANGE, FOV);
        if (loaded(p) == AnchorMacro.NO_SLOT) fail("no loaded crossbow in your hotbar");
        else if (AnchorMacro.findInHotbar(p, Items.TNT_MINECART) == AnchorMacro.NO_SLOT) fail("no TNT minecart in your hotbar");
        else if (InstaCart.findRail(p) == AnchorMacro.NO_SLOT) fail("no rail in your hotbar");
        else if (AnchorMacro.findInHotbar(p, Items.FLINT_AND_STEEL) == AnchorMacro.NO_SLOT) fail("no flint and steel in your hotbar");
        else if (target == null) fail("no player near your crosshair");
        else if (!plan(p, target)) fail("no floor for the cart and the fire in reach");
        else if (Friends.inBlastRange(mc.level, Vec3.atBottomCenterOf(spot), BLAST_RANGE)) fail("a friend is too close");
        else {
            stage = 0;
            begin(SHOT_TICKS);
            step(p);
        }
    }

    /** Picks the spot closest to the target where cart, fire and shot all work. */
    private boolean plan(LocalPlayer p, Player target) {
        BlockPos feet = target.blockPosition();
        spot = null;
        BlockPos.betweenClosedStream(feet.offset(-2, -2, -2), feet.offset(2, 1, 2)).map(BlockPos::immutable)
            .sorted(Comparator.comparingDouble(at -> Vec3.atBottomCenterOf(at).distanceToSqr(target.position())))
            .filter(at -> InstaCart.fits(p, at) && (fire = firePlace(p, at)) != null).findFirst().ifPresent(at -> spot = at);
        return spot != null;
    }

    /** A block next to the cart that can burn and that the shot crosses; null when there is none. */
    private static BlockPos firePlace(LocalPlayer p, BlockPos cart) {
        for (BlockPos at : BlockPos.betweenClosed(cart.offset(-1, 0, -1), cart.offset(1, 0, 1))) {
            if (at.equals(cart) || CombatRules.inPath(p.getBoundingBox(), p.getDeltaMovement(), at) || shot(p, cart, at) == null) continue;
            BlockPos place = at.immutable();
            if (mc.level.getBlockState(place).is(BlockTags.FIRE) || BaseFireBlock.canBePlacedAt(mc.level, place, p.getDirection())
                && CombatRules.clearPoint(p, place, 0.51, hit -> lights(hit, place)) != null) return place;
        }
        return null;
    }

    /** Flint and steel puts the fire in front of the clicked face, unless the click opens or lights the block itself. */
    private static boolean lights(BlockHitResult hit, BlockPos place) {
        BlockState clicked = mc.level.getBlockState(hit.getBlockPos());
        return hit.getBlockPos().relative(hit.getDirection()).equals(place) && clicked.getMenuProvider(mc.level, hit.getBlockPos()) == null;
    }

    /** Point of the cart to shoot at, with the fire and nobody else on the way; null when there is none. */
    private static Vec3 shot(LocalPlayer p, BlockPos cart, BlockPos fire) {
        Vec3 from = p.getEyePosition().subtract(0, 0.1, 0);
        AABB box = Ballistics.cartBox(cart), burning = new AABB(fire).deflate(0.1);
        for (double up : new double[] {0.35, 0.15, 0.55}) for (double side : new double[] {0, -0.3, 0.3}) for (int axis = 0; axis < 2; axis++) {
            Vec3 point = new Vec3(box.getCenter().x + (axis == 0 ? side : 0), box.minY + up, box.getCenter().z + (axis == 0 ? 0 : side));
            Vec3 end = box.clip(from, point).orElse(null);
            if (end == null || burning.clip(from, end).isEmpty()) continue;
            if (mc.level.getEntities(p, new AABB(from, end), EntitySelector.CAN_BE_PICKED.and(
                e -> !(e instanceof AbstractMinecart) && e.getBoundingBox().clip(from, end).isPresent())).isEmpty()) return point;
        }
        return null;
    }

    @Override
    void step(LocalPlayer p) {
        if (stage == 0 && mc.level.getBlockState(spot).is(BlockTags.RAILS)) stage++;
        if (stage == 1 && mc.level.getBlockState(fire).is(BlockTags.FIRE)) stage++;
        boolean done = switch (stage) {
            case 0 -> CombatRules.place(p, swap, InstaCart.findRail(p), spot, true);
            case 1 -> CombatRules.click(p, swap, AnchorMacro.findInHotbar(p, Items.FLINT_AND_STEEL),
                CombatRules.clearPoint(p, fire, 0.51, hit -> lights(hit, fire)), hit -> lights(hit, fire));
            case 2 -> CombatRules.click(p, swap, AnchorMacro.findInHotbar(p, Items.TNT_MINECART),
                CombatRules.clearPoint(p, spot, 0.49, hit -> hit.getBlockPos().equals(spot)), hit -> hit.getBlockPos().equals(spot));
            default -> {
                Vec3 point = shot(p, spot, fire);
                int slot = loaded(p);
                if (point == null || slot == AnchorMacro.NO_SLOT) yield false;
                Rotations.silent(p, point.add(0, 0.1, 0)); // the arrow starts that much below the eye
                swap.to(p, slot);
                CombatRules.useHeld(p);
                yield true;
            }
        };
        if (!done && stage < 3) fail(switch (stage) {
            case 0 -> "no clear click for the rail";
            case 1 -> "no clear click for the fire";
            default -> "no clear click for the cart";
        });
        else if (done && stage++ == 3) end("shot");
    }

    private static int loaded(LocalPlayer p) {
        for (int i = 0; i < 9; i++) {
            var arrows = p.getInventory().getItem(i).get(DataComponents.CHARGED_PROJECTILES);
            if (arrows != null && !arrows.isEmpty() && !arrows.contains(Items.FIREWORK_ROCKET)) return i;
        }
        return AnchorMacro.NO_SLOT;
    }
}
