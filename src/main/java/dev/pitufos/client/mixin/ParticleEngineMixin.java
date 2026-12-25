package dev.pitufos.client.mixin;

import dev.pitufos.client.modules.visual.RenderOptimizer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.particle.ElderGuardianParticle;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleEngine;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Render Optimizer "Particles": every particle, whatever created it, is queued through add. */
@Mixin(ParticleEngine.class)
public class ParticleEngineMixin {
    @Inject(method = "add", at = @At("HEAD"), cancellable = true)
    private void pitufos$noParticles(Particle p, CallbackInfo ci) {
        if (RenderOptimizer.on(m -> m.particles)
            || p instanceof ElderGuardianParticle && RenderOptimizer.on(m -> m.noScreenAnimation)) ci.cancel();
    }

    /** "No Screen Animation": only your own totem burst. Other players' pops stay visible. */
    @Inject(method = "createTrackingEmitter(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/core/particles/ParticleOptions;I)V",
        at = @At("HEAD"), cancellable = true)
    private void pitufos$noTotemBurst(Entity entity, ParticleOptions particle, int lifeTime, CallbackInfo ci) {
        if (particle == ParticleTypes.TOTEM_OF_UNDYING && entity == Minecraft.getInstance().player
            && RenderOptimizer.on(m -> m.noScreenAnimation)) ci.cancel();
    }
}
