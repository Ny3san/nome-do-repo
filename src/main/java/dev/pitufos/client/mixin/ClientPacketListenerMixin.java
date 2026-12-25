package dev.pitufos.client.mixin;

import dev.pitufos.client.modules.visual.PlayerESP;
import dev.pitufos.client.modules.visual.RenderOptimizer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.world.entity.EntityEvent;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
public class ClientPacketListenerMixin {
    /** Render Optimizer "Crystal Optimize": vanilla skips ids it no longer has, so ClientLevel never hears about these removals. */
    // TAIL: HEAD would also run on the network thread
    @Inject(method = "handleRemoveEntities", at = @At("TAIL"))
    private void pitufos$crystalsGone(ClientboundRemoveEntitiesPacket packet, CallbackInfo ci) {
        packet.getEntityIds().forEach(RenderOptimizer::serverRemoved);
    }

    @Inject(method = "handleEntityEvent", at = @At("TAIL"))
    private void pitufos$totemPopped(ClientboundEntityEventPacket packet, CallbackInfo ci) {
        if (packet.getEventId() == EntityEvent.PROTECTED_FROM_DEATH && packet.getEntity(Minecraft.getInstance().level) instanceof Player p) PlayerESP.popped(p);
    }
}
