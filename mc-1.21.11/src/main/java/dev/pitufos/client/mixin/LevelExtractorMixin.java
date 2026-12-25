package dev.pitufos.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.pitufos.client.modules.visual.Freecam;
import dev.pitufos.client.modules.visual.NoBlindness;
import dev.pitufos.client.modules.visual.PlayerESP;
import dev.pitufos.client.modules.visual.RenderOptimizer;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMaps;
import java.util.SortedSet;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.server.level.BlockDestructionProgress;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** In 1.21.11 LevelRenderer still does the extraction itself. */
@Mixin(LevelRenderer.class)
public class LevelExtractorMixin {
    /** Vanilla skips entities in occluded chunk sections, which would hide the Shader glow behind walls. */
    @ModifyExpressionValue(method = "extractVisibleEntities", at = {
        @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/entity/EntityRenderDispatcher;shouldRender(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/client/renderer/culling/Frustum;DDD)Z"),
        @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;isSectionCompiledAndVisible(Lnet/minecraft/core/BlockPos;)Z")})
    private boolean pitufos$keepGlowing(boolean visible, @Local Entity entity) {
        return visible || PlayerESP.glowColor(entity) != 0;
    }

    /** Freecam: the camera may be inside a block, where occlusion culling hides the world. */
    @ModifyExpressionValue(method = "cullTerrain", at = @At(value = "FIELD", target = "Lnet/minecraft/client/Minecraft;smartCull:Z"))
    private boolean pitufos$noCull(boolean smart) { return smart && Freecam.active() == null; }

    /** No Blindness: vanilla skips the sky while blind. The second hasEffect asks for Darkness. */
    @ModifyExpressionValue(method = "doesMobEffectBlockSky", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/entity/LivingEntity;hasEffect(Lnet/minecraft/core/Holder;)Z", ordinal = 0))
    private boolean pitufos$keepSky(boolean blind) { return blind && !NoBlindness.blindness(); }

    /** Render Optimizer "No Animation": the cracks on a block being broken. */
    @ModifyExpressionValue(method = {"extractVisibleBlockEntities", "extractBlockDestroyAnimation"}, at = @At(value = "FIELD",
        target = "Lnet/minecraft/client/renderer/LevelRenderer;destructionProgress:Lit/unimi/dsi/fastutil/longs/Long2ObjectMap;"))
    private Long2ObjectMap<SortedSet<BlockDestructionProgress>> pitufos$noCracks(Long2ObjectMap<SortedSet<BlockDestructionProgress>> cracks) {
        return RenderOptimizer.on(m -> m.noAnimation) ? Long2ObjectMaps.emptyMap() : cracks;
    }
}
