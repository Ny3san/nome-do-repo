package dev.pitufos.client.modules.DrDonut;

import dev.pitufos.client.PitufosClient;
import dev.pitufos.client.config.Friends;
import dev.pitufos.client.modules.misc.AntiBot;
import dev.pitufos.client.memory.Layers;
import dev.pitufos.client.module.Category;
import dev.pitufos.client.module.Module;
import dev.pitufos.client.modules.misc.StreamerMode;
import dev.pitufos.client.render.ChunkScan;
import dev.pitufos.client.render.Colors;
import dev.pitufos.client.render.FinderPanel;
import dev.pitufos.client.render.PaletteGhosts;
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
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import dev.pitufos.client.gui.ClickGuiScreen;
import dev.pitufos.client.gui.UiAtlas;
import dev.pitufos.client.modules.DrDonut.BaseClues.Group;
import dev.pitufos.client.modules.DrDonut.BaseClues.Kind;
import dev.pitufos.client.modules.DrDonut.BaseClues.Marker;
import org.joml.Intersectiond;
import org.joml.Vector2d;

public final class BaseFinder extends Module {
    private static final String GEODES = "Geodes", LIGHT = "Cut Light", CLUES = "Clues";
    // a formation counts as grown with this many clusters, making up this share of clusters and buds
    private static final int GEODE_CLUSTERS = 12, GEODE_PERCENT = 75;
    // cut-light cells worth one point
    private static final int LIGHT_CELLS = 12;
    private final HeaderSetting hSignals = add(new HeaderSetting("Signals"));
    private final HeaderSetting hSearch = add(new HeaderSetting("Search"));
    // not named "Method": ConfigManager treats that key as the old Base Finder's and would migrate again
    private final ModeSetting detection = add(new ModeSetting("Detection", GEODES, GEODES, LIGHT, CLUES)
            .desc("Geodes: areas where every geode is fully grown. Cut Light: areas where the server removed light. Clues: points only. Chunks with enough points always show."));
    // a formation counts as grown with this many clusters, making up this share of clusters and buds
    // cut-light cells worth one point
    private final NumberSetting simDistance = add(new NumberSetting("Simulation Distance", 5, 2, 16, 1).suffix(" chunks")
            .desc("The server's simulation distance. Active areas are searched this far around each clue."));
    private final NumberSetting areaScore = add(new NumberSetting("Area Threshold", 6, 1, 20, 1)
            .desc("How much evidence an active area needs."));
    private final NumberSetting minScore = add(new NumberSetting("Min Score", 6, 0, 50, 1)
            .desc("Minimum total points. Live players always appear."));
    private final ModeSetting sensitivity = add(new ModeSetting("Sensitivity", "All", "All", "Low", "Medium", "High")
            .desc("Show one confidence band. Low is under 15, medium 15–29, high 30+."));
    private final HeaderSetting hInspection = add(new HeaderSetting("Inspect"));
    private final BoolSetting inspect = add(new BoolSetting("Look-to-inspect", true));
    private final BoolSetting discovery = add(new BoolSetting("Discovery panel", true).desc("Show the nearest find when not aiming."));
    private final ModeSetting alerts = add(new ModeSetting("Alerts", "Off", "Off", "Sound", "Chat"));
    private final NumberSetting alertCooldown = add(new NumberSetting("Alert Cooldown", 5, 1, 60, 1).suffix("s"));
    private final HeaderSetting hDisplay = add(new HeaderSetting("Display"));
    private final BoolSetting render = add(new BoolSetting("Render", true));
    private final BoolSetting chunks = add(new BoolSetting("Chunk Boxes", true));
    private final BoolSetting blockMarkers = add(new BoolSetting("Block Markers", true));
    private final NumberSetting fillOpacity = add(new NumberSetting("Fill Opacity", 0.12, 0, 1, 0.01));
    private final NumberSetting range = add(new NumberSetting("Range", 128, 16, 256, 8).suffix("m"));
    private final BoolSetting walls = add(new BoolSetting("Through Walls", true));
    private final HeaderSetting hLines = add(new HeaderSetting("Lines"));
    private final BoolSetting tracers = add(new BoolSetting("Tracers", false).desc("Draw a line from your crosshair to each chunk."));
    private final HeaderSetting hColors = add(new HeaderSetting("Colors"));
    private final ColorSetting highlightColor = add(new ColorSetting("Highlight Color", "#A692FF"));
    private final BoolSetting[] signals = new BoolSetting[BaseClues.GROUPS.length];
    private final ColorSetting[] colors = new ColorSetting[BaseClues.GROUPS.length];

