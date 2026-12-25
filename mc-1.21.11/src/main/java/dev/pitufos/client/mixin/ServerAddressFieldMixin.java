package dev.pitufos.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyReceiver;
import dev.pitufos.client.modules.misc.StreamerMode;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.DirectJoinServerScreen;
import net.minecraft.client.gui.screens.ManageServerScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Streamer Mode: Direct Connection opens with the last address filled in, Edit Server with the saved one. */
@Mixin({DirectJoinServerScreen.class, ManageServerScreen.class})
public class ServerAddressFieldMixin {
    // The field has another name in each class outside the dev environment. Only the address box sets a maximum length.
    @ModifyReceiver(method = "init", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/components/EditBox;setMaxLength(I)V"))
    private EditBox pitufos$maskAddress(EditBox address, int max) {
        address.addFormatter(StreamerMode::maskAddress);
        return address;
    }
}
