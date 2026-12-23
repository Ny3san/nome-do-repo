package dev.pitufos.client.modules.DrDonut;

import dev.pitufos.client.PitufosClient;
import dev.pitufos.client.config.Friends;
import dev.pitufos.client.modules.misc.AntiBot;
import dev.pitufos.client.memory.Layers;
import dev.pitufos.client.module.Category;
import dev.pitufos.client.module.Module;
import dev.pitufos.client.render.ChunkScan;
import dev.pitufos.client.render.Colors;
import dev.pitufos.client.render.FinderPanel;
import dev.pitufos.client.render.TargetRenderer;
import dev.pitufos.client.render.TargetSet;
import dev.pitufos.client.setting.*;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import dev.pitufos.client.gui.ClickGuiScreen;
import dev.pitufos.client.gui.UiAtlas;
import dev.pitufos.client.modules.DrDonut.BaseClues.Kind;
import dev.pitufos.client.modules.DrDonut.BaseClues.Marker;
import org.joml.Intersectiond;
import org.joml.Vector2d;

public final class BaseFinder extends Module {
    private final NumberSetting simDistance = add(new NumberSetting("Simulation Distance", 5, 2, 16, 1).suffix(" chunks")
            .desc("Search radius in loaded chunks."));
    private final NumberSetting range = add(new NumberSetting("Range", 128, 16, 256, 8).suffix("m"));
    private final NumberSetting minScore = add(new NumberSetting("Min Score", 6, 0, 50, 1)
            .desc("Minimum total points. Live players always appear."));
    private final ModeSetting sensitivity = add(new ModeSetting("Sensitivity", "All", "All", "Low", "Medium", "High")
            .desc("Show one confidence band. Low is under 15, medium 15–29, high 30+."));
    private final HeaderSetting hud = add(new HeaderSetting("Inspection"));
    private final BoolSetting inspect = add(new BoolSetting("Look-to-inspect", true));
    private final BoolSetting discovery = add(new BoolSetting("Discovery panel", true).desc("Show the nearest find when not aiming."));
    private final ModeSetting alerts = add(new ModeSetting("Alerts", "Off", "Off", "Sound", "Chat"));
    private final NumberSetting alertCooldown = add(new NumberSetting("Alert Cooldown", 5, 1, 60, 1).suffix("s"));
    private final HeaderSetting display = add(new HeaderSetting("World"));
    private final BoolSetting render = add(new BoolSetting("Render", true));
    private final BoolSetting chunks = add(new BoolSetting("Chunk Boxes", true));
    private final BoolSetting blockMarkers = add(new BoolSetting("Block Markers", true));
    private final BoolSetting walls = add(new BoolSetting("Through Walls", true));
    private final BoolSetting tracers = add(new BoolSetting("Tracers", false));
    private final NumberSetting fillOpacity = add(new NumberSetting("Fill Opacity", 0.12, 0, 1, 0.01));
    private final ColorSetting highlightColor = add(new ColorSetting("Highlight Color", "#A692FF"));
    private final BoolSetting customize = add(new BoolSetting("Edit Signal Colors", false));
    private final BoolSetting[] signals = new BoolSetting[BaseClues.KINDS.length];
    private final ColorSetting[] colors = new ColorSetting[BaseClues.KINDS.length];

    private record Flag(int total, int level, AABB box, List<Marker> clues) {}
    private static final String[] CONFIDENCE = {"LOW", "MEDIUM", "HIGH", "LIVE"};
    private boolean scanShafts, scanLights;
    private final ChunkScan<List<Marker>> scanner = new ChunkScan<>(chunk -> BaseClues.scan(chunk, scanShafts, scanLights), 6);
    private final TargetSet targets = new TargetSet();
    private final TargetRenderer.Style style = new TargetRenderer.Style();
    // Two chunk colors followed by the individual clue colors.
    private final int[] palette = new int[(2 + BaseClues.KINDS.length) * 4];
    private final List<Flag> flags = new ArrayList<>();
    private final Map<Long, Long> alertedChunks = new HashMap<>();
    private static final long ALERT_GAP_MS = 4000;
    private long alertAt;
    private int ticks;
    private Flag nearest;
    private final Vector2d hit = new Vector2d();

