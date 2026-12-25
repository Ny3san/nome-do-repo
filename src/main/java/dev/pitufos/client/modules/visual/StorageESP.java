package dev.pitufos.client.modules.visual;

import dev.pitufos.client.module.Category;
import dev.pitufos.client.module.Module;
import dev.pitufos.client.memory.Layers;
import dev.pitufos.client.render.ChunkScan;
import dev.pitufos.client.render.EspDraw;
import dev.pitufos.client.render.PaletteGhosts;
import dev.pitufos.client.render.TargetRenderer;
import dev.pitufos.client.render.TargetSet;
import dev.pitufos.client.render.Colors;
import dev.pitufos.client.setting.*;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.item.DyeColor;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;

/** Highlights chests, hoppers, shulker boxes (and a few other storage blocks). */
public class StorageESP extends Module {
    private enum Type { CHEST, TRAPPED, ENDER, BARREL, HOPPER, SHULKER, MACHINE }

    private record Target(AABB box, Type type, int shulkerRgb, double cx, double cy, double cz) {}

    // --- general
    private final HeaderSetting hTargets = add(new HeaderSetting("Targets"));
    private final BoolSetting chests = add(new BoolSetting("Chests", true));
    private final BoolSetting trapped = add(new BoolSetting("Trapped Chests", true));
    private final BoolSetting ender = add(new BoolSetting("Ender Chests", true));
    private final BoolSetting barrels = add(new BoolSetting("Barrels", true));
    private final BoolSetting hoppers = add(new BoolSetting("Hoppers", true));
    private final BoolSetting shulkers = add(new BoolSetting("Shulker Boxes", true));
    private final BoolSetting machines = add(new BoolSetting("Machines", false)
        .desc("Furnaces, dispensers, droppers, crafters and brewing stands. Villages have many."));
    private final BoolSetting ghosts = add(new BoolSetting("Removed / Hidden", true).desc("Also mark the 16x16x16 area whose block palette still lists a storage block that is not visible there: removed, or hidden by the server."));
    private final HeaderSetting hDisplay = add(new HeaderSetting("Display"));
    private final ModeSetting style = add(new ModeSetting("Style", "Both", EspDraw.STYLES).desc("Outline, filled box or both."));
    private final NumberSetting lineWidth = add(new NumberSetting("Line Width", 2.0, 0.5, 8.0, 0.5).desc("Thickness of the outline."));
    private final NumberSetting fillAlpha = add(new NumberSetting("Fill Opacity", 0.25, 0.02, 1.0, 0.01).desc("Opacity multiplier of the filled box."));
    private final NumberSetting range = add(new NumberSetting("Range", 96, 8, 256, 4).suffix("m").desc("Maximum distance to highlight."));
    private final BoolSetting walls = add(new BoolSetting("Through Walls", true).desc("Draw even when blocks are in the way."));
    private final BoolSetting fade = add(new BoolSetting("Distance Fade", false).desc("Fade highlights out towards the range limit."));
    private final HeaderSetting hLines = add(new HeaderSetting("Lines"));
    private final BoolSetting tracers = add(new BoolSetting("Tracers", false).desc("Draw a line from your crosshair to each storage."));
    private final BoolSetting tracerTypeColor = add(new BoolSetting("Tracer Uses Type Color", true));
    private final ColorSetting tracerColor = add(new ColorSetting("Tracer Color", "#FFFFFFC8"));
    private final HeaderSetting hColors = add(new HeaderSetting("Colors"));
    private final ColorSetting cChest = add(new ColorSetting("Chest", "#FFAA00"));
    private final ColorSetting cTrapped = add(new ColorSetting("Trapped Chest", "#FF3C3C"));
    private final ColorSetting cEnder = add(new ColorSetting("Ender Chest", "#AA3CFF"));
    private final ColorSetting cBarrel = add(new ColorSetting("Barrel", "#966432"));
    private final ColorSetting cHopper = add(new ColorSetting("Hopper", "#8C8C96"));
    private final ColorSetting cShulker = add(new ColorSetting("Shulker Box", "#FF69DC"));
    private final ColorSetting cMachine = add(new ColorSetting("Machine", "#5CC8FF"));
    private final BoolSetting dyeColors = add(new BoolSetting("Use Shulker Dye Color", false).desc("Colour shulkers by their dye instead of the colour above."));
    private final BoolSetting sameFill = add(new BoolSetting("Fill Matches Outline", true).desc("Use the outline colour for the filled box."));
    private final ColorSetting fillColor = add(new ColorSetting("Custom Fill", "#FFFFFF"));

