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
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.AmethystClusterBlock;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.BeehiveBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.lighting.LayerLightEventListener;
import net.minecraft.world.phys.AABB;

/** One marker per kind per chunk, even in very large farms. */
public final class BaseClues {
    /** What the menu switches on and off. */
    public enum Group {
        AREAS("Active areas", "Where someone likely stays", 0xFFA692FF, Items.RECOVERY_COMPASS),
        PLAYERS("Players", "Players below the surface", 0xFF61ACFF, Items.PLAYER_HEAD),
        STORAGE("Storage", "Chests, furnaces, redstone", 0xFFFFC555, Items.CHEST),
        FARMS("Farms", "Tall plants, geodes, bees", 0xFF85E58A, Items.BAMBOO),
        BUILDS("Builds", "Torches, shafts, obsidian", 0xFFFF8954, Items.DEEPSLATE_BRICKS),
        HIDDEN("Hidden blocks", "Removed or hidden by server", 0xFFFF66D9, Items.GLASS);

        final String label, hint;
        final int color;
        final Item icon;

        Group(String label, String hint, int color, Item icon) {
            this.label = label;
            this.hint = hint;
            this.color = color;
            this.icon = icon;
        }
    }

    public enum Kind {
        STORAGE(Group.STORAGE, "Storage", 2, Items.CHEST),
        EQUIPMENT(Group.STORAGE, "Equipment", 6, Items.ENDER_CHEST),
        MACHINE(Group.STORAGE, "Machines", 3, Items.HOPPER),
        GROWTH(Group.FARMS, "Tall growth", 3, Items.BAMBOO),
        AREA(Group.AREAS, "Active area", 1, Items.RECOVERY_COMPASS),
        CRYSTAL(Group.FARMS, "Amethyst", 1, Items.AMETHYST_CLUSTER),
        BEES(Group.FARMS, "Bees", 2, Items.BEEHIVE),
        DISPLAY(Group.STORAGE, "Armor / frames", 2, Items.ARMOR_STAND),
        LIGHT(Group.BUILDS, "Lighting", 1, Items.TORCH),
        HIDDEN(Group.HIDDEN, "Hidden light", 6, Items.GLOWSTONE_DUST),
        DEEPSLATE(Group.BUILDS, "Crafted deepslate", 1, Items.DEEPSLATE_BRICKS),
        ROTATED(Group.BUILDS, "Rotated deepslate", 2, Items.DEEPSLATE),
        OBSIDIAN(Group.BUILDS, "Obsidian", 1, Items.OBSIDIAN),
        REDSTONE(Group.STORAGE, "Redstone parts", 2, Items.REDSTONE),
        DRIPSTONE(Group.FARMS, "Dripstone farm", 6, Items.POINTED_DRIPSTONE),
        SHAFT(Group.BUILDS, "Dug shaft", 6, Items.LADDER),
        GHOST(Group.HIDDEN, "Removed blocks", 2, Items.GLASS),
        LIVE(Group.PLAYERS, "Live Players", 15, Items.PLAYER_HEAD);

        final Group group;
        public final String label;
        final Item icon;
        final int weight;

        Kind(Group group, String label, int weight, Item icon) {
            this.group = group;
            this.icon = icon;
            this.label = label;
            this.weight = weight;
        }
    }

    /** Box over the whole 16x16 chunk, at the depth of what was found in it. */
    public static AABB chunkBox(int cx, int cz, int minY, int maxY) {
        int x = cx << 4, z = cz << 4;
        return new AABB(x, minY - 1, z, x + 16, Math.max(maxY + 2, minY + 4), z + 16);
    }

    static final Kind[] KINDS = Kind.values();
    static final Group[] GROUPS = Group.values();
    public record Marker(Kind kind, int count, BlockPos pos, AABB box, String player) {
        public String label() { return player == null ? kind.label : player; }
        public boolean live() { return kind == Kind.LIVE; }
        public int points() { return count * kind.weight; }
    }

    /**
     * What one chunk tells. {@code grown}/{@code growing} feed the area search; {@code mature}, {@code buds} and
     * {@code budding} describe its part of a geode; {@code hidden} means the server sent nothing for Y -16 to 31.
     */
    public record Scan(int cx, int cz, List<Marker> clues, int grown, boolean growing,
                       int mature, int buds, boolean budding, int cutLight, boolean hidden) {}

    private final int[] counts = new int[KINDS.length];
    private final BlockPos[] first = new BlockPos[KINDS.length];

    private void hit(Kind kind, BlockPos pos) {
        int index = kind.ordinal();
        if (counts[index]++ == 0) first[index] = pos.immutable();
    }

