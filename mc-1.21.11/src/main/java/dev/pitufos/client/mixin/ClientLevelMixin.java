package dev.pitufos.client.mixin;

import dev.pitufos.client.modules.combat.AutoHitCrystal;
import dev.pitufos.client.modules.combat.SafeAnchor;
import dev.pitufos.client.modules.visual.RenderOptimizer;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Rain splashes and block cracks live in the renderers in 1.21.11: see WeatherEffectRendererMixin and LevelExtractorMixin. */
@Mixin(ClientLevel.class)
public class ClientLevelMixin {
    /** Render Optimizer "Crystal Optimize". */
    @Inject(method = "handleBlockChangedAck", at = @At("HEAD"))
    private void pitufos$crystalsKept(int sequence, CallbackInfo ci) {
        RenderOptimizer.blocksAcknowledged(sequence);
        AutoHitCrystal.blocksAcknowledged(sequence);
        SafeAnchor.blocksAcknowledged(sequence);
    }
}
