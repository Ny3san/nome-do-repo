package dev.pitufos.client.mixin;

import dev.pitufos.client.modules.visual.RenderOptimizer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Render Optimizer "Background Tint": the inventory gradient and the in-world menu texture. Same idea as Wurst's NoBackground. */
@Mixin(Screen.class)
public class ScreenMixin {
    @Inject(method = {"extractTransparentBackground",
        "extractMenuBackground(Lnet/minecraft/client/gui/GuiGraphicsExtractor;IIII)V"}, at = @At("HEAD"), cancellable = true)
    private void pitufos$noTint(CallbackInfo ci) {
        // the title screen menus keep theirs
        if (Minecraft.getInstance().level != null && RenderOptimizer.on(m -> m.backgroundTint)) ci.cancel();
    }
}
