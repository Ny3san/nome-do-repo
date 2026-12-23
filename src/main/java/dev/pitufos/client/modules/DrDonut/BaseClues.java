package dev.pitufos.client.modules.DrDonut;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import java.util.Set;
import java.util.stream.Collectors;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.AbstractCauldronBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;

/** One marker per kind per chunk, even in very large farms. */
public final class BaseClues {
    public enum Kind {
        STORAGE("Storage", 2, 0xFFFFC555, Items.CHEST, "Storage"),
        EQUIPMENT("Equipment", 6, 0xFF56DEFF, Items.ENDER_CHEST, "Gear"),
        MACHINE("Machines", 3, 0xFFFF8954, Items.HOPPER, "Machines"),
        GROWTH("Tall growth", 3, 0xFF85E58A, Items.BAMBOO, "Growth"),
        CRYSTAL("Amethyst", 1, 0xFFD69AFF, Items.AMETHYST_CLUSTER, "Amethyst"),
        LIGHT("Lighting", 1, 0xFFFFF19A, Items.TORCH, "Lighting"),
        HIDDEN("Hidden light", 6, 0xFFFF66D9, Items.GLOWSTONE_DUST, "Hidden light"),
        DEEPSLATE("Crafted deepslate", 1, 0xFFB1B9D9, Items.DEEPSLATE_BRICKS, "Masonry"),
        ROTATED("Rotated deepslate", 2, 0xFF849BDF, Items.DEEPSLATE, "Rotated"),
        OBSIDIAN("Obsidian", 1, 0xFFAF8BFF, Items.OBSIDIAN, "Obsidian"),
        REDSTONE("Redstone parts", 2, 0xFFFF646F, Items.REDSTONE, "Redstone"),
        DRIPSTONE("Dripstone farm", 6, 0xFFECA478, Items.POINTED_DRIPSTONE, "Dripstone"),
        SHAFT("Dug shaft", 6, 0xFF5FD9BF, Items.LADDER, "Shaft"),
        LIVE("Live Players", 15, 0xFF61ACFF, Items.PLAYER_HEAD, "Players");

        public final String label, caption;
        final Item icon;
        final int weight, color;

        Kind(String label, int weight, int color, Item icon, String caption) {
            this.icon = icon;
            this.caption = caption;
            this.label = label;
            this.weight = weight;
            this.color = color;
        }
    }

    /** Box over the whole 16x16 chunk, at the depth of what was found in it. */
    public static AABB chunkBox(int cx, int cz, int minY, int maxY) {
        int x = cx << 4, z = cz << 4;
        return new AABB(x, minY - 1, z, x + 16, Math.max(maxY + 2, minY + 4), z + 16);
    }

    static final Kind[] KINDS = Kind.values();
    public record Marker(Kind kind, int count, BlockPos pos, AABB box, String player) {
        public String label() { return player == null ? kind.label : player; }
        public boolean live() { return kind == Kind.LIVE; }
        public int points() { return count * kind.weight; }
    }

    private final int[] counts = new int[KINDS.length];
    private final BlockPos[] first = new BlockPos[KINDS.length];

    private void hit(Kind kind, BlockPos pos) {
        int index = kind.ordinal();
        if (counts[index]++ == 0) first[index] = pos.immutable();
    }

