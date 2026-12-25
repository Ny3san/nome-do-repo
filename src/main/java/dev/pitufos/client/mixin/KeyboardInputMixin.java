package dev.pitufos.client.mixin;

import dev.pitufos.client.modules.combat.KeyTaps;
import dev.pitufos.client.modules.movement.ToggleSprint;
import dev.pitufos.client.rotation.Rotations;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.KeyboardInput;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.Vec2;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(KeyboardInput.class)
abstract class KeyboardInputMixin extends ClientInput {
    @Inject(method = "tick", at = @At("RETURN"))
    private void pitufos$silentWalkKeys(CallbackInfo ci) {
        keyPresses = ToggleSprint.apply(keyPresses);
        Input keys = Rotations.walkKeys(this, KeyTaps.apply(keyPresses));
        if (keys == keyPresses) return;
        keyPresses = keys;
        moveVector = new Vec2((keys.left() ? 1 : 0) - (keys.right() ? 1 : 0),
            (keys.forward() ? 1 : 0) - (keys.backward() ? 1 : 0)).normalized();
    }
}
