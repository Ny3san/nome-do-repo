package dev.pitufos.client.modules.DrDonut;

import dev.pitufos.client.PitufosClient;
import dev.pitufos.client.memory.Layers;
import dev.pitufos.client.module.Category;
import dev.pitufos.client.module.Module;
import dev.pitufos.client.modules.DrDonut.BaseClues.Kind;
import dev.pitufos.client.modules.DrDonut.BaseClues.Marker;
import dev.pitufos.client.render.ChunkScan;
import dev.pitufos.client.render.Colors;
import dev.pitufos.client.render.TargetRenderer;
import dev.pitufos.client.render.TargetSet;
import dev.pitufos.client.setting.*;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;

public final class BaseFinder extends Module {
    private final ModeSetting method = add(new ModeSetting("Method", "Classic", "Classic", "Objects", "Activity clues", "Lights")
        .desc("Classic combines all clues. Other methods score only the selected type."));
    private final NumberSetting radius = add(new NumberSetting("Simulation distance", 5, 2, 16, 1).suffix(" chunks")
        .desc("Search radius in loaded chunks. Does not change server settings."));
    private final NumberSetting sensitivity = add(new NumberSetting("Sensitivity", 6, 1, 20, 1)
        .desc("Minimum clue points per chunk. Lower values show more results."));
    private final NumberSetting range = add(new NumberSetting("Object / inspect range", 128, 16, 256, 8).suffix("m"));
    private final BoolSetting inspect = add(new BoolSetting("Look-to-inspect panel", true));
    private final BoolSetting discovery = add(new BoolSetting("Discovery panel", true).desc("Show the nearest result when not aiming at a marker."));
    private final BoolSetting walls = add(new BoolSetting("Through Walls", true));
    private final BoolSetting tracers = add(new BoolSetting("Tracers", false));

    private final ChunkScan<List<Marker>> scanner = new ChunkScan<>(BaseClues::scan, 6);
    private final TargetSet targets = new TargetSet();
    private final TargetRenderer.Style style = new TargetRenderer.Style();
    private final int[] palette = new int[BaseClues.KINDS.length * 4];
    private final List<Marker> visible = new ArrayList<>();
    private Marker nearest;
    private int ticks;

    public BaseFinder() {
        super("Base Finder", "Finds possible bases from objects, growth and lights.", Category.DRDONUT, "Exploration");
        for (Kind kind : BaseClues.KINDS) {
            int i = kind.ordinal() * 4;
            palette[i] = palette[i + 2] = kind.color;
            palette[i + 1] = Colors.mulAlpha(kind.color, 0.22f);
            palette[i + 3] = TargetRenderer.ENABLED;
        }
        style.outline = style.fill = true;
        style.lineWidth = 2;
        Layers.onRelease(Layers.Layer.WORLD, this::release);
        HudElementRegistry.attachElementAfter(VanillaHudElements.CROSSHAIR,
            Identifier.fromNamespaceAndPath(PitufosClient.MOD_ID, "base_finder"), (gui, delta) -> drawPanel(gui));
    }

    @Override public void onDisable() { release(); }

    private void release() {
        scanner.clear();
        visible.clear();
        targets.release();
        nearest = null;
        ticks = 0;
    }

    private boolean accepts(Kind kind) {
        return switch (method.get()) {
            case "Objects" -> kind == Kind.STORAGE || kind == Kind.EQUIPMENT || kind == Kind.MACHINE;
            case "Activity clues" -> kind == Kind.GROWTH || kind == Kind.CRYSTAL;
            case "Lights" -> kind == Kind.LIGHT;
            default -> true;
        };
    }

    @Override public void onTick() {
        if (mc.player == null || mc.level == null || (ticks++ & 1) != 0) return;
        var pos = mc.player.blockPosition();
        var chunks = scanner.collect(mc.level, pos.getX() >> 4, pos.getZ() >> 4, radius.intValue());
        Vec3 eye = mc.player.getEyePosition();
        double limit = range.dbl() * range.dbl();
        double best = Double.POSITIVE_INFINITY;
        nearest = null;
        visible.clear();
        targets.clear();
        for (var markers : chunks) {
            int score = 0;
            for (var marker : markers) {
                if (accepts(marker.kind()) && marker.pos().distToCenterSqr(eye) <= limit) score += marker.points();
            }
            if (score < sensitivity.intValue()) continue;
            for (var marker : markers) {
                double distance = marker.pos().distToCenterSqr(eye);
                if (!accepts(marker.kind()) || distance > limit) continue;
                visible.add(marker);
                targets.add(marker.box(), marker.kind().ordinal(), 0);
                if (distance < best) {
                    best = distance;
                    nearest = marker;
                }
            }
        }
    }

    @Override public void onRender3d(LevelRenderContext ctx) {
        if (targets.size() == 0 || mc.player == null) return;
        style.walls = walls.on();
        style.tracer = tracers.on();
        style.range = range.dbl();
        TargetRenderer.draw(ctx, targets, palette, style);
    }

    private Marker aimedAt() {
        var camera = mc.gameRenderer.mainCamera();
        var origin = camera.position();
        var forward = camera.forwardVector();
        Marker result = null;
        double best = Double.POSITIVE_INFINITY;
        for (int i = 0; i < visible.size(); i++) {
            var marker = visible.get(i);
            var p = marker.pos();
            double x = p.getX() + 0.5 - origin.x, y = p.getY() + 0.5 - origin.y, z = p.getZ() + 0.5 - origin.z;
            double depth = x * forward.x() + y * forward.y() + z * forward.z();
            if (depth <= 0 || depth > range.dbl()) continue;
            double offsetSq = x * x + y * y + z * z - depth * depth;
            double tolerance = 0.75 + depth * 0.015;
            double error = offsetSq / (tolerance * tolerance);
            if (error <= 1 && error < best) {
                best = error;
                result = marker;
            }
        }
        return result;
    }

    private void drawPanel(GuiGraphicsExtractor gui) {
        if (!isEnabled() || nearest == null || mc.player == null || mc.gui.screen() != null) return;
        Marker marker = inspect.on() ? aimedAt() : null;
        boolean aimed = marker != null;
        if (!aimed) {
            if (!discovery.on()) return;
            marker = nearest;
        }
        var p = marker.pos();
        int distance = (int) Math.round(Math.sqrt(p.distToCenterSqr(mc.player.getEyePosition())));
        String title = (aimed ? "Inspect" : "Base Finder") + "  ·  " + distance + "m";
        String detail = marker.kind().label + " x" + marker.count() + "  ·  " + marker.points() + " pts";
        String coords = p.getX() + "  " + p.getY() + "  " + p.getZ();
        int width = Math.max(mc.font.width(title), Math.max(mc.font.width(detail), mc.font.width(coords))) + 14;
        int x = aimed ? (gui.guiWidth() - width) / 2 : 8;
        int y = aimed ? gui.guiHeight() / 2 - 55 : 8;
        gui.fill(x, y, x + width, y + 40, 0xDE171A21);
        gui.fill(x, y, x + 2, y + 40, marker.kind().color);
        gui.text(mc.font, title, x + 7, y + 5, marker.kind().color);
        gui.text(mc.font, detail, x + 7, y + 16, 0xFFFFFFFF);
        gui.text(mc.font, coords, x + 7, y + 27, 0xFFBFC6D4);
    }
}
