package dev.pitufos.client.mixin;

import dev.pitufos.client.modules.visual.RenderOptimizer;
import net.minecraft.client.renderer.ScreenEffectRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Render Optimizer "Fire": skips the first-person fire overlay. Same idea as DulkirMod's InGameOverlayRendererMixin. */
@Mixin(ScreenEffectRenderer.class)
public class ScreenEffectRendererMixin {
    @Inject(method = "submitFire", at = @At("HEAD"), cancellable = true)
    private static void pitufos$noFire(CallbackInfo ci) {
        if (RenderOptimizer.on(m -> m.fire)) ci.cancel();
    }

    /** Render Optimizer "No Screen Animation" and "No Animation": the totem that spins across the screen. Its sound stays. */
    @Inject(method = "displayItemActivation", at = @At("HEAD"), cancellable = true)
    private void pitufos$noTotem(CallbackInfo ci) {
        if (RenderOptimizer.on(m -> m.noScreenAnimation) || RenderOptimizer.on(m -> m.noAnimation)) ci.cancel();
    }
}
