package dev.pitufos.client.mixin;

import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(Minecraft.class)
public interface MinecraftAccessor {
    @Accessor("rightClickDelay") int pitufos$rightClickDelay();
    @Accessor("rightClickDelay") void pitufos$rightClickDelay(int ticks);
    @Invoker("pick") void pitufos$pick(float partial);
}
