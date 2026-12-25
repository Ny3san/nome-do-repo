package dev.pitufos.client.mixin;

import dev.pitufos.client.config.Friends;
import dev.pitufos.client.modules.misc.StreamerMode;
import dev.pitufos.client.modules.visual.PlayerESP;
import dev.pitufos.client.modules.visual.RenderOptimizer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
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
        if (entity == Minecraft.getInstance().player) state.nameTag = StreamerMode.censor(state.nameTag);
        else if (entity instanceof Player) state.nameTag = Friends.rename(state.nameTag);
    }

    /** Render Optimizer "No Animation": walking, idle, death, cape, spinning items and crystals. Poses such as sneaking stay. */
    @Inject(method = "createRenderState(Lnet/minecraft/world/entity/Entity;F)Lnet/minecraft/client/renderer/entity/state/EntityRenderState;", at = @At("RETURN"))
    private void pitufos$freeze(Entity entity, float partialTick, CallbackInfoReturnable<EntityRenderState> cir) {
        if (!RenderOptimizer.on(m -> m.noAnimation)) return;
        cir.getReturnValue().ageInTicks = 0;
        if (cir.getReturnValue() instanceof LivingEntityRenderState living) {
            living.walkAnimationSpeed = 0;
            living.deathTime = 0;
        }
        if (cir.getReturnValue() instanceof AvatarRenderState player)
            player.capeFlap = player.capeLean = player.capeLean2 = 0;
    }
}
