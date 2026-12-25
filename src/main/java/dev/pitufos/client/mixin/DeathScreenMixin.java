package dev.pitufos.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.pitufos.client.modules.misc.StreamerMode;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Streamer Mode: the death message starts with your name. */
@Mixin(DeathScreen.class)
public class DeathScreenMixin {
    @ModifyExpressionValue(method = "visitText", at = @At(value = "FIELD",
        target = "Lnet/minecraft/client/gui/screens/DeathScreen;causeOfDeath:Lnet/minecraft/network/chat/Component;"))
    private Component pitufos$censor(Component cause) { return StreamerMode.censorChat(cause); }
}
