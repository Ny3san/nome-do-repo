package dev.pitufos.client.modules.DrDonut;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;

/** One marker per kind per chunk, even in very large farms. */
final class BaseClues {
    enum Kind {
        STORAGE("Storage", 2, 0xFFFFC555),
        EQUIPMENT("Equipment", 6, 0xFF56DEFF),
        MACHINE("Machines", 3, 0xFFFF8954),
        GROWTH("Tall growth", 3, 0xFF85E58A),
        CRYSTAL("Amethyst", 1, 0xFFD69AFF),
        LIGHT("Lighting", 1, 0xFFFFF19A);

        final String label;
        final int weight, color;

        Kind(String label, int weight, int color) {
            this.label = label;
            this.weight = weight;
            this.color = color;
        }
    }

    static final Kind[] KINDS = Kind.values();
    record Marker(Kind kind, int count, BlockPos pos, AABB box) {
        int points() { return count * kind.weight; }
    }

    private final int[] counts = new int[KINDS.length];
    private final BlockPos[] first = new BlockPos[KINDS.length];

    private void hit(Kind kind, BlockPos pos) {
        int index = kind.ordinal();
        if (counts[index]++ == 0) first[index] = pos.immutable();
    }

    static List<List<Marker>> scan(LevelChunk chunk) {
        BaseClues clues = new BaseClues();
        for (var entity : chunk.getBlockEntities().values()) {
            BlockPos pos = entity.getBlockPos();
            if (entity instanceof ShulkerBoxBlockEntity || entity instanceof EnderChestBlockEntity
                    || entity instanceof BeaconBlockEntity || entity instanceof EnchantingTableBlockEntity) {
                clues.hit(Kind.EQUIPMENT, pos);
            } else if (entity instanceof ChestBlockEntity || entity instanceof BarrelBlockEntity) {
                clues.hit(Kind.STORAGE, pos);
            } else if (entity instanceof HopperBlockEntity || entity instanceof AbstractFurnaceBlockEntity
                    || entity instanceof DispenserBlockEntity || entity instanceof CrafterBlockEntity
                    || entity instanceof BrewingStandBlockEntity) {
                clues.hit(Kind.MACHINE, pos);
            }
        }

        var sections = chunk.getSections();
        var cursor = new BlockPos.MutableBlockPos();
        int x0 = chunk.getPos().getMinBlockX(), z0 = chunk.getPos().getMinBlockZ();
        for (int i = 0; i < sections.length; i++) {
            var section = sections[i];
            if (section.hasOnlyAir() || !section.maybeHas(BaseClues::interesting)) continue;
            int y0 = chunk.getSectionYFromSectionIndex(i) << 4;
            for (int j = 0; j < 4096; j++) {
                int x = j & 15, y = j >> 8, z = (j >> 4) & 15;
                Block block = section.getBlockState(x, y, z).getBlock();
                Kind kind = classify(block);
                if (kind == null) continue;
                cursor.set(x0 + x, y0 + y, z0 + z);
                if (kind == Kind.GROWTH && !tallPlant(chunk, cursor, block)) continue;
                clues.hit(kind, cursor);
            }
        }

        List<Marker> markers = new ArrayList<>();
        for (Kind kind : KINDS) {
            int index = kind.ordinal();
            BlockPos pos = clues.first[index];
            if (pos != null) markers.add(new Marker(kind, clues.counts[index], pos, new AABB(pos)));
        }
        return markers.isEmpty() ? List.of() : List.of(markers);
    }

    private static boolean interesting(BlockState state) { return classify(state.getBlock()) != null; }

    private static Kind classify(Block b) {
        if (b == Blocks.CRAFTING_TABLE || b == Blocks.REPEATER || b == Blocks.COMPARATOR
                || b == Blocks.PISTON || b == Blocks.STICKY_PISTON || b == Blocks.OBSERVER
                || b == Blocks.REDSTONE_WIRE || b == Blocks.BEEHIVE) return Kind.MACHINE;
        if (b == Blocks.TORCH || b == Blocks.WALL_TORCH || b == Blocks.LANTERN
                || b == Blocks.SOUL_LANTERN || b == Blocks.SOUL_TORCH || b == Blocks.SOUL_WALL_TORCH
                || b == Blocks.SEA_LANTERN || b == Blocks.JACK_O_LANTERN) return Kind.LIGHT;
        if (b == Blocks.AMETHYST_CLUSTER) return Kind.CRYSTAL;
        if (b == Blocks.BAMBOO || b == Blocks.KELP || b == Blocks.CAVE_VINES || b == Blocks.VINE) return Kind.GROWTH;
        return null;
    }

    // Count each uninterrupted column once, including columns that cross section boundaries.
    private static boolean tallPlant(LevelChunk chunk, BlockPos.MutableBlockPos cursor, Block tip) {
        boolean hanging = tip == Blocks.CAVE_VINES || tip == Blocks.VINE;
        int step = hanging ? 1 : -1;
        int length = tip == Blocks.BAMBOO ? 14 : tip == Blocks.CAVE_VINES ? 20 : 16;
        Block stem = tip == Blocks.KELP ? Blocks.KELP_PLANT : tip == Blocks.CAVE_VINES ? Blocks.CAVE_VINES_PLANT : tip;
        int start = cursor.getY();
        if (stem == tip && chunk.getBlockState(cursor.setY(start - step)).getBlock() == tip) return false;
        for (int i = 1; i < length; i++) {
            if (chunk.getBlockState(cursor.setY(start + i * step)).getBlock() != stem) return false;
        }
        cursor.setY(start);
        return true;
    }
}
