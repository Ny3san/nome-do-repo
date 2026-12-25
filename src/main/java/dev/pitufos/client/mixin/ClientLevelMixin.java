package dev.pitufos.client.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.pitufos.client.modules.combat.AutoHitCrystal;
import dev.pitufos.client.modules.combat.SafeAnchor;
import dev.pitufos.client.modules.visual.RenderOptimizer;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMaps;
import java.util.SortedSet;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.server.level.BlockDestructionProgress;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ClientLevel.class)
public class ClientLevelMixin {
    /** Render Optimizer "Remove Weather": rain splashes on the ground. The rain sound stays. */
    @WrapWithCondition(method = "tickWeatherEffects", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/multiplayer/ClientLevel;addParticle(Lnet/minecraft/core/particles/ParticleOptions;DDDDDD)V"))
    private boolean pitufos$noSplash(ClientLevel level, ParticleOptions particle, double x, double y, double z,
                                     double dx, double dy, double dz) {
        return !RenderOptimizer.on(m -> m.removeWeather);
    }

    /** Render Optimizer "Crystal Optimize". */
    @Inject(method = "handleBlockChangedAck", at = @At("HEAD"))
    private void pitufos$crystalsKept(int sequence, CallbackInfo ci) {
        RenderOptimizer.blocksAcknowledged(sequence);
        AutoHitCrystal.blocksAcknowledged(sequence);
        SafeAnchor.blocksAcknowledged(sequence);
    }

    /** Render Optimizer "No Animation": the cracks on a block being broken. Only the renderer reads this map. */
    @Inject(method = "destructionProgress", at = @At("HEAD"), cancellable = true)
    private void pitufos$noCracks(CallbackInfoReturnable<Long2ObjectMap<SortedSet<BlockDestructionProgress>>> cir) {
        if (RenderOptimizer.on(m -> m.noAnimation)) cir.setReturnValue(Long2ObjectMaps.emptyMap());
    }
}
