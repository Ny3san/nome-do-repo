package dev.pitufos.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.pitufos.client.modules.visual.NoBlindness;
import dev.pitufos.client.modules.visual.FreeLook;
import dev.pitufos.client.modules.visual.Freecam;
import net.minecraft.client.Camera;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.state.level.CameraRenderState;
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

    @Inject(method = "alignWithEntity", at = @At("HEAD"), cancellable = true)
    private void pitufos$align(float partial, CallbackInfo ci) {
        Freecam camera = Freecam.active();
        if (camera == null) return;
        detached = true;
        setRotation(camera.yaw(), camera.pitch());
        setPosition(camera.position(partial));
        ci.cancel();
    }

    @ModifyExpressionValue(method = "alignWithEntity", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getViewYRot(F)F"))
    private float pitufos$lookYaw(float yaw) { return FreeLook.active() == null ? yaw : FreeLook.active().yaw(); }

    @ModifyExpressionValue(method = "alignWithEntity", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getViewXRot(F)F"))
    private float pitufos$lookPitch(float pitch) { return FreeLook.active() == null ? pitch : FreeLook.active().pitch(); }

    /** No Blindness: vanilla skips the sky while blind. The second hasEffect asks for Darkness. */
    @ModifyExpressionValue(method = "extractRenderState", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/entity/LivingEntity;hasEffect(Lnet/minecraft/core/Holder;)Z", ordinal = 0))
    private boolean pitufos$keepSky(boolean blind) { return blind && !NoBlindness.blindness(); }

    @Inject(method = "extractRenderState", at = @At("TAIL"))
    private void pitufos$detach(CameraRenderState state, float partial, CallbackInfo ci) {
        if (Freecam.active() == null) return;
        state.smartCull = false;
        Minecraft.getInstance().gameRenderer.gameRenderState().optionsRenderState.cameraType = CameraType.THIRD_PERSON_BACK;
    }
}