    private record Flag(int total, int level, AABB box, List<Marker> clues) {}
    private static final String[] CONFIDENCE = {"LOW", "MEDIUM", "HIGH", "LIVE"};
    private boolean scanShafts, scanLights, scanCuts, paletteOnly;
    private final ChunkScan<BaseClues.Scan> scanner = new ChunkScan<>(
            chunk -> BaseClues.scan(chunk, scanShafts, scanLights, scanCuts, paletteOnly), 64);
    private final TargetSet targets = new TargetSet();
    private final TargetRenderer.Style style = new TargetRenderer.Style();
    // Two chunk colors followed by the individual clue colors.
    private final int[] palette = new int[(2 + BaseClues.GROUPS.length) * 4];
    private final List<Flag> flags = new ArrayList<>();
    private final Map<Long, Long> alertedChunks = new HashMap<>();
    private static final long ALERT_GAP_MS = 4000;
    private long alertAt;
    private int ticks;
    private Flag nearest;
    private final Vector2d hit = new Vector2d();
    // the area layer sits on top of the chunk scans and is only rebuilt when one of these changes
    private record AreaKey(int scans, int x, int z, int radius, String detection, int reach, int threshold) {}
    private AreaKey areaKey;
    private boolean[] grown;
    private int[] peaks;

    public BaseFinder() {
        super("Base Finder", "Finds storage, farms, tunnels and underground players.", Category.DRDONUT, "Bases");
        simDistance.visibleWhen(() -> !detection.is(CLUES));
        areaScore.visibleWhen(() -> !detection.is(CLUES));
        alertCooldown.visibleWhen(() -> !alerts.is("Off"));
        chunks.visibleWhen(render::on);
        blockMarkers.visibleWhen(render::on);
        walls.visibleWhen(render::on);
        hLines.visibleWhen(render::on);
        tracers.visibleWhen(render::on);
        fillOpacity.visibleWhen(render::on);
        highlightColor.visibleWhen(() -> render.on() && chunks.on());
        for (Group group : BaseClues.GROUPS) {
            int i = group.ordinal();
            signals[i] = add(new BoolSetting("Find " + group.label, true));
            signals[i].visibleWhen(() -> false);
            colors[i] = add(new ColorSetting(group.label + " Color", group.color));
        }
        style.outline = true;
        style.lineWidth = 2;
        Layers.onRelease(Layers.Layer.WORLD, this::release);
        HudElementRegistry.attachElementAfter(VanillaHudElements.CROSSHAIR,
            Identifier.fromNamespaceAndPath(PitufosClient.MOD_ID, "base_finder"), (gui, delta) -> drawPanel(gui));
    }

    private boolean on(Kind kind) { return signals[kind.group.ordinal()].on(); }

    @Override public void onDisable() { release(); UiAtlas.releaseWorld(this); }

    private void release() {
        scanner.clear();
        flags.clear();
        targets.release();
        areaKey = null;
        grown = null;
        peaks = null;
        alertedChunks.clear();
        nearest = null;
        ticks = 0;
        alertAt = 0;
    }

    private static long key(BlockPos pos) { return ((long) (pos.getX() >> 4) << 32) | (pos.getZ() >> 4 & 0xFFFFFFFFL); }

