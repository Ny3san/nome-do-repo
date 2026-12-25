package dev.pitufos.client.modules.visual;

import dev.pitufos.client.PitufosClient;
import dev.pitufos.client.memory.Layers;
import dev.pitufos.client.gui.UiAtlas;
import dev.pitufos.client.module.Category;
import dev.pitufos.client.module.Module;
import dev.pitufos.client.render.*;
import dev.pitufos.client.setting.*;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import org.joml.Intersectiond;
import org.joml.Vector2d;

public final class ItemESP extends Module {
    private static final int PER_CHUNK = 512, MAX_BLOCKS = 4096;
    private final HeaderSetting hTargets = add(new HeaderSetting("Targets"));
    private final ItemListSetting items = add(new ItemListSetting("Items").desc("Left-click to select, right-click to change color."));
    private final BoolSetting drops = add(new BoolSetting("Dropped Items", true));
    private final BoolSetting placed = add(new BoolSetting("Placed Blocks", true));
    private final BoolSetting ghosts = add(new BoolSetting("Removed / Hidden", true).desc("Also mark the 16x16x16 area whose block palette still lists a selected block that is not visible there: removed, or hidden by the server."));
    private final HeaderSetting hInspection = add(new HeaderSetting("Inspection"));
    private final BoolSetting inspect = add(new BoolSetting("Look-to-inspect", true));
    private final HeaderSetting hDisplay = add(new HeaderSetting("Display"));
    private final ModeSetting style = add(new ModeSetting("Style", "Outline", EspDraw.STYLES));
    private final NumberSetting width = add(new NumberSetting("Line Width", 2, 0.5, 8, 0.5));
    private final NumberSetting opacity = add(new NumberSetting("Fill Opacity", 0.12, 0.01, 1, 0.01));
    private final NumberSetting range = add(new NumberSetting("Range", 64, 8, 256, 4).suffix("m"));
    private final BoolSetting walls = add(new BoolSetting("Through Walls", true));
    private final HeaderSetting hLines = add(new HeaderSetting("Lines"));
    private final BoolSetting tracers = add(new BoolSetting("Tracers", false));
    private final HeaderSetting hColors = add(new HeaderSetting("Colors"));
    private final BoolSetting perItem = add(new BoolSetting("Per-item Colors", true));
    private final ColorSetting color = add(new ColorSetting("Color", "#FFD93D"));

    private record Selection(ItemStack icon, int color) {}
    private final Map<Item, Selection> wantedItems = new IdentityHashMap<>();
    private final Map<Block, Selection> wantedBlocks = new IdentityHashMap<>();
    private final TargetSet targets = new TargetSet();
    private final TargetRenderer.Style draw = new TargetRenderer.Style();
    private final int[] palette = new int[4];
    private record Marker(BlockPos pos, Selection selection) {}
    private final ChunkScan<Marker> scanner = new ChunkScan<>(this::scanChunk, 8);
    private final List<Marker> blocks = new ArrayList<>();
    private record Ghost(AABB box, Selection selection) {}
    private final List<Ghost> ghostAreas = new ArrayList<>();
    private final List<ItemEntity> dropped = new ArrayList<>();
    private int version = -1, ticks, scanY;
    private final Vector2d hit = new Vector2d();
    private ItemStack hovered;
    private double nearest;
    private int accent;
    private boolean groundItem;

    public ItemESP() {
        super("ItemESP", "Block ESP too: highlights the blocks and drops you pick. Aim at a box to inspect it.", Category.VISUAL, "ESP");
        color.visibleWhen(() -> !perItem.on());
        ghosts.visibleWhen(placed::on);
        opacity.visibleWhen(() -> !style.is("Outline"));
        width.visibleWhen(() -> !style.is("Fill") || tracers.on());
        Layers.onRelease(Layers.Layer.WORLD, this::releaseWorld);
        HudElementRegistry.attachElementAfter(VanillaHudElements.CROSSHAIR,
                Identifier.fromNamespaceAndPath(PitufosClient.MOD_ID, "item_esp"), (gui, delta) -> drawPanel(gui));
    }

    private void releaseWorld() {
        scanner.clear();
        targets.release();
        blocks.clear();
        ghostAreas.clear();
        dropped.clear();
        wantedItems.clear();
        wantedBlocks.clear();
        hovered = null;
        version = -1;
    }

    @Override public void onDisable() { releaseWorld(); UiAtlas.releaseWorld(this); }

