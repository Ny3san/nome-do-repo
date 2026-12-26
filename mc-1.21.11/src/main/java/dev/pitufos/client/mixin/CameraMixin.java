package dev.pitufos.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.pitufos.client.modules.visual.FreeLook;
import dev.pitufos.client.modules.visual.Freecam;
import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Camera.class)
abstract class CameraMixin {
    @Shadow private boolean detached;
    @Shadow protected abstract void setPosition(Vec3 position);
    @Shadow protected abstract void setRotation(float yaw, float pitch);

    @Inject(method = "setup", at = @At("TAIL"))
    private void pitufos$align(Level level, Entity entity, boolean thirdPerson, boolean mirrored, float partial, CallbackInfo ci) {
        Freecam camera = Freecam.active();
        if (camera == null) return;
        detached = true;
        setRotation(camera.yaw(), camera.pitch());
        setPosition(camera.position(partial));
    }

    @ModifyExpressionValue(method = "setup", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getViewYRot(F)F"))
    private float pitufos$lookYaw(float yaw) { return FreeLook.active() == null ? yaw : FreeLook.active().yaw(); }

    @ModifyExpressionValue(method = "setup", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getViewXRot(F)F"))
    private float pitufos$lookPitch(float pitch) { return FreeLook.active() == null ? pitch : FreeLook.active().pitch(); }
}
