package dev.pitufos.client.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.pitufos.client.modules.misc.StreamerMode;
import net.minecraft.client.gui.components.DebugScreenOverlay;
import net.minecraft.client.gui.components.debug.DebugEntryLookingAt;
import net.minecraft.client.gui.components.debug.DebugEntryPosition;
import net.minecraft.client.gui.components.debug.DebugEntrySectionPosition;
import net.minecraft.client.gui.components.debug.DebugScreenDisplayer;
import net.minecraft.client.gui.components.debug.DebugScreenEntry;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Streamer Mode: drops the F3 entries that print coordinates (yours and those of the targeted block). */
@Mixin(DebugScreenOverlay.class)
public class DebugScreenOverlayMixin {
    @WrapWithCondition(method = "extractRenderState", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/gui/components/debug/DebugScreenEntry;display(Lnet/minecraft/client/gui/components/debug/DebugScreenDisplayer;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/level/chunk/LevelChunk;Lnet/minecraft/world/level/chunk/LevelChunk;)V"))
    private boolean pitufos$hidePosition(DebugScreenEntry entry, DebugScreenDisplayer displayer, Level level, LevelChunk client, LevelChunk server) {
        return !(entry instanceof DebugEntryPosition || entry instanceof DebugEntrySectionPosition || entry instanceof DebugEntryLookingAt)
            || !StreamerMode.hidesCoordinates();
    }
}
