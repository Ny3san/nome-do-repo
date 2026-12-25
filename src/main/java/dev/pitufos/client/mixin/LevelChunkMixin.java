package dev.pitufos.client.mixin;

import dev.pitufos.client.render.ChunkEdits;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LevelChunk.class)
public class LevelChunkMixin implements ChunkEdits {
    @Unique private int pitufos$edits;

    @Override public int pitufos$edits() { return pitufos$edits; }

    @Inject(method = "setBlockState", at = @At("RETURN"))
    private void pitufos$blockChanged(CallbackInfoReturnable<BlockState> cir) {
        if (cir.getReturnValue() != null) pitufos$edits++;
    }

    @Inject(method = "replaceWithPacketData", at = @At("RETURN"))
    private void pitufos$resent(CallbackInfo ci) { pitufos$edits++; }
}
