package dev.pitufos.client.mixin;

import dev.pitufos.client.modules.visual.Disguise;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Disguise: shows the chosen name in every new chat line. */
@Mixin(ChatComponent.class)
public class ChatComponentMixin {
    @ModifyVariable(method = "addMessage", at = @At("HEAD"), argsOnly = true)
    private Component pitufos$rename(Component message) {
        return Disguise.rename(message);
    }
}