    public BaseFinder() {
        super("Base Finder", "Chunk Finder for storage, farms, tunnels and underground players.", Category.DRDONUT, "Exploration");
        alertCooldown.visibleWhen(() -> !alerts.is("Off"));
        chunks.visibleWhen(render::on);
        blockMarkers.visibleWhen(render::on);
        walls.visibleWhen(render::on);
        tracers.visibleWhen(render::on);
        fillOpacity.visibleWhen(render::on);
        highlightColor.visibleWhen(() -> render.on() && chunks.on());
        for (Kind kind : BaseClues.KINDS) {
            int i = kind.ordinal();
            signals[i] = add(new BoolSetting(kind == Kind.LIVE ? "Live Players" : "Signal " + kind.label, true));
            signals[i].visibleWhen(() -> false);
            colors[i] = add(new ColorSetting(kind == Kind.LIVE ? "Live Player Color" : kind.label + " Color", kind.color));
            colors[i].visibleWhen(() -> customize.on() && signals[i].on());
        }
        style.outline = true;
        style.lineWidth = 2;
        Layers.onRelease(Layers.Layer.WORLD, this::release);
        HudElementRegistry.attachElementAfter(VanillaHudElements.CROSSHAIR,
            Identifier.fromNamespaceAndPath(PitufosClient.MOD_ID, "base_finder"), (gui, delta) -> drawPanel(gui));
    }

    @Override public void onDisable() { release(); UiAtlas.releaseWorld(this); }

    private void release() {
        scanner.clear();
        flags.clear();
        targets.release();
        alertedChunks.clear();
        nearest = null;
        ticks = 0;
        alertAt = 0;
    }

    private static long key(BlockPos pos) { return ((long) (pos.getX() >> 4) << 32) | (pos.getZ() >> 4 & 0xFFFFFFFFL); }

    @Override public void onTick() {
        if (mc.player == null || mc.level == null || (ticks++ & 3) != 0) return;
        if (!inspect.on() && !discovery.on()) UiAtlas.releaseWorld(this);
        boolean shafts = signals[Kind.SHAFT.ordinal()].on(), lights = signals[Kind.HIDDEN.ordinal()].on();
        if ((shafts && !scanShafts) || (lights && !scanLights)) scanner.clear();
        scanShafts = shafts;
        scanLights = lights;
        var pos = mc.player.blockPosition();
        Map<Long, List<Marker>> byChunk = new HashMap<>();
        for (var clues : scanner.collect(mc.level, pos.getX() >> 4, pos.getZ() >> 4, simDistance.intValue())) {
            byChunk.put(key(clues.getFirst().pos()), new ArrayList<>(clues));
        }
        if (signals[Kind.LIVE.ordinal()].on()) {
            for (var other : mc.level.players()) {
                if (other == mc.player || other.isSpectator() || AntiBot.isBot(other)) continue;
                String name = other.getGameProfile().name();
                if (Friends.has(name)) continue;
                BlockPos at = other.blockPosition();
                if (Math.abs((at.getX() >> 4) - (pos.getX() >> 4)) > simDistance.intValue()
                        || Math.abs((at.getZ() >> 4) - (pos.getZ() >> 4)) > simDistance.intValue()) continue;
                if (at.getY() >= mc.level.getHeight(Heightmap.Types.MOTION_BLOCKING, at.getX(), at.getZ()) - 5) continue;
                byChunk.computeIfAbsent(key(at), k -> new ArrayList<>())
                    .add(new Marker(Kind.LIVE, 1, at, other.getBoundingBox(), name));
            }
        }

        Vec3 eye = mc.player.getEyePosition();
        double limit = range.dbl() * range.dbl();
        int threshold = minScore.intValue();
        long now = System.currentTimeMillis();
        Flag alert = null;
        List<Long> fresh = new ArrayList<>();
        nearest = null;
        double best = Double.POSITIVE_INFINITY;
        flags.clear();
        targets.clear();

        for (var entry : byChunk.entrySet()) {
            List<Marker> clues = entry.getValue();
            clues.removeIf(c -> c.pos().distToCenterSqr(eye) > limit || !signals[c.kind().ordinal()].on());
            int total = 0, minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
            boolean live = false;
            for (var c : clues) {
                total += c.points();
                live |= c.live();
                minY = Math.min(minY, c.pos().getY());
                maxY = Math.max(maxY, c.pos().getY());
            }
            if (clues.isEmpty() || (!live && total < threshold)) continue;
            clues.sort((a, b) -> Integer.compare(b.points(), a.points()));

            BlockPos first = clues.getFirst().pos();
            int cx = first.getX() >> 4, cz = first.getZ() >> 4;
            AABB box = BaseClues.chunkBox(cx, cz, minY, maxY);
            int level = live ? 3 : total >= 30 ? 2 : total >= 15 ? 1 : 0;
            // live players always show
            if (!live && !sensitivity.is("All") && !sensitivity.get().equalsIgnoreCase(CONFIDENCE[level])) continue;
            Flag flag = new Flag(total, level, box, clues);
            flags.add(flag);
            if (chunks.on()) targets.add(box, live ? 1 : 0, 0);
            for (var clue : clues) {
                double distance = clue.pos().distToCenterSqr(eye);
                if (distance < best) {
                    best = distance;
                    nearest = flag;
                }
                if (blockMarkers.on()) targets.add(clue.box(), 2 + clue.kind().ordinal(), 0);
            }
            if (alerts.is("Off")) continue;

            // a chunk already announced stays quiet for as long as it keeps being flagged
            Long last = alertedChunks.get(entry.getKey());
            if (last != null && now - last < alertCooldown.intValue() * 1000L) {
                alertedChunks.put(entry.getKey(), now);
            } else {
                fresh.add(entry.getKey());
                if (alert == null || total > alert.total()) alert = flag;
            }
        }
        alertedChunks.values().removeIf(last -> now - last >= alertCooldown.intValue() * 1000L);
        // one notice for everything new, and none while the previous one is still up
        if (alert != null && !alerts.is("Off") && now - alertAt >= ALERT_GAP_MS) {
            for (Long chunk : fresh) alertedChunks.put(chunk, now);
            alertAt = now;
            fireAlert(alert, fresh.size() - 1);
        }
    }

