package dev.pitufos.client.render;

import dev.pitufos.client.memory.Layers;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.BiConsumer;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.AABB;

/**
 * Blocks a section's palette still lists although no position uses them: they were removed since the server
 * loaded the chunk, or the server hides them. Only the 16x16x16 section is known, never the exact block.
 *
 * <p>One result per chunk, shared by every module and owned by the WORLD layer. It is read once, soon after
 * the chunk arrives, so most blocks the player breaks later do not count.
 * shortcut: a chunk the server resends in place keeps its first result; clear it on resend if that matters.
 */
public final class PaletteGhosts {
    public record Section(AABB box, Set<Block> blocks) {}

    // all modules together may spend this long reading new chunks per tick
    private static final long TICK_NANOS = 50_000_000, BUDGET_NANOS = 2_000_000;
    private static final Map<LevelChunk, List<Section>> CACHE = new WeakHashMap<>();
    private static long windowStart, spent;

    static { Layers.onRelease(Layers.Layer.WORLD, CACHE::clear); }

    private PaletteGhosts() {}

    /** Visits the ghost sections of loaded chunks around (pcx, pcz). New chunks fill in over the next ticks, nearest first. */
    public static void forEach(ClientLevel level, int pcx, int pcz, int radius, BiConsumer<LevelChunk, Section> visitor) {
        for (var pos : BlockPos.spiralAround(new BlockPos(pcx, 0, pcz), radius, Direction.EAST, Direction.SOUTH)) {
            if (!(level.getChunk(pos.getX(), pos.getZ(), ChunkStatus.FULL, false) instanceof LevelChunk chunk)) continue;
            List<Section> sections = of(chunk);
            for (int i = 0; i < sections.size(); i++) visitor.accept(chunk, sections.get(i));
        }
    }

    private static List<Section> of(LevelChunk chunk) {
        List<Section> known = CACHE.get(chunk);
        if (known != null) return known;
        long start = System.nanoTime();
        if (start - windowStart >= TICK_NANOS) { windowStart = start; spent = 0; }
        if (spent >= BUDGET_NANOS) return List.of();
        List<Section> found = new ArrayList<>(0);
        var sections = chunk.getSections();
        int x = chunk.getPos().getMinBlockX(), z = chunk.getPos().getMinBlockZ();
        for (int i = 0; i < sections.length; i++) {
            Set<Block> blocks = ghosts(sections[i]);
            if (blocks.isEmpty()) continue;
            int y = chunk.getSectionYFromSectionIndex(i) << 4;
            found.add(new Section(new AABB(x, y, z, x + 16, y + 16, z + 16), blocks));
        }
        CACHE.put(chunk, found);
        spent += System.nanoTime() - start;
        return found;
    }

    static Set<Block> ghosts(LevelChunkSection section) {
        Set<Block> listed = new HashSet<>();
        // never matching makes maybeHas walk the whole palette; true means the section uses the global one, which lists everything
        boolean global = section.maybeHas(state -> {
            if (!state.isAir()) listed.add(state.getBlock());
            return false;
        });
        if (global || listed.isEmpty()) return Set.of();
        // compared by block, not state: an opened door or a lit furnace is still there
        BlockState last = null;
        for (int i = 0; i < 4096; i++) {
            BlockState state = section.getBlockState(i & 15, i >> 8, (i >> 4) & 15);
            if (state == last) continue;
            last = state;
            // most sections have no ghost and stop here early
            if (listed.remove(state.getBlock()) && listed.isEmpty()) return Set.of();
        }
        return listed;
    }
}
