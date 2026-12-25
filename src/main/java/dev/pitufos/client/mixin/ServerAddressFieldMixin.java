package dev.pitufos.client.mixin;

import dev.pitufos.client.modules.misc.StreamerMode;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.DirectJoinServerScreen;
import net.minecraft.client.gui.screens.ManageServerScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Streamer Mode: Direct Connection opens with the last address filled in, Edit Server with the saved one. */
@Mixin({DirectJoinServerScreen.class, ManageServerScreen.class})
public class ServerAddressFieldMixin {
    // Mixin only accepts a shadow in two targets when it needs no remapping
    @Shadow(remap = false) private EditBox ipEdit;

    @Inject(method = "init", at = @At("TAIL"))
    private void pitufos$maskAddress(CallbackInfo ci) { ipEdit.addFormatter(StreamerMode::maskAddress); }
}
