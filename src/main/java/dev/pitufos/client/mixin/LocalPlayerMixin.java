package dev.pitufos.client.mixin;

import dev.pitufos.client.rotation.Rotations;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LocalPlayer.class)
abstract class LocalPlayerMixin {
    @Inject(method = "sendPosition", at = @At("HEAD"))
    private void pitufos$silentPosition(CallbackInfo ci) { Rotations.apply(); }

    @Inject(method = "sendPosition", at = @At("RETURN"))
    private void pitufos$endSilentPosition(CallbackInfo ci) { Rotations.restore(); }
}