    public static List<List<Marker>> scan(LevelChunk chunk, boolean scanShafts, boolean scanLights) {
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
                BlockState state = section.getBlockState(x, y, z);
                Block block = state.getBlock();
                Kind kind = classify(state);
                if (kind == null) continue;
                if ((block == Blocks.CALCITE || block == Blocks.SMOOTH_BASALT) && y0 + y >= 40) continue; // geode shells only
                cursor.set(x0 + x, y0 + y, z0 + z);
                if (kind == Kind.GROWTH && !tallPlant(chunk, cursor, block)) continue;
                if (kind == Kind.DRIPSTONE && !overCauldron(chunk, cursor)) continue;
                clues.hit(kind, cursor);
            }
        }

        if (scanShafts) shafts(chunk, clues, cursor);
        if (scanLights) hiddenLights(chunk, clues, cursor);

        List<Marker> markers = new ArrayList<>();
        for (Kind kind : KINDS) {
            int index = kind.ordinal();
            BlockPos pos = clues.first[index];
            if (pos != null) markers.add(new Marker(kind, clues.counts[index], pos, new AABB(pos), null));
        }
        return markers.isEmpty() ? List.of() : List.of(markers);
    }

    private static void shafts(LevelChunk chunk, BaseClues clues, BlockPos.MutableBlockPos cursor) {
        var sections = chunk.getSections();
        int x0 = chunk.getPos().getMinBlockX(), z0 = chunk.getPos().getMinBlockZ();
        // Hand-dug shaft: 8+ tall 1x1 column of AIR (natural caves use CAVE_AIR) walled on all four sides.
        // shortcut: skips the chunk's edge columns and anything above Y 40; read neighbour chunks if shafts get missed.
        // only sections that hold both AIR and something else can contain a shaft
        boolean[] mayHoldShaft = new boolean[sections.length];
        for (int i = 0; i < sections.length; i++) {
            mayHoldShaft[i] = !sections[i].hasOnlyAir() && sections[i].maybeHas(st -> st.is(Blocks.AIR));
        }
        for (int x = 1; x < 15; x++) {
            for (int z = 1; z < 15; z++) {
                int run = 0;
                for (int y = chunk.getMinY(); y <= Math.min(40, chunk.getMaxY()); y++) {
                    if (!mayHoldShaft[chunk.getSectionIndex(y)]) { run = 0; continue; }
                    boolean open = chunk.getBlockState(cursor.set(x0 + x, y, z0 + z)).is(Blocks.AIR)
                        && wall(chunk, cursor.set(x0 + x - 1, y, z0 + z)) && wall(chunk, cursor.set(x0 + x + 1, y, z0 + z))
                        && wall(chunk, cursor.set(x0 + x, y, z0 + z - 1)) && wall(chunk, cursor.set(x0 + x, y, z0 + z + 1));
                    run = open ? run + 1 : 0;
                    if (run == 8) clues.hit(Kind.SHAFT, cursor.set(x0 + x, y, z0 + z));
                }
            }
        }

    }

    private static boolean interesting(BlockState state) { return classify(state) != null; }

    private static Kind classify(BlockState state) {
        Block b = state.getBlock();
        if (b == Blocks.CRAFTING_TABLE || b == Blocks.REPEATER || b == Blocks.COMPARATOR
                || b == Blocks.PISTON || b == Blocks.STICKY_PISTON || b == Blocks.OBSERVER
                || b == Blocks.REDSTONE_WIRE || b == Blocks.BEEHIVE) return Kind.MACHINE;
        if (b == Blocks.TORCH || b == Blocks.WALL_TORCH || b == Blocks.LANTERN
                || b == Blocks.SOUL_LANTERN || b == Blocks.SOUL_TORCH || b == Blocks.SOUL_WALL_TORCH
                || b == Blocks.SEA_LANTERN || b == Blocks.JACK_O_LANTERN) return Kind.LIGHT;
        if (b == Blocks.AMETHYST_CLUSTER || b == Blocks.LARGE_AMETHYST_BUD || b == Blocks.MEDIUM_AMETHYST_BUD
                || b == Blocks.SMALL_AMETHYST_BUD || b == Blocks.BUDDING_AMETHYST || b == Blocks.AMETHYST_BLOCK
                || b == Blocks.CALCITE || b == Blocks.SMOOTH_BASALT) return Kind.CRYSTAL;
        if (b == Blocks.BAMBOO || b == Blocks.KELP || b == Blocks.CAVE_VINES || b == Blocks.VINE) return Kind.GROWTH;
        if (b == Blocks.OBSIDIAN) return Kind.OBSIDIAN;
        // natural deepslate is always upright
        if (b == Blocks.DEEPSLATE) return state.getValue(RotatedPillarBlock.AXIS) == Direction.Axis.Y ? null : Kind.ROTATED;
        if (b == Blocks.POINTED_DRIPSTONE) return Kind.DRIPSTONE;
        if (b == Blocks.REDSTONE_TORCH || b == Blocks.REDSTONE_WALL_TORCH || b == Blocks.REDSTONE_BLOCK
                || b == Blocks.REDSTONE_LAMP || b == Blocks.LEVER || b == Blocks.TARGET
                || b == Blocks.DAYLIGHT_DETECTOR) return Kind.REDSTONE;
        return CRAFTED_DEEPSLATE.contains(b) ? Kind.DEEPSLATE : null;
    }

    private static boolean overCauldron(LevelChunk chunk, BlockPos.MutableBlockPos cursor) {
        int start = cursor.getY();
        boolean found = false;
        for (int i = 1; i <= 11 && !found; i++) {
            found = chunk.getBlockState(cursor.setY(start - i)).getBlock() instanceof AbstractCauldronBlock;
        }
        cursor.setY(start);
        return found;
    }

    private static boolean wall(LevelChunk chunk, BlockPos pos) { return !chunk.getBlockState(pos).isAir(); }

    // resolved once: the scan asks for every block in a section
    private static final Set<Block> CRAFTED_DEEPSLATE = BuiltInRegistries.BLOCK.stream()
        .filter(BaseClues::craftedDeepslate).collect(Collectors.toSet());

    private static boolean craftedDeepslate(Block block) {
        String path = BuiltInRegistries.BLOCK.getKey(block).getPath();
        return path.startsWith("cobbled_deepslate") || path.startsWith("polished_deepslate")
            || path.startsWith("deepslate_brick") || path.startsWith("deepslate_tile") || path.equals("chiseled_deepslate");
    }

    /**
     * Anti-xray swaps blocks but often leaves the server's light data. Spread light always has a brighter
     * neighbour, so a lit, non-emitting block without one is where something glowing was removed.
     * Limited to faint light (amethyst gives 1-5) below Y 0.
     */
    private static void hiddenLights(LevelChunk chunk, BaseClues clues, BlockPos.MutableBlockPos cursor) {
        var level = chunk.getLevel();
        int cx = chunk.getPos().getMinBlockX() >> 4, cz = chunk.getPos().getMinBlockZ() >> 4;
        // light read from a missing neighbour chunk is 0 and would fake a source on the border
        if (!level.hasChunk(cx - 1, cz) || !level.hasChunk(cx + 1, cz) || !level.hasChunk(cx, cz - 1) || !level.hasChunk(cx, cz + 1)) return;
        var near = new BlockPos.MutableBlockPos();
        for (int y = level.getMinY(); y < 0; y++) for (int z = cz << 4; z < (cz << 4) + 16; z++) for (int x = cx << 4; x < (cx << 4) + 16; x++) {
            int light = level.getBrightness(LightLayer.BLOCK, cursor.set(x, y, z));
            if (light < 1 || light > 5 || chunk.getBlockState(cursor).getLightEmission() > 0) continue;
            boolean source = true;
            for (Direction d : Direction.values()) {
                if (level.getBrightness(LightLayer.BLOCK, near.setWithOffset(cursor, d)) > light) { source = false; break; }
            }
            if (source) clues.hit(Kind.HIDDEN, cursor);
        }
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
