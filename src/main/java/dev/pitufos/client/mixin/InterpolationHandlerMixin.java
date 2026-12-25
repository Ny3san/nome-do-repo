package dev.pitufos.client.mixin;

import dev.pitufos.client.modules.combat.Track;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.InterpolationHandler;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Position packets of other players, for {@link Track}. */
@Mixin(InterpolationHandler.class)
public class InterpolationHandlerMixin {
    @Shadow @Final private Entity entity;

    @Inject(method = "interpolateTo", at = @At("HEAD"))
    private void pitufos$track(Vec3 position, float yRot, float xRot, CallbackInfo ci) {
        if (entity instanceof Player player && player.level().isClientSide()) Track.packet(player, position);
    }
}
