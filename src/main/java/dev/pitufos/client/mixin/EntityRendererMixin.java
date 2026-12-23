package dev.pitufos.client.mixin;

import dev.pitufos.client.modules.visual.PlayerESP;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Apply PlayerESP outlines and avoid drawing a second name over the custom label. */
@Mixin(EntityRenderer.class)
public class EntityRendererMixin {
    @Inject(method = "createRenderState(Lnet/minecraft/world/entity/Entity;F)Lnet/minecraft/client/renderer/entity/state/EntityRenderState;", at = @At("RETURN"))
    private void pitufos$glow(Entity entity, float partialTick, CallbackInfoReturnable<EntityRenderState> cir) {
        int color = PlayerESP.glowColor(entity);
        if (color != 0) cir.getReturnValue().outlineColor = color;
        var state = cir.getReturnValue();
        if (state.nameTag != null && PlayerESP.replacesName(entity, state.x, state.y, state.z))
            state.nameTag = null;
    }
}
