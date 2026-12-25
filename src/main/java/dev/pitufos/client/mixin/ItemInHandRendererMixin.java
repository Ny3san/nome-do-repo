package dev.pitufos.client.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.pitufos.client.modules.visual.RenderOptimizer;
import dev.pitufos.client.modules.visual.ViewModel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import org.joml.Quaternionfc;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** View Model, and Render Optimizer "No Animation" in first person. Item use follows Meteor's HandView "disable eating animation". */
@Mixin(ItemInHandRenderer.class)
public class ItemInHandRendererMixin {
    @Shadow @Final private Minecraft minecraft;
    @Shadow private ItemStack mainHandItem;
    @Shadow private ItemStack offHandItem;
    @Shadow private float mainHandHeight;
    @Shadow private float oMainHandHeight;
    @Shadow private float offHandHeight;
    @Shadow private float oOffHandHeight;

    /** Item swaps and the dip after an attack or a placed block. */
    @Inject(method = "tick", at = @At("TAIL"))
    private void pitufos$noEquip(CallbackInfo ci) {
        // rowing a boat lowers the hands on purpose
        if (!RenderOptimizer.on(m -> m.noAnimation) || minecraft.player.isHandsBusy()) return;
        mainHandItem = minecraft.player.getMainHandItem();
        offHandItem = minecraft.player.getOffhandItem();
        mainHandHeight = oMainHandHeight = offHandHeight = oOffHandHeight = 1;
    }

    @Inject(method = {"applyEatTransform", "applyBrushTransform"}, at = @At("HEAD"), cancellable = true)
    private void pitufos$noUse(CallbackInfo ci) {
        if (RenderOptimizer.on(m -> m.noAnimation)) ci.cancel();
    }

    @Inject(method = "submitArmWithItem", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;pushPose()V", ordinal = 0, shift = At.Shift.AFTER))
    private void pitufos$viewModel(AbstractClientPlayer player, float partial, float pitch, InteractionHand hand, float attack, ItemStack stack,
            float height, PoseStack pose, SubmitNodeCollector collector, int light, CallbackInfo ci) {
        boolean mainHand = hand == InteractionHand.MAIN_HAND;
        if (!stack.isEmpty() && !stack.has(DataComponents.MAP_ID)) ViewModel.apply(pose, mainHand, mainHand == (player.getMainArm() == HumanoidArm.RIGHT));
    }

    /** The hand lagging behind when you turn. */
    @WrapWithCondition(method = "submitHandsWithItems", at = @At(value = "INVOKE",
        target = "Lcom/mojang/blaze3d/vertex/PoseStack;mulPose(Lorg/joml/Quaternionfc;)V"))
    private boolean pitufos$noSway(PoseStack poseStack, Quaternionfc rotation) {
        return !RenderOptimizer.on(m -> m.noAnimation);
    }
}