    @Override public void onTick() {
        if (mc.player == null || mc.level == null || (ticks++ & (scanner.busy() ? 0 : 3)) != 0) return;
        if (!inspect.on() && !discovery.on()) UiAtlas.releaseWorld(this);
        boolean shafts = on(Kind.SHAFT), lights = on(Kind.HIDDEN);
        boolean cuts = detection.is(LIGHT);
        String brand = mc.player.connection.serverBrand();
        boolean palette = brand != null && brand.contains("DonutFolia");
        if ((shafts && !scanShafts) || (lights && !scanLights) || (cuts && !scanCuts) || palette != paletteOnly) scanner.clear();
        scanShafts = shafts;
        scanLights = lights;
        scanCuts = cuts;
        paletteOnly = palette;
        var pos = mc.player.blockPosition();
        Vec3 eye = mc.player.getEyePosition();
        double limit = range.dbl() * range.dbl();
        Map<Long, List<Marker>> byChunk = searchChunks(pos, eye);
        if (on(Kind.DISPLAY)) {
            for (var entity : mc.level.entitiesForRendering()) {
                if (!(entity instanceof ArmorStand || entity instanceof ItemFrame) || !underground(entity.blockPosition())) continue;
                merge(byChunk, new Marker(Kind.DISPLAY, 1, entity.blockPosition(), entity.getBoundingBox(), null));
            }
        }
        if (on(Kind.GHOST)) {
            PaletteGhosts.forEach(mc.level, pos.getX() >> 4, pos.getZ() >> 4, (int) Math.ceil(range.dbl() / 16), (chunk, section) -> {
                int count = 0;
                for (var block : section.blocks()) if (BaseClues.ghostClue(block)) count++;
                if (count == 0) return;
                merge(byChunk, new Marker(Kind.GHOST, count, BlockPos.containing(section.box().getCenter()), section.box(), null));
            });
        }
        if (on(Kind.LIVE)) {
            for (var other : mc.level.players()) {
                if (other == mc.player || other.isSpectator() || AntiBot.isBot(other)) continue;
                String name = other.getGameProfile().name();
                if (Friends.has(name)) continue;
                BlockPos at = other.blockPosition();
                if (!underground(at)) continue;
                byChunk.computeIfAbsent(key(at), k -> new ArrayList<>())
                    .add(new Marker(Kind.LIVE, 1, at, other.getBoundingBox(), name));
            }
        }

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
            clues.removeIf(c -> c.pos().distToCenterSqr(eye) > limit || !on(c.kind()));
            int total = 0, minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
            boolean live = false, area = false;
            for (var c : clues) {
                total += c.points();
                live |= c.live();
                area |= c.kind() == Kind.AREA;
                minY = Math.min(minY, c.pos().getY());
                maxY = Math.max(maxY, c.pos().getY());
            }
            if (clues.isEmpty() || (!live && !area && total < threshold)) continue;
            clues.sort((a, b) -> Integer.compare(b.points(), a.points()));

            BlockPos first = clues.getFirst().pos();
            int cx = first.getX() >> 4, cz = first.getZ() >> 4;
            AABB box = area ? BaseClues.chunkBox(cx, cz, Math.min(minY, -58), Math.max(maxY, 30))
                    : BaseClues.chunkBox(cx, cz, minY, maxY);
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
                if (blockMarkers.on()) targets.add(clue.box(), 2 + clue.kind().group.ordinal(), 0);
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

    /** One marker per kind per chunk: later ones only add to the count. */
    private static void merge(Map<Long, List<Marker>> byChunk, Marker marker) {
        var clues = byChunk.computeIfAbsent(key(marker.pos()), k -> new ArrayList<>());
        for (int i = 0; i < clues.size(); i++) {
            Marker old = clues.get(i);
            if (old.kind() != marker.kind()) continue;
            clues.set(i, new Marker(old.kind(), old.count() + marker.count(), old.pos(), old.box(), null));
            return;
        }
        clues.add(marker);
    }

    private boolean underground(BlockPos at) {
        return at.getY() < mc.level.getHeight(Heightmap.Types.MOTION_BLOCKING, at.getX(), at.getZ()) - 5;
    }

    /** Groups the scanned clues by chunk and adds the active areas of the chosen detection. */
    private Map<Long, List<Marker>> searchChunks(BlockPos center, Vec3 eye) {
        int radius = mc.options.getEffectiveRenderDistance() + 1, side = 2 * radius + 1;
        int pcx = center.getX() >> 4, pcz = center.getZ() >> 4, x0 = pcx - radius, z0 = pcz - radius;
        var scans = scanner.collect(mc.level, pcx, pcz, radius);
        var key = new AreaKey(scanner.version(), pcx, pcz, radius, detection.get(), simDistance.intValue(), areaScore.intValue());
        if (!key.equals(areaKey)) {
            judgeAreas(scans, side, x0, z0);
            areaKey = key;
        }
        Map<Long, List<Marker>> byChunk = new HashMap<>();
        double reach = range.dbl() + 16;
        for (var scan : scans) {
            double dx = (scan.cx() << 4) + 8 - eye.x, dz = (scan.cz() << 4) + 8 - eye.z;
            if (scan.clues().isEmpty() || dx * dx + dz * dz > reach * reach) continue;
            List<Marker> clues = new ArrayList<>(scan.clues());
            if (!grown[(scan.cx() - x0) * side + scan.cz() - z0]) clues.removeIf(c -> c.kind() == Kind.CRYSTAL);
            if (!clues.isEmpty()) byChunk.put(key(clues.getFirst().pos()), clues);
        }
        if (peaks == null || !on(Kind.AREA)) return byChunk;
        for (int i = 0; i < peaks.length; i++) {
            if (peaks[i] == 0) continue;
            BlockPos at = new BlockPos((x0 + i / side << 4) + 8, 0, (z0 + i % side << 4) + 8);
            byChunk.computeIfAbsent(key(at), k -> new ArrayList<>()).add(new Marker(Kind.AREA, peaks[i], at, new AABB(at), null));
        }
        return byChunk;
    }

    private void judgeAreas(List<BaseClues.Scan> scans, int side, int x0, int z0) {
        int[] heat = new int[side * side], mature = new int[side * side], buds = new int[side * side];
        boolean[] veto = new boolean[side * side], scanned = new boolean[side * side], hidden = new boolean[side * side];
        boolean[] budding = new boolean[side * side];
        boolean geodes = detection.is(GEODES);
        for (var scan : scans) {
            int i = (scan.cx() - x0) * side + scan.cz() - z0;
            scanned[i] = true;
            hidden[i] = scan.hidden();
            heat[i] = geodes ? scan.grown() : scan.cutLight() / LIGHT_CELLS;
            veto[i] = geodes && scan.growing();
            mature[i] = scan.mature();
            buds[i] = scan.buds();
            budding[i] = scan.budding();
        }
        // a geode can cross chunk borders, so it is judged together with the chunks around it
        int[] matureSum = AreaHeat.sums(side, i -> mature[i]), budSum = AreaHeat.sums(side, i -> buds[i]);
        int[] buddingSum = AreaHeat.sums(side, i -> budding[i] ? 1 : 0);
        grown = new boolean[side * side];
        for (var scan : scans) {
            int x = scan.cx() - x0, z = scan.cz() - z0;
            int clusters = AreaHeat.around(matureSum, side, x, z, 1), growing = AreaHeat.around(budSum, side, x, z, 1);
            grown[x * side + z] = clusters >= GEODE_CLUSTERS && 100 * clusters >= GEODE_PERCENT * (clusters + growing)
                    && AreaHeat.around(buddingSum, side, x, z, 1) > 0;
        }
        peaks = detection.is(CLUES) ? null
                : AreaHeat.peaks(side, simDistance.intValue(), heat, veto, scanned, hidden, areaScore.intValue());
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
                    : colors[index == 1 ? Group.PLAYERS.ordinal() : index - 2].argb();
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
        int accent = colors[focus.kind().group.ordinal()].argb() | 0xFF000000;
        int light = Colors.lerp(accent, 0xFFFFFFFF, 0.45f);
        UiAtlas.prepareWorld(this);
        String title = focus.label() + (focus.live() ? "" : "  ×" + focus.count());
        String badge = CONFIDENCE[selected.level()];
        String coords = StreamerMode.censor(meters + " m   ·   X " + pos.getX() + "   Y " + pos.getY() + "   Z " + pos.getZ());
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
            int rgb = colors[clue.kind().group.ordinal()].argb() | 0xFF000000;
            ClickGuiScreen.roundedSurface(gui, x + 7, ty, w - 14, 19, 5, 0x10FFFFFF, 0x07FFFFFF, 0);
            gui.fakeItem(FinderPanel.icon(clue.kind().icon), x + 10, ty + 1);
            String qty = clue.live() ? "LIVE" : "×" + clue.count();
            int qx = x + w - 14 - UiAtlas.width(qty, 1.1f);
            UiAtlas.text(gui, UiAtlas.fit(clue.label(), qx - x - 36, 1.1f), x + 31, ty + 5, 0xFFE4E8F2, 1.1f);
            UiAtlas.text(gui, qty, qx, ty + 5, Colors.lerp(rgb, 0xFFFFFFFF, 0.45f), 1.1f);
        }
    }

