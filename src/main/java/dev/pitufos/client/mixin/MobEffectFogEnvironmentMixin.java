package dev.pitufos.client.mixin;

import dev.pitufos.client.modules.visual.NoBlindness;
import net.minecraft.client.renderer.fog.environment.BlindnessFogEnvironment;
import net.minecraft.client.renderer.fog.environment.MobEffectFogEnvironment;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** No Blindness: vanilla then picks the fog and brightness it would use without the effect. */
@Mixin(MobEffectFogEnvironment.class)
public class MobEffectFogEnvironmentMixin {
    @Inject(method = "isApplicable", at = @At("HEAD"), cancellable = true)
    private void pitufos$noBlindness(CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this instanceof BlindnessFogEnvironment && NoBlindness.blindness()) cir.setReturnValue(false);
    }
}
