package dev.pitufos.client.mixin;

import dev.pitufos.client.modules.visual.RenderOptimizer;
import net.minecraft.client.renderer.entity.state.ItemClusterRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Render Optimizer "Single Dropped Items". */
@Mixin(ItemClusterRenderState.class)
public class ItemClusterRenderStateMixin {
    @Inject(method = "getRenderedAmount", at = @At("HEAD"), cancellable = true)
    private static void pitufos$single(CallbackInfoReturnable<Integer> cir) {
        if (RenderOptimizer.on(m -> m.singleDrops)) cir.setReturnValue(1);
    }
}
