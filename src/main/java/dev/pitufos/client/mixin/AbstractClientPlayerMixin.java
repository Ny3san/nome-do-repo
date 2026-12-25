package dev.pitufos.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.pitufos.client.modules.visual.Disguise;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.entity.player.PlayerSkin;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Disguise: the body, hand and cape. PolyPlus (OneClient) puts the account's real cape back here, so
 * PlayerInfoMixin alone is not enough; the priority makes this run after it and StreamHider (2000).
 */
@Mixin(value = AbstractClientPlayer.class, priority = 3000)
public class AbstractClientPlayerMixin {
    @ModifyReturnValue(method = "getSkin", at = @At("RETURN"))
    private PlayerSkin pitufos$skin(PlayerSkin skin) {
        return Disguise.skin(1, ((AbstractClientPlayer) (Object) this).getUUID(), skin);
    }
}
