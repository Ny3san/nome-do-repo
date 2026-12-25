package dev.pitufos.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.pitufos.client.modules.visual.RenderOptimizer;
import dev.pitufos.client.modules.visual.ViewModel;
import dev.pitufos.client.rotation.Rotations;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Render Optimizer "No Animation": arm swings, yours and everyone's. Only renderers read this value; the swing packet is untouched. */
@Mixin(LivingEntity.class)
public class LivingEntityMixin {
    @Inject(method = "getAttackAnim", at = @At("HEAD"), cancellable = true)
    private void pitufos$noSwing(CallbackInfoReturnable<Float> cir) {
        if (RenderOptimizer.on(m -> m.noAnimation)) cir.setReturnValue(0f);
    }

    @ModifyReturnValue(method = "getCurrentSwingDuration", at = @At("RETURN"))
    private int pitufos$swingSpeed(int ticks) { return (Object) this == Minecraft.getInstance().player ? ViewModel.swingTicks(ticks) : ticks; }

    @Inject(method = "jumpFromGround", at = @At("HEAD"))
    private void pitufos$silentJump(CallbackInfo ci) { Rotations.applyWalking(this); }

    @Inject(method = "jumpFromGround", at = @At("RETURN"))
    private void pitufos$endSilentJump(CallbackInfo ci) { Rotations.restoreWalking(this); }
}
