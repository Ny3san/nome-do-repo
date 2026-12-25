package dev.pitufos.client.mixin;

import dev.pitufos.client.modules.visual.RenderOptimizer;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.state.BannerRenderState;
import net.minecraft.client.renderer.blockentity.state.BellRenderState;
import net.minecraft.client.renderer.blockentity.state.BlockEntityRenderState;
import net.minecraft.client.renderer.blockentity.state.ChestRenderState;
import net.minecraft.client.renderer.blockentity.state.EnchantTableRenderState;
import net.minecraft.client.renderer.blockentity.state.ShulkerBoxRenderState;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BlockEntityRenderDispatcher.class)
public class BlockEntityRenderDispatcherMixin {
    @Shadow private Vec3 cameraPos;

    /** Render Optimizer "Near Block Entities". Beacon beams and other always-visible ones stay. */
    @Inject(method = "tryExtractRenderState", at = @At("HEAD"), cancellable = true)
    private void pitufos$near(BlockEntity blockEntity, float partialTicks, ModelFeatureRenderer.CrumblingOverlay breakProgress,
                              boolean global, CallbackInfoReturnable<BlockEntityRenderState> cir) {
        if (!global && RenderOptimizer.on(m -> m.nearBlockEntities)
                && blockEntity.getBlockPos().distToCenterSqr(cameraPos) > 32 * 32) cir.setReturnValue(null);
    }

    /** Render Optimizer "No Animation": closed lids, still banners, bells and enchanting books. */
    @Inject(method = "tryExtractRenderState", at = @At("RETURN"))
    private void pitufos$freeze(CallbackInfoReturnable<BlockEntityRenderState> cir) {
        if (!RenderOptimizer.on(m -> m.noAnimation)) return;
        switch (cir.getReturnValue()) {
            case ChestRenderState chest -> chest.open = 0;
            case ShulkerBoxRenderState box -> box.progress = 0;
            case BannerRenderState banner -> banner.phase = 0;
            case BellRenderState bell -> bell.shakeDirection = null;
            case EnchantTableRenderState table -> table.time = table.flip = table.open = 0;
            case null, default -> {}
        }
    }
}
