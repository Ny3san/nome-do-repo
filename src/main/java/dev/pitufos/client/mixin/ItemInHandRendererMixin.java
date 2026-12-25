package dev.pitufos.client.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.pitufos.client.modules.visual.RenderOptimizer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.world.item.ItemStack;
import org.joml.Quaternionfc;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Render Optimizer "No Animation" in first person. Item use follows Meteor's HandView "disable eating animation". */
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

    /** The hand lagging behind when you turn. */
    @WrapWithCondition(method = "submitHandsWithItems", at = @At(value = "INVOKE",
        target = "Lcom/mojang/blaze3d/vertex/PoseStack;mulPose(Lorg/joml/Quaternionfc;)V"))
    private boolean pitufos$noSway(PoseStack poseStack, Quaternionfc rotation) {
        return !RenderOptimizer.on(m -> m.noAnimation);
    }
}