    private void resolve() {
        releaseWorld();
        version = items.version();
        for (String id : items.get().keySet()) {
            Identifier key = Identifier.tryParse(id);
            if (key == null || !BuiltInRegistries.ITEM.containsKey(key)) continue;
            Item item = BuiltInRegistries.ITEM.getValue(key);
            Selection selection = new Selection(new ItemStack(item), items.color(id));
            wantedItems.put(item, selection);
        }
        // Several blocks can share one item, as torches on a wall and on the ground do.
        for (Block block : BuiltInRegistries.BLOCK) {
            Selection selection = wantedItems.get(block.asItem());
            if (selection != null) wantedBlocks.put(block, selection);
        }
        ticks = 0;
    }

    @Override public void onTick() {
        if (mc.level == null || mc.player == null) return;
        if (version != items.version()) resolve();
        if (!inspect.on() || wantedItems.isEmpty()) UiAtlas.releaseWorld(this);
        dropped.clear();
        if (drops.on() && !wantedItems.isEmpty()) {
            for (var e : mc.level.entitiesForRendering())
                if (e instanceof ItemEntity drop && wantedItems.containsKey(drop.getItem().getItem())) dropped.add(drop);
        }
        if (!placed.on() || wantedBlocks.isEmpty() || ticks++ % 2 != 0) return;
        var camera = EspDraw.cameraPos();
        int y = (int) Math.floor(camera.y);
        if (Math.abs(scanY - y) > 8 || ticks == 1) {
            scanY = y;
            // only a chunk that hit the cap depends on the camera height
            scanner.refresh(found -> found.size() == PER_CHUNK);
        }
        int radius = (int) Math.ceil(range.dbl() / 16.0);
        blocks.clear();
        double limit = range.dbl() + 4;
        for (var marker : scanner.collect(mc.level, (int) Math.floor(camera.x) >> 4, (int) Math.floor(camera.z) >> 4, radius)) {
            BlockPos p = marker.pos();
            if (p.distToCenterSqr(camera) > limit * limit) continue;
            Selection current = wantedBlocks.get(mc.level.getBlockState(p).getBlock());
            if (current == null) continue;
            blocks.add(current == marker.selection() ? marker : new Marker(p, current));
            if (blocks.size() == 2 * MAX_BLOCKS) break;
        }
        ghostAreas.clear();
        if (ghosts.on()) PaletteGhosts.forEach(mc.level, (int) Math.floor(camera.x) >> 4, (int) Math.floor(camera.z) >> 4, radius, (chunk, section) -> {
            for (Block block : section.blocks()) {
                Selection selection = wantedBlocks.get(block);
                if (selection != null) ghostAreas.add(new Ghost(section.box(), selection));
            }
        });
    }

    private static int offset(int step) {
        return (step & 1) == 0 ? step / 2 : -(step + 1) / 2;
    }

