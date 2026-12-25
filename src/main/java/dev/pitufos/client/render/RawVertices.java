package dev.pitufos.client.render;

import com.mojang.blaze3d.vertex.VertexFormat;

/** On {@code BufferBuilder}: takes finished vertices in one copy instead of one call per attribute. */
public interface RawVertices {
    /** False, with nothing written, if this buffer wants another format. Lines come with every vertex twice. */
    boolean pitufos$append(VertexFormat format, long address, int count);
}