    private static final int ROW = 30, TOP = 24;
    @Override public int previewHeight(HeaderSetting page) { return page == hSignals ? TOP + ROW * signals.length : 0; }

    @Override public void previewClick(int x, int y, int width) {
        if (y < TOP) {
            if (x >= width - 46 && y >= 1 && y < 20) {
                boolean all = true;
                for (var s : signals) all &= s.on();
                for (var s : signals) s.set(!all);
            }
            return;
        }
        int i = (y - TOP) / ROW;
        if (i < signals.length && (y - TOP) % ROW < ROW - 3) signals[i].toggle();
    }

    @Override public void drawPreview(GuiGraphicsExtractor g, int x, int y, int w, int mouseX, int mouseY) {
        int enabled = 0;
        for (var s : signals) if (s.on()) enabled++;
        UiAtlas.text(g, enabled + " of " + signals.length + " selected", x + 3, y + 6, 0xFFB4BED6, 0.94f);
        String action = enabled == signals.length ? "Clear all" : "Select all";
        boolean hot = mouseX >= w - 46 && mouseX < w && mouseY >= 1 && mouseY < 20;
        ClickGuiScreen.roundedSurface(g, x + w - 46, y + 1, 46, 19, 6, hot ? 0x47B9DAFF : 0x24B9DAFF, 0x14B9DAFF, 0);
        UiAtlas.text(g, action, x + w - 23 - UiAtlas.width(action, 0.92f) / 2, y + 6, 0xFFD6E9FF, 0.92f);
        for (Group group : BaseClues.GROUPS) {
            int i = group.ordinal(), ty = y + TOP + i * ROW;
            boolean on = signals[i].on();
            int rgb = colors[i].argb() | 0xFF000000;
            boolean hover = mouseX >= 0 && mouseX < w && mouseY >= ty - y && mouseY < ty - y + ROW - 3;
            ClickGuiScreen.roundedSurface(g, x, ty, w, ROW - 3, 6,
                    hover ? 0x35B9DAFF : on ? Colors.alpha(rgb, 0x20) : 0x50090C16, 0x50090C16, 0);
            g.fakeItem(FinderPanel.icon(group.icon), x + 6, ty + 5);
            UiAtlas.text(g, group.label, x + 28, ty + 4, on ? 0xFFF2F5FF : 0xFF9EA8BF, 1);
            UiAtlas.text(g, UiAtlas.fit(group.hint, w - 57, 0.85f), x + 28, ty + 15, 0xFFADB9CD, 0.85f);
            int track = on ? rgb : 0xFF50586C;
            ClickGuiScreen.roundedSurface(g, x + w - 22, ty + 9, 16, 8, 4, track, track, 0);
            int knob = on ? 0xFF111521 : 0xFFC5CBD6;
            ClickGuiScreen.roundedSurface(g, x + w - (on ? 13 : 21), ty + 10, 6, 6, 3, knob, knob, 0);
        }
    }
}
