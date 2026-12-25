package dev.pitufos.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.pitufos.client.modules.visual.NoBlindness;
import dev.pitufos.client.modules.visual.RenderOptimizer;
import dev.pitufos.client.render.EspDraw;
import net.minecraft.client.renderer.GameRenderer;
import org.joml.Matrix4fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public class GameRendererMixin {
    // the first Matrix4f.mul in renderLevel applies view bobbing and hurt tilt to the projection
    @ModifyArg(method = "renderLevel", at = @At(value = "INVOKE",
        target = "Lorg/joml/Matrix4f;mul(Lorg/joml/Matrix4fc;)Lorg/joml/Matrix4f;", ordinal = 0))
    private Matrix4fc pitufos$captureBob(Matrix4fc bob) {
        EspDraw.BOB.set(bob);
        return bob;
    }

    /** Render Optimizer "Hurt Cam": no camera tilt on damage or death. Same idea as uku3lig's BetterHurtCam. */
    @Inject(method = "bobHurt", at = @At("HEAD"), cancellable = true)
    private void pitufos$noHurtCam(CallbackInfo ci) {
        if (RenderOptimizer.on(m -> m.hurtCam)) ci.cancel();
    }

    /** Render Optimizer "No Animation": no view bobbing. */
    @Inject(method = "bobView", at = @At("HEAD"), cancellable = true)
    private void pitufos$noViewBob(CallbackInfo ci) {
        if (RenderOptimizer.on(m -> m.noAnimation)) ci.cancel();
    }

    /** Render Optimizer "No Screen Animation" and No Nausea: no nausea or portal warp, like the Distortion Effects slider at 0. */
    @ModifyExpressionValue(method = "renderLevel", at = @At(value = "FIELD",
        target = "Lnet/minecraft/client/renderer/state/OptionsRenderState;screenEffectScale:F"))
    private float pitufos$noWarp(float scale) {
        return RenderOptimizer.on(m -> m.noScreenAnimation) || NoBlindness.nausea() ? 0 : scale;
    }
}