    private List<Marker> scanChunk(LevelChunk chunk) {
        List<Marker> out = new ArrayList<>();
        var sections = chunk.getSections();
        int center = Math.clamp(chunk.getSectionIndex(scanY), 0, sections.length - 1);
        // Start near the camera so common materials don't exhaust the cap at bedrock.
        for (int step = 0; step < sections.length * 2; step++) {
            int i = center + offset(step);
            if (i < 0 || i >= sections.length) continue;
            var s = sections[i];
            if (s.hasOnlyAir() || !s.maybeHas(st -> wantedBlocks.containsKey(st.getBlock()))) continue;
            int baseY = chunk.getSectionYFromSectionIndex(i) << 4;
            int start = Math.clamp(scanY - baseY, 0, 15);
            BlockState unwanted = null;
            for (int j = 0; j < 32; j++) {
                int y = start + offset(j);
                if (y < 0 || y > 15) continue;
                for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                    BlockState state = s.getBlockState(x, y, z);
                    // terrain comes in long runs of one block
                    if (state == unwanted) continue;
                    Selection selection = wantedBlocks.get(state.getBlock());
                    if (selection == null) { unwanted = state; continue; }
                    var pos = new BlockPos(chunk.getPos().getMinBlockX() + x, baseY + y, chunk.getPos().getMinBlockZ() + z);
                    out.add(new Marker(pos, selection));
                    if (out.size() >= PER_CHUNK) return out;
                }
            }
        }
        return out;
    }

    @Override public void onRender3d(LevelRenderContext ctx) {
        hovered = null;
        if (mc.level == null || mc.player == null || wantedItems.isEmpty()) return;
        targets.clear();
        var view = EspDraw.view();
        nearest = inspect.on() && mc.gui.screen() == null ? Double.POSITIVE_INFINITY : 0;
        draw.range = range.dbl();
        if (drops.on()) {
            float partial = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
            for (int i = 0; i < dropped.size(); i++) {
                var drop = dropped.get(i);
                var stack = drop.getItem();
                Selection selection = wantedItems.get(stack.getItem());
                if (drop.isRemoved() || selection == null) continue;
                double x = drop.xOld + (drop.getX() - drop.xOld) * partial;
                double y = drop.yOld + (drop.getY() - drop.yOld) * partial;
                double z = drop.zOld + (drop.getZ() - drop.zOld) * partial;
                // Follow the floating item model, not the small physics box at its feet.
                y += 0.36 + Math.sin((drop.tickCount + partial) / 10.0 + drop.bobOffs) * 0.1;
                if (visible(view, x, y, z)) box(view, x, y, z, 0.28, stack, selection.color(), true);
            }
        }
        if (placed.on()) {
            int limit = targets.size() + MAX_BLOCKS;
            for (int i = 0; i < blocks.size() && targets.size() < limit; i++) {
                Marker marker = blocks.get(i);
                BlockPos p = marker.pos();
                double x = p.getX() + 0.5, y = p.getY() + 0.5, z = p.getZ() + 0.5;
                if (!visible(view, x, y, z)) continue;
                Selection selection = marker.selection();
                box(view, x, y, z, 0.502, selection.icon(), selection.color(), false);
            }
            if (ghosts.on()) for (int i = 0; i < ghostAreas.size(); i++) {
                Ghost ghost = ghostAreas.get(i);
                targets.add(ghost.box(), 0, ghost.selection().color());
            }
        }
        int base = perItem.on() ? 0xFFFFFFFF : color.argb();
        palette[0] = base;
        palette[1] = Colors.mulAlpha(base, opacity.flt());
        palette[2] = base;
        palette[3] = TargetRenderer.ENABLED | (perItem.on()
                ? TargetRenderer.DYE_OUTLINE | TargetRenderer.DYE_FILL | TargetRenderer.DYE_TRACER : 0);
        draw.outline = !style.is("Fill");
        draw.fill = !style.is("Outline");
        draw.lineWidth = width.flt();
        draw.walls = walls.on();
        draw.tracer = tracers.on();
        TargetRenderer.draw(ctx, targets, palette, draw);
    }

    private boolean visible(EspDraw.View view, double x, double y, double z) {
        return view.dist2(x, y, z) <= draw.range * draw.range
                && (tracers.on() || view.onScreen(x, y, z, 0.9));
    }

    private void box(EspDraw.View v, double x, double y, double z, double h, ItemStack stack, int rgb, boolean drop) {
        targets.add(x - h, y - h, z - h, x + h, y + h, z + h, 0, rgb);
        if (nearest == 0 || !Intersectiond.intersectRayAab(v.cam.x, v.cam.y, v.cam.z, v.fx(), v.fy(), v.fz(),
                x - h, y - h, z - h, x + h, y + h, z + h, hit) || hit.x >= nearest) return;
        nearest = Math.max(0, hit.x);
        hovered = stack;
        accent = perItem.on() ? rgb : color.argb();
        groundItem = drop;
    }

    private void drawPanel(GuiGraphicsExtractor gui) {
        if (!isEnabled() || !inspect.on() || hovered == null || hovered.isEmpty()
                || mc.level == null || mc.player == null || mc.gui.screen() != null) return;
        if (!walls.on() && nearest > 0.01) {
            var camera = mc.gameRenderer.mainCamera();
            var from = camera.position();
            var dir = camera.forwardVector();
            double d = nearest - 0.01;
            var to = from.add(dir.x() * d, dir.y() * d, dir.z() * d);
            if (mc.level.clip(new ClipContext(from, to, ClipContext.Block.VISUAL, ClipContext.Fluid.NONE,
                    mc.player)).getType() != HitResult.Type.MISS) return;
        }
        UiAtlas.prepareWorld(this);
        String name = hovered.getHoverName().getString();
        String detail = groundItem ? "Dropped item   ·   ×" + hovered.getCount() : "Placed block";
        String badge = Math.round(nearest) + " m";
        int w = FinderPanel.width(gui, name, detail, badge, 158);
        int x = (gui.guiWidth() - w) / 2;
        int y = Math.max(4, gui.guiHeight() / 2 - FinderPanel.HEADER - 16);
        FinderPanel.header(gui, x, y, w, FinderPanel.HEADER, hovered, name, detail, badge, accent);
    }
}
