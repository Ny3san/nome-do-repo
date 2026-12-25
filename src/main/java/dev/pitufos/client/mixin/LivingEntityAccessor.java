package dev.pitufos.client.mixin;

import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(LivingEntity.class)
public interface LivingEntityAccessor {
    /** Game time of the last spear charge hit the server confirmed; negative when there was none. */
    @Accessor("lastKineticHitFeedbackTime") long pitufos$lastSpearHit();
}
