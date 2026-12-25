package dev.pitufos.client.modules.combat;

import dev.pitufos.client.memory.Layers;
import dev.pitufos.client.setting.BoolSetting;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.BucketPickup;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Scoops up the water or lava source under the crosshair. The player aims. */
public final class AutoDrain extends Combo {
    /** Longest wait for the server after a click, before the same source is tried again. */
    private static final int STALL_TICKS = 10;

    private final BoolSetting water = add(new BoolSetting("Water", true).desc("Scoops water."));
    private final BoolSetting lava = add(new BoolSetting("Lava", true).desc("Scoops lava."));
    private final BoolSetting keepOwn = add(new BoolSetting("Keep Own", true).desc("Leaves what you poured out yourself."));

    /** Where the player poured. */
    private final LongSet own = new LongOpenHashSet();
    private BlockPos seen;
    private int wait;

    public AutoDrain() {
        super("AutoDrain", "Look at a water or lava source: scoops it with an empty bucket from your hotbar and goes back.", "UHC", false);
        delay.desc("Random time after your crosshair reaches the source.");
        add(delay);
        addSwapBack();
        Layers.onRelease(Layers.Layer.WORLD, own::clear);
        UseItemCallback.EVENT.register((player, level, hand) -> {
            ItemStack held = player.getItemInHand(hand);
            if (isEnabled() && level.isClientSide() && player == mc.player && (held.is(Items.WATER_BUCKET) || held.is(Items.LAVA_BUCKET))) {
                BlockHitResult hit = look(mc.player, ClipContext.Fluid.NONE);
                own.add(hit.getBlockPos().asLong()); // into the block itself, as in stairs, or in front of it
                own.add(hit.getBlockPos().relative(hit.getDirection()).asLong());
            }
            return InteractionResult.PASS;
        });
    }

    private static BlockHitResult look(LocalPlayer p, ClipContext.Fluid fluid) {
        Vec3 eye = p.getEyePosition();
        return mc.level.clip(new ClipContext(eye, eye.add(p.getLookAngle().scale(p.blockInteractionRange())), ClipContext.Block.OUTLINE, fluid, p));
    }

    @Override
    void watch(LocalPlayer p) {
        BlockHitResult hit = look(p, ClipContext.Fluid.SOURCE_ONLY);
        BlockPos pos = hit.getBlockPos();
        if (hit.getType() != HitResult.Type.BLOCK || !drains(pos)) {
            seen = null;
            return;
        }
        if (!pos.equals(seen)) {
            seen = pos;
            wait = CombatRules.ticks(delay);
        }
        int bucket = AnchorMacro.findInHotbar(p, Items.BUCKET);
        if (wait-- > 0 || bucket == AnchorMacro.NO_SLOT) return;
        wait = STALL_TICKS;
        swap.to(p, bucket);
        CombatRules.useHeld(p);
    }

    private boolean drains(BlockPos pos) {
        FluidState fluid = mc.level.getFluidState(pos);
        if (!fluid.isSource()) own.remove(pos.asLong());
        return fluid.isSource() && (fluid.is(FluidTags.WATER) ? water.on() : fluid.is(FluidTags.LAVA) && lava.on())
            && mc.level.getBlockState(pos).getBlock() instanceof BucketPickup && !(keepOwn.on() && own.contains(pos.asLong()));
    }

    @Override void step(LocalPlayer p) {}
}
