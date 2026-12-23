package dev.pitufos.client.render;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * Per-chunk cache for block-entity scans. A chunk is only rescanned when it is a new
 * chunk instance, its block-entity count changed, or the entry is older than MAX_AGE
 * passes. Every other pass costs one hash lookup per chunk instead of walking all
 * block entities and allocating boxes.
 */
public final class ChunkScan<T> {
    private static final int MAX_AGE = 10;
    // block-by-block scans are the expensive ones: rescan rarely and stop after this long per pass
    private static final int BLOCK_MAX_AGE = 50;
    private static final long BLOCK_SCAN_NANOS = 2_000_000;

    private static final class Entry<T> {
        LevelChunk chunk;
        int size, age;
        List<T> items;
    }

    private final Map<Long, Entry<T>> cache = new HashMap<>();
    private final Function<LevelChunk, List<T>> scanner;
    private final int blockScanBudget;
    private int pass;

    public ChunkScan(Function<LevelChunk, List<T>> scanner) { this(scanner, 0); }

    /** A positive budget also visits chunks without block entities, nearest first. */
    public ChunkScan(Function<LevelChunk, List<T>> scanner, int blockScanBudget) {
        this.scanner = scanner;
        this.blockScanBudget = blockScanBudget;
    }

    public void clear() { cache.clear(); }

    /** Collects cached items for all loaded chunks within {@code radius} chunks of (pcx, pcz). */
    public List<T> collect(ClientLevel world, int pcx, int pcz, int radius) {
        pass++;
        List<T> out = new ArrayList<>();
        int remaining = blockScanBudget;
        int side = 2 * radius + 1;
        // Allow a complete sweep before refreshing, so outer chunks also get a turn.
        int age = remaining > 0 ? Math.max(BLOCK_MAX_AGE, 1 + side * side / remaining) : MAX_AGE;
        long deadline = System.nanoTime() + BLOCK_SCAN_NANOS;
        for (var pos : BlockPos.spiralAround(new BlockPos(pcx, 0, pcz), radius, Direction.EAST, Direction.SOUTH)) {
            int cx = pos.getX(), cz = pos.getZ();
            ChunkAccess c = world.getChunk(cx, cz, ChunkStatus.FULL, false);
            long key = (((long) cx) << 32) | (cz & 0xFFFFFFFFL);
            if (!(c instanceof LevelChunk wc)) { cache.remove(key); continue; }
            int size = wc.getBlockEntities().size();
            Entry<T> e = cache.get(key);
            if (e == null || e.chunk != wc || e.size != size || pass - e.age >= age) {
                if (blockScanBudget > 0 && (remaining == 0 || remaining < blockScanBudget && System.nanoTime() > deadline)) {
                    if (e != null && e.chunk == wc && e.size == size) out.addAll(e.items);
                    continue;
                }
                remaining--;
                if (e == null) { e = new Entry<>(); cache.put(key, e); }
                e.chunk = wc;
                e.size = size;
                e.age = pass;
                e.items = size == 0 && blockScanBudget == 0 ? List.of() : scanner.apply(wc);
            }
            out.addAll(e.items);
        }
        // drop chunks that left the window
        if ((pass & 15) == 0) {
            for (Iterator<Long> it = cache.keySet().iterator(); it.hasNext(); ) {
                long k = it.next();
                int cx = (int) (k >> 32), cz = (int) k;
                if (Math.abs(cx - pcx) > radius || Math.abs(cz - pcz) > radius) it.remove();
            }
        }
        return out;
    }
}
