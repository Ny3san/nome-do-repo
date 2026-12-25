package dev.pitufos.client.mixin;

import dev.pitufos.client.modules.visual.RenderOptimizer;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Render Optimizer "No Enchant Glint", and the hotbar pop of "No Animation". Both getters only feed rendering. */
@Mixin(ItemStack.class)
public class ItemStackMixin {
    @Inject(method = "hasFoil", at = @At("HEAD"), cancellable = true)
    private void pitufos$noGlint(CallbackInfoReturnable<Boolean> cir) {
        if (RenderOptimizer.on(m -> m.noGlint)) cir.setReturnValue(false);
    }

    @Inject(method = "getPopTime", at = @At("HEAD"), cancellable = true)
    private void pitufos$noPop(CallbackInfoReturnable<Integer> cir) {
        if (RenderOptimizer.on(m -> m.noAnimation)) cir.setReturnValue(0);
    }
}