    private final TargetSet set = new TargetSet();
    private final TargetRenderer.Style rs = new TargetRenderer.Style();
    private final int[] palette = new int[Type.values().length * 4];
    private int tickCounter;
    private final ChunkScan<Target> scanner = new ChunkScan<>(this::scanChunk);

    public StorageESP() {
        super("StorageESP", "Highlights chests, hoppers, shulker boxes and other storage blocks.", Category.VISUAL, "ESP");
        fillColor.visibleWhen(() -> !sameFill.on());
        tracerTypeColor.visibleWhen(tracers::on);
        tracerColor.visibleWhen(() -> tracers.on() && !tracerTypeColor.on());
        fillAlpha.visibleWhen(() -> !style.is("Outline"));
        sameFill.visibleWhen(() -> !style.is("Outline"));
        fillColor.visibleWhen(() -> !style.is("Outline") && !sameFill.on());
        Layers.onRelease(Layers.Layer.WORLD, this::releaseWorld);
    }

    // WORLD layer: drop the chunk cache and the off-heap target buffer.
    private void releaseWorld() { scanner.clear(); set.release(); }

    @Override public void onEnable() { tickCounter = 0; releaseWorld(); }
    @Override public void onDisable() { releaseWorld(); }

    @Override public void onTick() {
        if (mc.level == null || mc.player == null) { set.clear(); return; }
        if (tickCounter++ % 10 != 0) return;
        int radius = (int) Math.ceil(range.dbl() / 16.0) + 1;
        List<Target> found = scanner.collect(mc.level, mc.player.blockPosition().getX() >> 4, mc.player.blockPosition().getZ() >> 4, radius);
        TargetSet next = set; // only touched on the render thread between ticks; rebuilt in place
        next.clear();
        for (Target t : found) next.add(t.box, t.type.ordinal(), t.shulkerRgb);
        if (ghosts.on()) PaletteGhosts.forEach(mc.level, mc.player.blockPosition().getX() >> 4, mc.player.blockPosition().getZ() >> 4, radius, (chunk, section) -> {
            for (Block block : section.blocks()) {
                Type t = typeOf(block);
                if (t != null) next.add(section.box(), t.ordinal(), block instanceof ShulkerBoxBlock sb ? dyeRgb(sb.getColor()) : 0);
            }
        });
    }

    /** Scans one chunk for every storage type; per-type toggles and range are applied at render time. */
    private List<Target> scanChunk(LevelChunk wc) {
        ClientLevel world = mc.level;
        List<Target> out = new ArrayList<>();
        for (BlockEntity be : wc.getBlockEntities().values()) {
            Type t = typeOf(be);
            if (t == null) continue;
            BlockPos pos = be.getBlockPos();
            BlockState st = be.getBlockState();
            AABB box = boundsOf(world, pos, st);
            if (be instanceof ChestBlockEntity && st.getBlock() instanceof ChestBlock && st.hasProperty(ChestBlock.TYPE)) {
                ChestType ct = st.getValue(ChestBlock.TYPE);
                if (ct == ChestType.RIGHT) continue; // drawn together with its LEFT half
                if (ct == ChestType.LEFT) {
                    Direction d = ChestBlock.getConnectedDirection(st);
                    BlockPos other = pos.relative(d);
                    box = box.minmax(boundsOf(world, other, world.getBlockState(other)));
                }
            }
            int dye = 0;
            if (be instanceof ShulkerBoxBlockEntity sb) {
                dye = dyeRgb(sb.getColor());
            }
            out.add(new Target(box, t, dye, (box.minX + box.maxX) * 0.5, (box.minY + box.maxY) * 0.5, (box.minZ + box.maxZ) * 0.5));
        }
        return out;
    }