    public static List<Scan> scan(LevelChunk chunk, boolean scanShafts, boolean scanLights, boolean scanCuts, boolean paletteOnly) {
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
        int mature = 0, buds = 0, stuck = 0;
        boolean budding = false, growing = false, listedBud = false, listedCluster = false, hidden = true;
        for (int i = 0; i < sections.length; i++) {
            var section = sections[i];
            int sectionY = chunk.getSectionYFromSectionIndex(i);
            if (sectionY >= -1 && sectionY <= 1) hidden &= section.hasOnlyAir();
            if (paletteOnly && !section.hasOnlyAir()) {
                listedBud = listedBud || section.maybeHas(BaseClues::bud);
                listedCluster = listedCluster || section.maybeHas(st -> st.is(Blocks.AMETHYST_CLUSTER));
            }
            if (section.hasOnlyAir() || !section.maybeHas(BaseClues::interesting)) continue;
            int y0 = chunk.getSectionYFromSectionIndex(i) << 4;
            BlockState boring = null;
            for (int j = 0; j < 4096; j++) {
                int x = j & 15, y = j >> 8, z = (j >> 4) & 15;
                BlockState state = section.getBlockState(x, y, z);
                // terrain comes in long runs of one block
                if (state == boring) continue;
                Block block = state.getBlock();
                Kind kind = classify(state);
                if (kind == null) { boring = state; continue; }
                cursor.set(x0 + x, y0 + y, z0 + z);
                if (block == Blocks.BUDDING_AMETHYST) { budding = true; continue; }
                if (block == Blocks.AMETHYST_CLUSTER) mature++;
                if (bud(state)) {
                    buds++;
                    // only a bud on budding amethyst still grows
                    var support = cursor.relative(state.getValue(AmethystClusterBlock.FACING).getOpposite());
                    if (chunk.getLevel().getBlockState(support).is(Blocks.BUDDING_AMETHYST)) growing = true;
                    else stuck++;
                    continue;
                }
                if (kind == Kind.BEES) {
                    // a wild nest only counts once bees had time to fill it; a crafted hive counts double
                    if (block == Blocks.BEE_NEST && state.getValue(BeehiveBlock.HONEY_LEVEL) == 0) continue;
                    if (block == Blocks.BEEHIVE) clues.hit(kind, cursor);
                }
                if (kind == Kind.GROWTH && !tallPlant(chunk, cursor, block)) continue;
                if (kind == Kind.DRIPSTONE && !overCauldron(chunk, cursor)) continue;
                clues.hit(kind, cursor);
            }
        }

        if (scanShafts) shafts(chunk, clues, cursor);
        if (scanLights) hiddenLights(chunk, clues, cursor);

        int cutLight = scanCuts ? cutLight(chunk, cursor) : 0;

        List<Marker> markers = new ArrayList<>();
        for (Kind kind : KINDS) {
            int index = kind.ordinal();
            BlockPos pos = clues.first[index];
            if (pos != null) markers.add(new Marker(kind, clues.counts[index], pos, new AABB(pos), null));
        }
        // DonutSMP hides where the crystals are, but the palette still lists them
        if (paletteOnly) growing = listedBud;
        int grown = paletteOnly ? listedCluster ? 1 : 0 : mature + stuck;
        return List.of(new Scan(chunk.getPos().getMinBlockX() >> 4, chunk.getPos().getMinBlockZ() >> 4, markers,
            grown, growing, mature, buds, budding, cutLight, hidden));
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
        int bottom = chunk.getMinY(), top = Math.min(40, chunk.getMaxY());
        for (int x = 1; x < 15; x++) {
            for (int z = 1; z < 15; z++) {
                // any 8 blocks in a row cross one of these heights, so the rest is only read around a match
                for (int y = bottom + 7; y <= top; y += 8) {
                    if (!shaft(chunk, mayHoldShaft, cursor, x0 + x, y, z0 + z)) continue;
                    int low = y, high = y;
                    while (low > bottom && shaft(chunk, mayHoldShaft, cursor, x0 + x, low - 1, z0 + z)) low--;
                    while (high < top && shaft(chunk, mayHoldShaft, cursor, x0 + x, high + 1, z0 + z)) high++;
                    if (high - low >= 7) clues.hit(Kind.SHAFT, cursor.set(x0 + x, low + 7, z0 + z));
                    y += high - y & ~7;
                }
            }
        }
    }

    private static boolean shaft(LevelChunk chunk, boolean[] mayHoldShaft, BlockPos.MutableBlockPos cursor, int x, int y, int z) {
        return mayHoldShaft[chunk.getSectionIndex(y)] && chunk.getBlockState(cursor.set(x, y, z)).is(Blocks.AIR)
            && wall(chunk, cursor.set(x - 1, y, z)) && wall(chunk, cursor.set(x + 1, y, z))
            && wall(chunk, cursor.set(x, y, z - 1)) && wall(chunk, cursor.set(x, y, z + 1));
    }

    private static boolean bud(BlockState state) {
        return state.is(Blocks.SMALL_AMETHYST_BUD) || state.is(Blocks.MEDIUM_AMETHYST_BUD) || state.is(Blocks.LARGE_AMETHYST_BUD);
    }

    private static boolean interesting(BlockState state) { return classify(state) != null; }

