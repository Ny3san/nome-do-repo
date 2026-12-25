package dev.pitufos.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.pitufos.client.modules.visual.Fullbright;
import net.minecraft.client.renderer.LightTexture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(LightTexture.class)
public class LightTextureMixin {
    @ModifyExpressionValue(method = "updateLightTexture", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/dimension/DimensionType;ambientLight()F"))
    private float pitufos$ambient(float light) { return Fullbright.on() ? 1 : light; }

    /** The Darkness effect and the wither's darkened world. */
    @ModifyExpressionValue(method = "updateLightTexture", at = {
        @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LightTexture;calculateDarknessScale(Lnet/minecraft/world/entity/LivingEntity;FF)F"),
        @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GameRenderer;getDarkenWorldAmount(F)F")})
    private float pitufos$darkness(float amount) { return Fullbright.on() ? 0 : amount; }
}
