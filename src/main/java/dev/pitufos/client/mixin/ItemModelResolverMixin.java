package dev.pitufos.client.mixin;

import dev.pitufos.client.modules.visual.RenderOptimizer;
import net.minecraft.client.renderer.item.ItemModelResolver;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Render Optimizer "Old Totem": hand, inventory, ground and totem pop all resolve their model here. */
@Mixin(ItemModelResolver.class)
public class ItemModelResolverMixin {
    @ModifyVariable(method = "appendItemLayers", at = @At("STORE"))
    private Identifier pitufos$oldTotem(Identifier model) {
        return RenderOptimizer.on(m -> m.oldTotem) ? RenderOptimizer.oldTotemModel(model) : model;
    }
}
