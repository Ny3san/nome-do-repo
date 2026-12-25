package dev.pitufos.client.mixin;

import dev.pitufos.client.modules.combat.InstaCart;
import dev.pitufos.client.modules.visual.RenderOptimizer;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MultiPlayerGameMode.class)
public class MultiPlayerGameModeMixin {
    /** Render Optimizer "Crystal Optimize": at the end of attack, so the packet and the local hit are already done. See Marlow's MultiPlayerGameModeMixin. */
    @Inject(method = "attack", at = @At("TAIL"))
    private void pitufos$crystalAttacked(Player player, Entity entity, CallbackInfo ci) {
        if (entity instanceof EndCrystal crystal) RenderOptimizer.crystalAttacked(crystal);
    }

    /** Insta Cart: the bow goes off one tick later, once the server has the rotation of the turned shot. */
    @Inject(method = "releaseUsingItem", at = @At("HEAD"), cancellable = true)
    private void pitufos$keepBowDrawn(Player player, CallbackInfo ci) { if (InstaCart.turning()) ci.cancel(); }
}
