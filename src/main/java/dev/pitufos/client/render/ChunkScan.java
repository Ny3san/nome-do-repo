package dev.pitufos.client.render;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * Per-chunk cache for scans. A chunk is rescanned when it is a new chunk instance or a block in it
 * changed. What no block change announces (light, neighbours that load later) is picked up by one more
 * scan after MAX_AGE passes and a rare one after that. Every other pass costs one hash lookup per chunk.
 */
public final class ChunkScan<T> {
    private static final int MAX_AGE = 10;
    // a chunk that keeps changing, like a running farm, waits this many passes between scans
    private static final int EDIT_AGE = 5;
    // once scanned twice without a change, a chunk is refreshed this many times less often
    private static final int SETTLED = 8;
    // block-by-block scans are the expensive ones: rescan rarely and stop after this long per pass
    private static final int BLOCK_MAX_AGE = 50;
    private static final long BLOCK_SCAN_NANOS = 2_000_000;

    private static final class Entry<T> {
        LevelChunk chunk;
        int size, age, edits;
        boolean settled;
        List<T> items;
    }

    private final Long2ObjectOpenHashMap<Entry<T>> cache = new Long2ObjectOpenHashMap<>();
    private List<T> out = new ArrayList<>();
    private final Function<LevelChunk, List<T>> scanner;
    private final int blockScanBudget;
    private int pass, version;
    private boolean backlog;

    public ChunkScan(Function<LevelChunk, List<T>> scanner) { this(scanner, 0); }

    /** A positive budget also visits chunks without block entities, nearest first. */
    public ChunkScan(Function<LevelChunk, List<T>> scanner, int blockScanBudget) {
        this.scanner = scanner;
        this.blockScanBudget = blockScanBudget;
    }

    public void clear() {
        cache.clear();
        cache.trim();
        out = new ArrayList<>();
        backlog = false;
        version++;
    }

    /** Queues the chunks whose items match for another scan. They keep their items until it runs. */
    public void refresh(Predicate<List<T>> stale) {
        for (Entry<T> e : cache.values()) if (stale.test(e.items)) e.edits = -1;
    }

    /** Changes whenever {@link #collect} would return something else for the same area. */
    public int version() { return version; }

    /** True while loaded chunks still wait for their first scan. */
    public boolean busy() { return backlog; }

    /** Collects cached items for all loaded chunks within {@code radius} chunks of (pcx, pcz). The list is reused by the next call. */
    public List<T> collect(ClientLevel world, int pcx, int pcz, int radius) {
        pass++;
        out.clear();
        int remaining = blockScanBudget;
        boolean skipped = false;
        int side = 2 * radius + 1;
        // Allow a complete sweep before refreshing, so outer chunks also get a turn.
        int age = remaining > 0 ? Math.max(BLOCK_MAX_AGE, 1 + side * side / remaining) : MAX_AGE;
        long deadline = System.nanoTime() + BLOCK_SCAN_NANOS;
        for (var pos : BlockPos.spiralAround(new BlockPos(pcx, 0, pcz), radius, Direction.EAST, Direction.SOUTH)) {
            int cx = pos.getX(), cz = pos.getZ();
            ChunkAccess c = world.getChunk(cx, cz, ChunkStatus.FULL, false);
            long key = (((long) cx) << 32) | (cz & 0xFFFFFFFFL);
            if (!(c instanceof LevelChunk wc)) { if (cache.remove(key) != null) version++; continue; }
            int size = wc.getBlockEntities().size();
            Entry<T> e = cache.get(key);
            boolean fresh = e == null || e.chunk != wc;
            // new chunks go first: refreshing near ones would starve the far ones
            int edits = ((ChunkEdits) wc).pitufos$edits();
            boolean changed = fresh || e.size != size || e.edits != edits && pass - e.age >= EDIT_AGE;
            if (changed || !backlog && pass - e.age >= (e.settled ? SETTLED * age : age)) {
                if (blockScanBudget > 0 && (remaining == 0 || remaining < blockScanBudget && System.nanoTime() > deadline)) {
                    skipped |= fresh;
                    if (fresh && e != null) version++;
                    if (!fresh && e.size == size) out.addAll(e.items);
                    continue;
                }
                remaining--;
                if (e == null) { e = new Entry<>(); cache.put(key, e); }
                e.chunk = wc;
                e.size = size;
                e.edits = edits;
                e.settled = !changed;
                e.age = pass;
                List<T> items = size == 0 && blockScanBudget == 0 ? List.of() : scanner.apply(wc);
                if (!items.equals(e.items)) version++;
                e.items = items;
            }
            out.addAll(e.items);
        }
        backlog = skipped;
        // drop chunks that left the window
        if ((pass & 15) == 0) {
            for (var it = cache.keySet().iterator(); it.hasNext(); ) {
                long k = it.nextLong();
                int cx = (int) (k >> 32), cz = (int) k;
                if (Math.abs(cx - pcx) > radius || Math.abs(cz - pcz) > radius) it.remove();
            }
        }
        return out;
    }
}
