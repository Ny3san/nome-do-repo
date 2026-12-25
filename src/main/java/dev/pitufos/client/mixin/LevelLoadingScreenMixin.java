package dev.pitufos.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.pitufos.client.modules.visual.RenderOptimizer;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.multiplayer.LevelLoadTracker;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Render Optimizer "Shorten Loading Screen": closes the screen once the server's loading packets arrived, without waiting
 * for the player's chunk to compile. Same idea as kennytv's force-close-loading-screen. Only the screen is told so:
 * the connection keeps its own check, so the player-loaded packet goes out when vanilla sends it.
 */
@Mixin(LevelLoadingScreen.class)
public class LevelLoadingScreenMixin {
    @Shadow private LevelLoadTracker loadTracker;

    @ModifyExpressionValue(method = "tick", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/multiplayer/LevelLoadTracker;isLevelReady()Z"))
    private boolean pitufos$closeEarly(boolean ready) {
        // the callback only exists while the tracker waits for the player's chunk
        return ready || loadTracker.getPlayerCompiledSectionCallback() != null && RenderOptimizer.on(m -> m.shortenLoadingScreen);
    }
}
