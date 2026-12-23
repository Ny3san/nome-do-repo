package dev.pitufos.client.mixin;

import dev.pitufos.client.modules.visual.PlayerESP;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Vanilla skips entities in occluded chunk sections, which would hide the Shader glow behind walls. */
@Mixin(LevelExtractor.class)
public class LevelExtractorMixin {
    @Inject(method = "isEntityVisible", at = @At("HEAD"), cancellable = true)
    private void pitufos$keepGlowing(Entity entity, Frustum frustum, double x, double y, double z,
                                     CallbackInfoReturnable<Boolean> cir) {
        if (PlayerESP.glowColor(entity) != 0) cir.setReturnValue(true);
    }
}
