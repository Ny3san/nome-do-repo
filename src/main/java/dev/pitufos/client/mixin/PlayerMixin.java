package dev.pitufos.client.mixin;

import dev.pitufos.client.rotation.Rotations;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Player.class)
abstract class PlayerMixin {
    @Inject(method = "travel", at = @At("HEAD"))
    private void pitufos$silentTravel(Vec3 input, CallbackInfo ci) { Rotations.applyWalking(this); }

    @Inject(method = "travel", at = @At("RETURN"))
    private void pitufos$endSilentTravel(Vec3 input, CallbackInfo ci) { Rotations.restoreWalking(this); }
}
