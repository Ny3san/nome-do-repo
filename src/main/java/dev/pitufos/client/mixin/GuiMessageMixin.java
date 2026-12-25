package dev.pitufos.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.pitufos.client.config.Friends;
import dev.pitufos.client.modules.misc.StreamerMode;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Friends and Streamer Mode: chat keeps the real message and only lays out the changed one. */
@Mixin(GuiMessage.class)
public class GuiMessageMixin {
    @ModifyExpressionValue(method = "splitLines", at = @At(value = "FIELD",
        target = "Lnet/minecraft/client/multiplayer/chat/GuiMessage;content:Lnet/minecraft/network/chat/Component;"))
    private Component pitufos$censor(Component content) { return StreamerMode.censorChat(Friends.rename(content)); }
}