    private static AABB boundsOf(ClientLevel world, BlockPos pos, BlockState st) {
        VoxelShape s = st.getShape(world, pos);
        return s.isEmpty() ? new AABB(pos) : s.bounds().move(pos);
    }

    private static int dyeRgb(DyeColor dye) { return dye == null ? 0xA070B0 : dye.getTextureDiffuseColor() & 0xFFFFFF; }

    private static Type typeOf(Block block) {
        if (block instanceof TrappedChestBlock) return Type.TRAPPED;
        if (block instanceof ChestBlock) return Type.CHEST;
        if (block instanceof EnderChestBlock) return Type.ENDER;
        if (block instanceof BarrelBlock) return Type.BARREL;
        if (block instanceof HopperBlock) return Type.HOPPER;
        if (block instanceof ShulkerBoxBlock) return Type.SHULKER;
        if (block instanceof AbstractFurnaceBlock || block instanceof DispenserBlock || block instanceof CrafterBlock
            || block instanceof BrewingStandBlock) return Type.MACHINE;
        return null;
    }

    private Type typeOf(BlockEntity be) {
        if (be instanceof TrappedChestBlockEntity) return Type.TRAPPED;
        if (be instanceof ChestBlockEntity) return Type.CHEST;
        if (be instanceof EnderChestBlockEntity) return Type.ENDER;
        if (be instanceof BarrelBlockEntity) return Type.BARREL;
        if (be instanceof HopperBlockEntity) return Type.HOPPER;
        if (be instanceof ShulkerBoxBlockEntity) return Type.SHULKER;
        if (be instanceof AbstractFurnaceBlockEntity || be instanceof DispenserBlockEntity || be instanceof CrafterBlockEntity
            || be instanceof BrewingStandBlockEntity) return Type.MACHINE;
        return null;
    }

    private boolean enabledType(Type t) {
        return switch (t) {
            case CHEST -> chests.on(); case TRAPPED -> trapped.on(); case ENDER -> ender.on();
            case BARREL -> barrels.on(); case HOPPER -> hoppers.on(); case SHULKER -> shulkers.on();
            case MACHINE -> machines.on();
        };
    }

    private ColorSetting colorOf(Type t) {
        return switch (t) {
            case CHEST -> cChest; case TRAPPED -> cTrapped; case ENDER -> cEnder;
            case BARREL -> cBarrel; case HOPPER -> cHopper; case SHULKER -> cShulker;
            case MACHINE -> cMachine;
        };
    }

    @Override public void onRender3d(LevelRenderContext ctx) {
        if (set.size() == 0 || mc.player == null) return;
        boolean outlineOnly = style.is("Outline");
        for (Type t : Type.values()) {
            ColorSetting cs = colorOf(t);
            int outline = cs.argb();
            int fill = Colors.mulAlpha(sameFill.on() ? outline : fillColor.argb(), fillAlpha.flt());
            int flags = enabledType(t) ? TargetRenderer.ENABLED : 0;
            if (t == Type.SHULKER && dyeColors.on()) {
                flags |= TargetRenderer.DYE_OUTLINE;
                if (sameFill.on()) flags |= TargetRenderer.DYE_FILL;
                if (tracerTypeColor.on()) flags |= TargetRenderer.DYE_TRACER;
            }
            int i = t.ordinal() * 4;
            palette[i] = outline;
            palette[i + 1] = fill;
            palette[i + 2] = tracerTypeColor.on() ? outline : tracerColor.argb();
            palette[i + 3] = flags;
        }
        rs.outline = !style.is("Fill");
        rs.fill = !outlineOnly;
        rs.tracer = tracers.on();
        rs.beam = false;
        rs.fade = fade.on();
        rs.walls = walls.on();
        rs.lineWidth = lineWidth.flt();
        rs.range = range.dbl();
        TargetRenderer.draw(ctx, set, palette, rs);
    }
}
