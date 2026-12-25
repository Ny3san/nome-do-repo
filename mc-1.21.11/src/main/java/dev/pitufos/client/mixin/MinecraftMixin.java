package dev.pitufos.client.mixin;

import dev.pitufos.client.rotation.Rotations;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** pick is in GameRenderer in 1.21.11. */
@Mixin(GameRenderer.class)
abstract class MinecraftMixin {
    @Inject(method = "pick(F)V", at = @At("HEAD"))
    private void pitufos$silentPick(float partial, CallbackInfo ci) { Rotations.apply(); }

    @Inject(method = "pick(F)V", at = @At("RETURN"))
    private void pitufos$endSilentPick(float partial, CallbackInfo ci) { Rotations.restore(); }
}