    private void fireAlert(Flag flag, int others) {
        BlockPos pos = flag.clues().getFirst().pos();
        String msg = flag.clues().getFirst().label() + " at " + pos.getX() + " " + pos.getY() + " " + pos.getZ()
            + " (" + flag.total() + " pts, " + CONFIDENCE[flag.level()] + ")" + (others > 0 ? "  +" + others : "");
        if (alerts.is("Chat")) {
            mc.player.sendSystemMessage(Component.literal("§d[Base Finder] §f" + msg));
            return;
        }
        mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.EXPERIENCE_ORB_PICKUP, 1f));
    }

    @Override public void onRender3d(LevelRenderContext ctx) {
        if (!render.on() || targets.size() == 0 || mc.player == null) return;
        for (int index = 0; index < palette.length / 4; index++) {
            int color = index == 0 ? highlightColor.argb()
                    : colors[index == 1 ? Kind.LIVE.ordinal() : index - 2].argb();
            int i = index * 4;
            palette[i] = color;
            palette[i + 1] = Colors.mulAlpha(color, fillOpacity.flt() * (index < 2 ? 0.35f : 1));
            palette[i + 2] = index < 2 || !chunks.on() ? color : 0;
            palette[i + 3] = TargetRenderer.ENABLED;
        }
        style.fill = fillOpacity.dbl() > 0;
        style.walls = walls.on();
        style.tracer = tracers.on();
        style.range = range.dbl() + 12;
        TargetRenderer.draw(ctx, targets, palette, style);
    }

    private double distance(AABB box) {
        var cam = mc.gameRenderer.mainCamera();
        var p = cam.position();
        var d = cam.forwardVector();
        return Intersectiond.intersectRayAab(p.x, p.y, p.z, d.x(), d.y(), d.z(),
                box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ, hit)
                ? Math.max(0, hit.x) : Double.POSITIVE_INFINITY;
    }

    private void drawPanel(GuiGraphicsExtractor gui) {
        if (!isEnabled() || nearest == null || mc.player == null || mc.gui.screen() != null) return;
        Flag selected = null;
        Marker focus = null;
        if (inspect.on()) {
            double best = Double.POSITIVE_INFINITY, bestChunk = Double.POSITIVE_INFINITY;
            for (var flag : flags) {
                if (chunks.on() && focus == null) {
                    double d = distance(flag.box());
                    if (d > 0 && d < bestChunk) {
                        bestChunk = d;
                        selected = flag;
                    }
                }
                for (var marker : flag.clues()) {
                    double d = distance(marker.box());
                    if (d < best) {
                        best = d;
                        selected = flag;
                        focus = marker;
                    }
                }
            }
        }
        boolean aimed = selected != null;
        if (!aimed && !discovery.on()) return;
        if (!aimed) selected = nearest;
        var camera = mc.gameRenderer.mainCamera().position();
        if (focus == null) {
            focus = selected.clues().getFirst();
            for (var clue : selected.clues()) {
                if (clue.pos().distToCenterSqr(camera) < focus.pos().distToCenterSqr(camera)) focus = clue;
            }
        }
        var pos = focus.pos();
        int meters = (int) Math.round(Math.sqrt(pos.distToCenterSqr(camera)));
        int accent = colors[focus.kind().ordinal()].argb() | 0xFF000000;
        int light = Colors.lerp(accent, 0xFFFFFFFF, 0.45f);
        UiAtlas.prepareWorld(this);
        String title = focus.label() + (focus.live() ? "" : "  ×" + focus.count());
        String badge = CONFIDENCE[selected.level()];
        String coords = meters + " m   ·   X " + pos.getX() + "   Y " + pos.getY() + "   Z " + pos.getZ();
        int w = FinderPanel.width(gui, title, coords, badge, 188);
        int signals = selected.clues().size();
        int rows = aimed ? Math.min(4, signals - 1) : 0;
        int h = FinderPanel.HEADER + 22 + rows * 21;
        boolean beside = aimed && gui.guiWidth() / 2 >= w + 22;
        int x = beside ? gui.guiWidth() / 2 + 15 : 8;
        int y = beside ? Math.max(6, (gui.guiHeight() - h) / 2) : 8;
        FinderPanel.header(gui, x, y, w, h, FinderPanel.icon(focus.kind().icon), title, coords, badge, accent);
        int summary = y + FinderPanel.HEADER;
        gui.fill(x + 10, summary, x + w - 10, summary + 1, 0x25FFFFFF);
        String score = selected.total() + " pts   ·   " + signals + (signals == 1 ? " signal" : " signals");
        String count = flags.size() + (flags.size() == 1 ? " chunk" : " chunks");
        int right = x + w - 10 - UiAtlas.width(count, 1);
        UiAtlas.text(gui, UiAtlas.fit(score, right - x - 16, 1.05f), x + 10, summary + 6, light, 1.05f);
        UiAtlas.text(gui, count, right, summary + 6, 0xFFBBC4DA, 1);
        int row = 0;
        for (var clue : selected.clues()) {
            if (row == rows) break;
            if (clue == focus) continue;
            int ty = summary + 20 + row++ * 21;
            int rgb = colors[clue.kind().ordinal()].argb() | 0xFF000000;
            ClickGuiScreen.roundedSurface(gui, x + 7, ty, w - 14, 19, 5, 0x10FFFFFF, 0x07FFFFFF, 0);
            gui.fakeItem(FinderPanel.icon(clue.kind().icon), x + 10, ty + 1);
            String qty = clue.live() ? "LIVE" : "×" + clue.count();
            int qx = x + w - 14 - UiAtlas.width(qty, 1.1f);
            UiAtlas.text(gui, UiAtlas.fit(clue.label(), qx - x - 36, 1.1f), x + 31, ty + 5, 0xFFE4E8F2, 1.1f);
            UiAtlas.text(gui, qty, qx, ty + 5, Colors.lerp(rgb, 0xFFFFFFFF, 0.45f), 1.1f);
        }
    }

    private static final int ROW = 26, TOP = 28;
    @Override public int previewHeight() { return TOP + ROW * ((signals.length + 1) / 2) + 5; }

    @Override public void previewClick(int x, int y, int width) {
        if (y < TOP) {
            if (x >= width - 46 && y >= 2 && y < 22) {
                boolean all = true;
                for (var s : signals) all &= s.on();
                for (var s : signals) s.set(!all);
            }
            return;
        }
        int i = (y - TOP) / ROW * 2 + (x >= width / 2 ? 1 : 0);
        if (i < signals.length && (y - TOP) % ROW < ROW - 3) signals[i].toggle();
    }

    @Override public void drawPreview(GuiGraphicsExtractor g, int x, int y, int w) {
        int enabled = 0;
        for (var s : signals) if (s.on()) enabled++;
        UiAtlas.text(g, "Signals", x + 3, y + 7, 0xFFF2F5FF, 1.22f);
        UiAtlas.text(g, enabled + " / " + signals.length, x + 49, y + 8, 0xFFB4BED6, 1.02f);
        String action = enabled == signals.length ? "Clear" : "All";
        ClickGuiScreen.roundedSurface(g, x + w - 46, y + 2, 44, 20, 7, 0x24B9DAFF, 0x14B9DAFF, 0);
        UiAtlas.text(g, action, x + w - 24 - UiAtlas.width(action, 1.06f) / 2, y + 8, 0xFFD6E9FF, 1.06f);
        int width = w / 2 - 3;
        for (Kind kind : BaseClues.KINDS) {
            int i = kind.ordinal(), tx = x + i % 2 * (w / 2), ty = y + TOP + i / 2 * ROW;
            boolean on = signals[i].on();
            int rgb = colors[i].argb();
            ClickGuiScreen.roundedSurface(g, tx, ty, width, ROW - 3, 6,
                    on ? Colors.alpha(rgb, 0x40) : 0x50090C16, on ? Colors.alpha(rgb, 0x20) : 0x50090C16, 0);
            g.fakeItem(FinderPanel.icon(kind.icon), tx + 5, ty + 3);
            if (!on) g.fill(tx + 5, ty + 3, tx + 21, ty + 19, 0x990D101B);
            UiAtlas.text(g, UiAtlas.fit(kind.caption, width - 39, 1.06f), tx + 25, ty + 7,
                    on ? 0xFFF2F5FF : 0xFF9EA8BF, 1.06f);
            int dot = on ? rgb | 0xFF000000 : 0xFF50586C;
            ClickGuiScreen.roundedSurface(g, tx + width - 11, ty + 9, 6, 6, 3, dot, dot, 0);
        }
    }
}