    private static Kind classify(BlockState state) {
        Block b = state.getBlock();
        if (b == Blocks.CRAFTING_TABLE || b == Blocks.REPEATER || b == Blocks.COMPARATOR
                || b == Blocks.PISTON || b == Blocks.STICKY_PISTON || b == Blocks.OBSERVER
                || b == Blocks.REDSTONE_WIRE) return Kind.MACHINE;
        if (b == Blocks.BEEHIVE || b == Blocks.BEE_NEST) return Kind.BEES;
        if (b == Blocks.TORCH || b == Blocks.WALL_TORCH || b == Blocks.LANTERN
                || b == Blocks.SOUL_LANTERN || b == Blocks.SOUL_TORCH || b == Blocks.SOUL_WALL_TORCH
                || b == Blocks.SEA_LANTERN || b == Blocks.JACK_O_LANTERN) return Kind.LIGHT;
        if (b == Blocks.AMETHYST_CLUSTER || b == Blocks.BUDDING_AMETHYST || bud(state)) return Kind.CRYSTAL;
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

    /** Blocks worth reporting from {@link dev.pitufos.client.render.PaletteGhosts}: player-made, rarely left behind by terrain. */
    static boolean ghostClue(Block block) {
        if (block instanceof BaseEntityBlock) return true;
        Kind kind = classify(block.defaultBlockState());
        return kind == Kind.MACHINE || kind == Kind.LIGHT || kind == Kind.REDSTONE || kind == Kind.DEEPSLATE;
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
        if (!lightReady(level, cx, cz)) return;
        var near = new BlockPos.MutableBlockPos();
        var blockLight = level.getLightEngine().getLayerListener(LightLayer.BLOCK);
        for (int sectionY = level.getMinY() >> 4; sectionY < 0; sectionY++) {
            var layer = blockLight.getDataLayerData(SectionPos.of(cx, sectionY, cz));
            // most underground sections have no block light at all
            if (layer == null || layer.isEmpty()) continue;
            for (int i = 0; i < 4096; i++) {
                int x = i & 15, y = i >> 8, z = (i >> 4) & 15, light = layer.get(x, y, z);
                if (light < 1 || light > 5) continue;
                cursor.set((cx << 4) + x, (sectionY << 4) + y, (cz << 4) + z);
                if (chunk.getBlockState(cursor).getLightEmission() > 0) continue;
                boolean source = true;
                for (Direction d : Direction.values()) {
                    if (blockLight.getLightValue(near.setWithOffset(cursor, d)) > light) { source = false; break; }
                }
                if (source) clues.hit(Kind.HIDDEN, cursor);
            }
        }
    }

    /** Light from a neighbour that is missing or still queued reads as 0 and would fake a find on the border. */
    private static boolean lightReady(Level level, int cx, int cz) {
        var engine = level.getLightEngine();
        for (int x = cx - 1; x <= cx + 1; x++) for (int z = cz - 1; z <= cz + 1; z++)
            if (!level.hasChunk(x, z) || !engine.lightOnInColumn(SectionPos.getZeroNode(x, z))) return false;
        return !engine.hasLightWork();
    }

    /**
     * Light loses one level per block, so open space at 4 always has open neighbours at 3 or more. A neighbour at 0
     * means the server cut the light off, usually around crystals it hides. Counts those cells from Y -58 to 30.
     */
    private static int cutLight(LevelChunk chunk, BlockPos.MutableBlockPos cursor) {
        var level = chunk.getLevel();
        int cx = chunk.getPos().getMinBlockX() >> 4, cz = chunk.getPos().getMinBlockZ() >> 4, found = 0;
        if (!lightReady(level, cx, cz)) return 0;
        var light = level.getLightEngine().getLayerListener(LightLayer.BLOCK);
        var dark = new BlockPos.MutableBlockPos();
        for (int sectionY = -4; sectionY <= 1; sectionY++) {
            var layer = light.getDataLayerData(SectionPos.of(cx, sectionY, cz));
            if (layer == null || layer.isEmpty()) continue;
            for (int i = 0; i < 4096; i++) {
                int x = i & 15, y = i >> 8, z = (i >> 4) & 15, worldY = (sectionY << 4) + y;
                if (worldY < -58 || worldY > 30 || layer.get(x, y, z) != 4) continue;
                cursor.set((cx << 4) + x, worldY, (cz << 4) + z);
                if (!open(chunk.getBlockState(cursor))) continue;
                for (Direction d : Direction.values()) {
                    dark.setWithOffset(cursor, d);
                    if (light.getLightValue(dark) != 0 || !open(level.getBlockState(dark)) || nextToBright(light, dark)) continue;
                    found++;
                    break;
                }
            }
        }
        return found;
    }

    private static boolean nextToBright(LayerLightEventListener light, BlockPos pos) {
        for (Direction d : Direction.values()) if (light.getLightValue(pos.relative(d)) > 4) return true;
        return false;
    }

    private static boolean open(BlockState state) { return state.isAir() || state.is(Blocks.AMETHYST_CLUSTER); }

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
