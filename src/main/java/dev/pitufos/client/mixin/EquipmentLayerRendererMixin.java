package dev.pitufos.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.pitufos.client.modules.visual.RenderOptimizer;
import net.minecraft.client.renderer.Sheets;
import net.minecraft.client.renderer.entity.layers.EquipmentLayerRenderer;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.resources.model.EquipmentClientInfo.LayerType;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Render Optimizer "Transparent Armor". Animal armor comes through here too; its slot is not one of the four. */
@Mixin(EquipmentLayerRenderer.class)
public class EquipmentLayerRendererMixin {
    @Unique private static final String RENDER = "renderLayers(Lnet/minecraft/client/resources/model/EquipmentClientInfo$LayerType;"
        + "Lnet/minecraft/resources/ResourceKey;Lnet/minecraft/client/model/Model;Ljava/lang/Object;Lnet/minecraft/world/item/ItemStack;"
        + "Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;ILnet/minecraft/resources/Identifier;II)V";

    @Unique private static int pitufos$alpha(LayerType type, Object state, ItemStack stack) {
        return type == LayerType.WINGS ? 255 : RenderOptimizer.armorAlpha(state, stack); // an elytra also sits in the chest slot
    }

    @Inject(method = RENDER, at = @At("HEAD"), cancellable = true)
    private void pitufos$hide(CallbackInfo ci, @Local(argsOnly = true) LayerType type, @Local(argsOnly = true) Object state, @Local(argsOnly = true) ItemStack stack) {
        if (pitufos$alpha(type, state, stack) == 0) ci.cancel();
    }

    /** The shine ignores the piece's opacity, so it would stay at full strength over a faded piece. */
    @ModifyExpressionValue(method = RENDER, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/item/ItemStack;hasFoil()Z"))
    private boolean pitufos$noShine(boolean foil, @Local(argsOnly = true) LayerType type, @Local(argsOnly = true) Object state, @Local(argsOnly = true) ItemStack stack) {
        return foil && pitufos$alpha(type, state, stack) == 255;
    }

    @WrapOperation(method = RENDER, at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/rendertype/RenderTypes;armorCutoutNoCull(Lnet/minecraft/resources/Identifier;)Lnet/minecraft/client/renderer/rendertype/RenderType;"))
    private RenderType pitufos$blend(Identifier texture, Operation<RenderType> vanilla,
                                     @Local(argsOnly = true) LayerType type, @Local(argsOnly = true) Object state, @Local(argsOnly = true) ItemStack stack) {
        return pitufos$alpha(type, state, stack) == 255 ? vanilla.call(texture) : RenderTypes.armorTranslucent(texture);
    }

    @WrapOperation(method = RENDER, at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/Sheets;armorTrimsSheet(Z)Lnet/minecraft/client/renderer/rendertype/RenderType;"))
    private RenderType pitufos$blendTrim(boolean decal, Operation<RenderType> vanilla,
                                         @Local(argsOnly = true) LayerType type, @Local(argsOnly = true) Object state, @Local(argsOnly = true) ItemStack stack) {
        return pitufos$alpha(type, state, stack) == 255 ? vanilla.call(decal) : RenderTypes.armorTranslucent(Sheets.ARMOR_TRIMS_SHEET);
    }

    /** Index 6 is the tint: ARGB, so its top byte is the opacity. */
    @ModifyArg(method = RENDER, index = 6, at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/renderer/OrderedSubmitNodeCollector;submitModel(Lnet/minecraft/client/model/Model;Ljava/lang/Object;"
            + "Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/rendertype/RenderType;IIILnet/minecraft/client/renderer/texture/TextureAtlasSprite;"
            + "ILnet/minecraft/client/renderer/feature/ModelFeatureRenderer$CrumblingOverlay;)V"))
    private int pitufos$fade(int color, @Local(argsOnly = true) LayerType type, @Local(argsOnly = true) Object state, @Local(argsOnly = true) ItemStack stack) {
        int alpha = pitufos$alpha(type, state, stack);
        return alpha == 255 ? color : color & 0xFFFFFF | alpha << 24;
    }
}
