package dev.pitufos.client.mixin;

import dev.pitufos.client.modules.visual.ItemHighlight;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Item Highlight: the hotbar and every slot draw their icon first and their decorations here. */
@Mixin(GuiGraphicsExtractor.class)
public class GuiGraphicsExtractorMixin {
    @Inject(method = "itemDecorations(Lnet/minecraft/client/gui/Font;Lnet/minecraft/world/item/ItemStack;IILjava/lang/String;)V", at = @At("HEAD"))
    private void pitufos$highlight(Font font, ItemStack stack, int x, int y, String count, CallbackInfo ci) {
        ItemHighlight.draw((GuiGraphicsExtractor) (Object) this, stack, x, y);
    }
}
