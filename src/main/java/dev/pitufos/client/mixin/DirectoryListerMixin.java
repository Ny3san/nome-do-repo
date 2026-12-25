package dev.pitufos.client.mixin;

import dev.pitufos.client.modules.visual.RenderOptimizer;
import net.minecraft.client.renderer.texture.atlas.SpriteSource;
import net.minecraft.client.renderer.texture.atlas.sources.DirectoryLister;
import net.minecraft.server.packs.resources.ResourceManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Render Optimizer "Old Totem": puts the old texture in the item atlas next to the current one. */
@Mixin(DirectoryLister.class)
public class DirectoryListerMixin {
    @Shadow @Final private String sourcePath;

    @Inject(method = "run", at = @At("TAIL"))
    private void pitufos$oldTotem(ResourceManager manager, SpriteSource.Output output, CallbackInfo ci) {
        if (sourcePath.equals("item")) RenderOptimizer.loadOldTotem(output);
    }
}
