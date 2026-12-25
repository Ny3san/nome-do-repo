package dev.pitufos.client.render;

/** Added to every LevelChunk by LevelChunkMixin: goes up when a block changes or the server resends the chunk. */
public interface ChunkEdits {
    int pitufos$edits();
}
