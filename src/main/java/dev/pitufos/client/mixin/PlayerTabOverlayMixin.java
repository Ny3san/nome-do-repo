package dev.pitufos.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.pitufos.client.config.Friends;
import dev.pitufos.client.modules.misc.StreamerMode;
import dev.pitufos.client.modules.visual.Disguise;
import net.minecraft.client.gui.components.PlayerTabOverlay;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Disguise and Streamer Mode: the name in the tab list, and the address servers put above and below it. */
@Mixin(PlayerTabOverlay.class)
public class PlayerTabOverlayMixin {
    @ModifyReturnValue(method = "getNameForDisplay", at = @At("RETURN"))
    private Component pitufos$rename(Component name) {
        return StreamerMode.censor(Disguise.rename(Friends.rename(name)));
    }

    @ModifyExpressionValue(method = "extractRenderState", at = {
        @At(value = "FIELD", target = "Lnet/minecraft/client/gui/components/PlayerTabOverlay;header:Lnet/minecraft/network/chat/Component;"),
        @At(value = "FIELD", target = "Lnet/minecraft/client/gui/components/PlayerTabOverlay;footer:Lnet/minecraft/network/chat/Component;")})
    private Component pitufos$censorEdges(Component text) { return StreamerMode.censor(text); }
}
