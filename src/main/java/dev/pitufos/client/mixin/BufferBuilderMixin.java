package dev.pitufos.client.mixin;

import com.mojang.blaze3d.PrimitiveTopology;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.pitufos.client.render.RawVertices;
import org.lwjgl.system.MemoryUtil;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

@Mixin(BufferBuilder.class)
public abstract class BufferBuilderMixin implements RawVertices {
    @Shadow @Final private ByteBufferBuilder buffer;
    @Shadow @Final private VertexFormat format;
    @Shadow @Final private PrimitiveTopology primitiveTopology;
    @Shadow @Final private int vertexSize;
    @Shadow private long vertexPointer;
    @Shadow private int vertices;

    @Shadow protected abstract void ensureBuilding();
    @Shadow protected abstract void endLastVertex();

    @Override
    public boolean pitufos$append(VertexFormat wanted, long address, int count) {
        // shader mods swap in formats of their own size
        if (format != wanted || vertexSize != wanted.getVertexSize() || count <= 0 || vertices > 0xFFFFFF - count - 1) return false;
        ensureBuilding();
        endLastVertex();
        // the builder doubles the last vertex of a line itself, when the next one starts or the mesh ends
        int written = primitiveTopology == PrimitiveTopology.LINES ? count - 1 : count;
        long to = buffer.reserve(written * vertexSize);
        MemoryUtil.memCopy(address, to, (long) written * vertexSize);
        vertexPointer = to + (long) (written - 1) * vertexSize;
        vertices += written;
        return true;
    }
}
