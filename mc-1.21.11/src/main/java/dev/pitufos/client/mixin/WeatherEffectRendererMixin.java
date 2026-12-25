package dev.pitufos.client.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.pitufos.client.modules.visual.RenderOptimizer;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.WeatherEffectRenderer;
import net.minecraft.core.particles.ParticleOptions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Render Optimizer "Remove Weather": the state is reset every frame, so without columns nothing falls. */
@Mixin(WeatherEffectRenderer.class)
public class WeatherEffectRendererMixin {
    @Inject(method = "extractRenderState", at = @At("HEAD"), cancellable = true)
    private void pitufos$noWeather(CallbackInfo ci) {
        if (RenderOptimizer.on(m -> m.removeWeather)) ci.cancel();
    }

    /** Rain splashes on the ground. The rain sound stays. */
    @WrapWithCondition(method = "tickRainParticles", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/multiplayer/ClientLevel;addParticle(Lnet/minecraft/core/particles/ParticleOptions;DDDDDD)V"))
    private boolean pitufos$noSplash(ClientLevel level, ParticleOptions particle, double x, double y, double z,
                                     double dx, double dy, double dz) {
        return !RenderOptimizer.on(m -> m.removeWeather);
    }
}
