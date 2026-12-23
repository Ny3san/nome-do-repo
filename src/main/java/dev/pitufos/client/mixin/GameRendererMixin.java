package dev.pitufos.client.mixin;

import dev.pitufos.client.render.EspDraw;
import net.minecraft.client.renderer.GameRenderer;
import org.joml.Matrix4fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(GameRenderer.class)
public class GameRendererMixin {
    // the first Matrix4f.mul in renderLevel applies view bobbing and hurt tilt to the projection
    @ModifyArg(method = "renderLevel", at = @At(value = "INVOKE",
        target = "Lorg/joml/Matrix4f;mul(Lorg/joml/Matrix4fc;)Lorg/joml/Matrix4f;", ordinal = 0))
    private Matrix4fc pitufos$captureBob(Matrix4fc bob) {
        EspDraw.BOB.set(bob);
        return bob;
    }
}
