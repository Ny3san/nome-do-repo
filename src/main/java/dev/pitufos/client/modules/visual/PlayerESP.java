package dev.pitufos.client.modules.visual;

import dev.pitufos.client.config.Friends;
import dev.pitufos.client.gui.ClickGuiScreen;
import dev.pitufos.client.memory.Layers;
import dev.pitufos.client.module.Category;
import dev.pitufos.client.module.Module;
import dev.pitufos.client.modules.misc.AntiBot;
import dev.pitufos.client.modules.misc.StreamerMode;
import dev.pitufos.client.render.*;
import dev.pitufos.client.setting.*;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.UUID;
import dev.pitufos.client.gui.PlayerOverlay;
import dev.pitufos.client.gui.UiAtlas;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.PlayerSkinWidget;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

public final class PlayerESP extends Module {
    private static PlayerESP instance;

    private final HeaderSetting hStyle = add(new HeaderSetting("Style"));
    private final NumberSetting range = add(new NumberSetting("Range", 64, 8, 512, 4).suffix("m")
            .desc("Maximum camera distance. Only players loaded by the client can appear."));
    private final ModeSetting shape = add(new ModeSetting("Mode", "Corners", "Box", "2D", "Corners", "Skeleton", "Shader")
            .desc("Box: 3D box. 2D: flat frame facing you. Corners: flat brackets. Skeleton: the bones in their pose. Shader: vanilla glow outline."));
    private final ModeSetting style = add(new ModeSetting("Style", "Outline", EspDraw.STYLES));
    private final NumberSetting width = add(new NumberSetting("Line Width", 2, 0.5, 8, 0.5));

    private final HeaderSetting hColors = add(new HeaderSetting("Colors"));
    private final ModeSetting mode = add(new ModeSetting("Color Mode", "Custom", "Custom", "Health", "Distance")
            .desc("Health and distance use a red-to-green gradient. Teammates and friends keep their color."));
    private final ColorSetting playerColor = add(new ColorSetting("Player Color", "#56F88B"));
    private final ColorSetting teamColor = add(new ColorSetting("Team Color", "#67F893"));
    private final ColorSetting friendColor = add(new ColorSetting("Friend Color", "#4DB8FF"));
    private final BoolSetting sameFill = add(new BoolSetting("Fill Matches Outline", true));
    private final ColorSetting fillColor = add(new ColorSetting("Custom Fill", "#FFFFFF"));

    private final HeaderSetting hOverlay = add(new HeaderSetting("Overlay"));
    private final BoolSetting names = add(new BoolSetting("Name Tag", true));
    private final BoolSetting meters = add(new BoolSetting("Distance", true));
    private final BoolSetting healthBar = add(new BoolSetting("Health Bar", true));
    private final BoolSetting popCount = add(new BoolSetting("Totem Pops", true)
            .desc("Behind the name: how many totems the player lost since they last died. Counts while Player ESP is on."));
    private final NumberSetting labelScale = add(new NumberSetting("Overlay Size", 1.15, 0.75, 1.75, 0.05).suffix("x"));
    private final NumberSetting barWidth = add(new NumberSetting("Health Width", 5, 3, 9, 1));
    private final NumberSetting padding = add(new NumberSetting("Box Padding", 0.05, 0, 0.5, 0.01).suffix("m"));
    private final NumberSetting opacity = add(new NumberSetting("Fill Opacity", 0.18, 0.01, 1, 0.01));

    private final HeaderSetting hPlayers = add(new HeaderSetting("Players"));
    private final BoolSetting walls = add(new BoolSetting("Through Walls", true));
    private final BoolSetting fade = add(new BoolSetting("Distance Fade", false));
    private final BoolSetting team = add(new BoolSetting("Teammates", true));
    private final BoolSetting friends = add(new BoolSetting("Friends", true)
            .desc("Players in your Friends list, with their nickname."));
    private final BoolSetting invisible = add(new BoolSetting("Invisible Players", true));
    private final BoolSetting spectators = add(new BoolSetting("Spectators", false));

    private final HeaderSetting hLines = add(new HeaderSetting("Lines"));
    private final BoolSetting tracers = add(new BoolSetting("Tracers", false));
    private final BoolSetting sameTracer = add(new BoolSetting("Tracer Uses Player Color", true));
    private final ColorSetting tracerColor = add(new ColorSetting("Tracer Color", "#FFFFFFC8"));
    private final BoolSetting beam = add(new BoolSetting("Sky Beam", false));
    private final NumberSetting beamHeight = add(new NumberSetting("Beam Height", 64, 8, 320, 8).suffix("m"));
    private final ColorSetting beamColor = add(new ColorSetting("Beam Color", "#FFFFFFB4"));

    private final TargetSet targets = new TargetSet();
    private final TargetRenderer.Style draw = new TargetRenderer.Style();
    private final Skeleton bones = new Skeleton();
    private final int[] palette = new int[3 * 4];

    private final BoolSetting[] badges = {names, healthBar, meters};
    private PlayerSkinWidget preview;
    private final Map<Player, PlayerOverlay> overlays = new IdentityHashMap<>();
    private String[] distances;
    /** By UUID: the count outlives a player leaving the render distance. */
    private final Object2IntOpenHashMap<UUID> pops = new Object2IntOpenHashMap<>();

    public PlayerESP() {
        super("PlayerESP", "Shows player names, health and distance with configurable outlines.", Category.VISUAL, "ESP");
        instance = this;
        for (var badge : badges) badge.visibleWhen(() -> false);
        labelScale.visibleWhen(() -> names.on() || meters.on() || healthBar.on());
        popCount.visibleWhen(names::on);
        style.visibleWhen(this::framed);
        padding.visibleWhen(this::framed);
        barWidth.visibleWhen(healthBar::on);
        width.visibleWhen(() -> shape.is("Skeleton") || framed() && !style.is("Fill") || tracers.on() || beam.on());
        opacity.visibleWhen(this::filled);
        playerColor.visibleWhen(() -> mode.is("Custom"));
        teamColor.visibleWhen(team::on);
        friendColor.visibleWhen(friends::on);
        sameFill.visibleWhen(this::filled);
        fillColor.visibleWhen(() -> filled() && !sameFill.on());
        sameTracer.visibleWhen(tracers::on);
        tracerColor.visibleWhen(() -> tracers.on() && !sameTracer.on());
        beamHeight.visibleWhen(beam::on);
        beamColor.visibleWhen(beam::on);
        Layers.onRelease(Layers.Layer.GUI, () -> preview = null);
        Layers.onRelease(Layers.Layer.WORLD, this::release);
    }

    private boolean framed() { return !shape.is("Shader") && !shape.is("Skeleton"); }

    private boolean filled() { return framed() && !style.is("Outline"); }

    private void release() {
        targets.release();
        overlays.clear();
        bones.release();
        distances = null;
        pops.clear();
    }

    @Override public void onDisable() {
        release();
        UiAtlas.releaseWorld(this);
    }

    @Override public void onTick() {
        if (mc.level == null || mc.player == null) return;
        if (!names.on() && !meters.on() && !healthBar.on()) {
            overlays.clear();
            UiAtlas.releaseWorld(this);
            return;
        }
        UiAtlas.prepareWorld(this);
        if (meters.on() && distances == null) {
            distances = new String[(int) range.max + 1];
            for (int i = 0; i < distances.length; i++) distances[i] = i + "m";
        }
        overlays.keySet().removeIf(p -> p.isRemoved() || !friends.on() && Friends.has(p));
        for (var p : mc.level.players()) {
            if (p == mc.player || !friends.on() && Friends.has(p)) continue;
            if (p.isDeadOrDying()) pops.removeInt(p.getUUID());
            var overlay = overlays.computeIfAbsent(p, ignored -> new PlayerOverlay());
            if (!names.on()) overlay.name = null;
            else if (overlay.name == null || mc.player.tickCount % 10 == 0) overlay.name = label(p);
        }
    }

    private String label(Player p) {
        String display = Friends.rename(p.getDisplayName()).getString();
        if (!UiAtlas.supports(display) || display.isBlank()) display = p.getGameProfile().name();
        if (!UiAtlas.supports(display)) display = "Player";
        int popped = popCount.on() ? pops.getInt(p.getUUID()) : 0;
        return popped == 0 ? display : display + "  -" + popped;
    }

    /** The server showed {@code p} using up a totem. */
    public static void popped(Player p) {
        if (!instance.isEnabled()) return;
        instance.pops.addTo(p.getUUID(), 1);
        PlayerOverlay overlay = instance.overlays.get(p);
        if (overlay != null && overlay.name != null) overlay.name = instance.label(p);
    }

    // Leave vanilla tags intact until the replacement text is ready.
    public static boolean replacesName(Entity entity, double x, double y, double z) {
        PlayerESP m = instance;
        if (m == null || !m.isEnabled() || !m.names.on() || mc.player == null || !(entity instanceof Player p)
                || !m.shown(p)) return false;
        PlayerOverlay overlay = m.overlays.get(p);
        if (overlay == null || overlay.name == null) return false;
        var box = p.getBoundingBox();
        double midY = y + (box.minY + box.maxY) * 0.5 - p.getY();
        return EspDraw.cameraPos().distanceToSqr(x, midY, z) <= m.range.dbl() * m.range.dbl();
    }

    private boolean shown(Player p) {
        if (p == mc.player || !p.isAlive() || (p.isSpectator() && !spectators.on())
                || (p.isInvisible() && !invisible.on())) return false;
        if (Friends.has(p)) return friends.on();
        return !AntiBot.isBot(p) && (team.on() || !mc.player.isAlliedTo(p));
    }

    private int healthColor(float t) { return Colors.lerp(0xFFFF394C, 0xFF42FF83, t) | 0xFF000000; }

    private int colorOf(Player p) {
        if (Friends.has(p)) return friendColor.argb();
        if (mc.player.isAlliedTo(p)) return teamColor.argb();
        if (mode.is("Health")) return healthColor(p.getHealth() / p.getMaxHealth());
        if (mode.is("Distance")) return healthColor((float) (EspDraw.cameraPos().distanceTo(p.position()) / range.dbl()));
        return playerColor.argb();
    }

    /** Outline colour for the glow shader, 0 to leave the entity alone. Called by EntityRendererMixin. */
    public static int glowColor(Entity e) {
        PlayerESP m = instance;
        if (m == null || !m.isEnabled() || !m.shape.is("Shader") || mc.player == null
                || !(e instanceof Player p) || !m.shown(p)
                || EspDraw.cameraPos().distanceTo(p.position()) > m.range.dbl()) return 0;
        return m.colorOf(p) | 0xFF000000;
    }

    /** Camera-facing brackets around one player. */
    private void flat(Render3D.Batch batch, EspDraw.View v, Player p, double x, double y1, double y2, double z, double half, float alpha) {
        double len = Math.hypot(v.fx(), v.fz());
        if (len < 1e-4) return; // looking straight down: the flat shape has no width
        double rx = -v.fz() / len * half, rz = v.fx() / len * half;
        double lx = x - rx, lz = z - rz, hx = x + rx, hz = z + rz;
        float w = width.flt();
        int color = Colors.mulAlpha(colorOf(p), alpha);
        if (!style.is("Fill")) {
            if (shape.is("2D")) {
                batch.line(lx, y1, lz, hx, y1, hz, color, w);
                batch.line(lx, y2, lz, hx, y2, hz, color, w);
                batch.line(lx, y1, lz, lx, y2, lz, color, w);
                batch.line(hx, y1, hz, hx, y2, hz, color, w);
            } else {
                double side = (y2 - y1) * 0.2;
                for (int i = 0; i < 4; i++) {
                    boolean right = (i & 1) != 0, high = (i & 2) != 0;
                    double px = right ? hx : lx, pz = right ? hz : lz, py = high ? y2 : y1;
                    double in = right ? -0.5 : 0.5;
                    batch.line(px, py, pz, px + rx * in, py, pz + rz * in, color, w);
                    batch.line(px, py, pz, px, py + (high ? -side : side), pz, color, w);
                }
            }
        }
        if (!style.is("Outline")) batch.face(lx, lz, hx, hz, y1, y2,
                Colors.mulAlpha(sameFill.on() ? color : Colors.mulAlpha(fillColor.argb(), alpha), opacity.flt()));
    }

    private static final int CARD = 104, FIRST = 13, ROW = 27;

    @Override public int previewHeight(HeaderSetting page) { return page == hLines ? 0 : CARD + 4; }

    public void rotatePreview(MouseButtonEvent click, double dx, double dy) {
        if (preview != null) preview.mouseDragged(click, dx, dy);
    }

    private int badgeAt(int x, int y, int w) {
        int dy = y - FIRST;
        return x >= w / 2 + 3 && x < w && dy >= 0 && dy < ROW * badges.length && dy % ROW < ROW - 3 ? dy / ROW : -1;
    }

    @Override public void previewClick(int x, int y, int w) {
        int i = badgeAt(x, y, w);
        if (i >= 0) badges[i].toggle();
    }

    private static void pill(GuiGraphicsExtractor c, int x, int y, int w, int h, int color) {
        ClickGuiScreen.roundedSurface(c, x, y, w, h, Math.min(w, h) / 2, color, color, 0);
    }

    private void frame(GuiGraphicsExtractor c, int l, int t, int r, int b, int stroke, int color) {
        int dx = shape.is("Corners") ? (r - l) / 4 : (r - l) / 2;
        int dy = shape.is("Corners") ? (b - t) / 5 : (b - t) / 2;
        for (int i = 0; i < 4; i++) {
            boolean left = (i & 1) == 0, top = (i & 2) == 0;
            int px = left ? l : r - stroke, py = top ? t : b - stroke;
            c.fill(left ? l : r - dx, py, left ? l + dx : r, py + stroke, color);
            c.fill(px, top ? t : b - dy, px + stroke, top ? t + dy : b, color);
        }
    }

    private static void bones(GuiGraphicsExtractor c, int x, int y, int stroke, int color) {
        c.fill(x, y - 26, x + stroke, y + 5, color);
        c.fill(x - 10, y - 13, x + 10, y - 13 + stroke, color);
        c.fill(x - 4, y + 5, x + 4, y + 5 + stroke, color);
        for (int side = -1; side <= 1; side += 2) {
            c.fill(x + side * 10, y - 13, x + side * 10 + stroke, y + 7, color);
            c.fill(x + side * 4, y + 5, x + side * 4 + stroke, y + 27, color);
        }
    }

    private void tag(GuiGraphicsExtractor c, String text, int cx, int y, int color, float size) {
        int width = UiAtlas.width(text, size);
        c.fill(cx - width / 2 - 3, y - 2, cx + width / 2 + 3, y + Math.round(9 * size) + 2, 0xAD090B10);
        UiAtlas.text(c, text, cx - width / 2, y, color, size);
    }

    @Override public void drawPreview(GuiGraphicsExtractor c, int x, int y, int w, int mouseX, int mouseY) {
        int cx = x + w / 4 + 3, cy = y + CARD / 2;
        boolean shader = shape.is("Shader");
        int pad = !framed() ? 0 : Math.round(padding.flt() * 10);
        int l = cx - 19 - pad, r = cx + 19 + pad, t = cy - 29 - pad, b = cy + 29 + pad;
        int distance = Math.min(11, range.intValue());
        int color = mode.is("Custom") ? playerColor.argb() : healthColor(mode.is("Health") ? 0.8f : distance / range.flt());
        if (fade.on()) color = Colors.mulAlpha(color, Math.max(0.1f, 1 - distance / range.flt()));
        int light = Colors.lerp(color | 0xFF000000, 0xFFFFFFFF, 0.76f);
        boolean overModel = mouseX >= 0 && mouseX < w / 2 && mouseY >= 0 && mouseY < CARD;
        ClickGuiScreen.roundedSurface(c, x, y, w / 2, CARD, 7, overModel ? 0xFF343539 : 0xFF222326, 0xFF101113, 0);
        int split = x + w / 2, hot = badgeAt(mouseX, mouseY, w);
        for (int i = 0; i < badges.length; i++) {
            int top = y + FIRST + i * ROW;
            boolean on = badges[i].on();
            int bg = hot == i ? 0x1BFFFFFF : 0x09FFFFFF;
            ClickGuiScreen.roundedSurface(c, split + 3, top, w - w / 2 - 3, ROW - 3, 6, bg, bg, 0);
            UiAtlas.text(c, badges[i].name, split + 9, top + 8, on ? 0xFFF5F7FF : 0xFFB7BDCB, 1);
            int sx = x + w - 22;
            pill(c, sx, top + 8, 16, 8, on ? light : 0xFF4B5364);
            pill(c, sx + (on ? 9 : 1), top + 9, 6, 6, on ? 0xFF10201B : 0xFFD6DAE3);
        }
        if (filled()) c.fill(l, t, r, b, Colors.mulAlpha(sameFill.on() ? color : fillColor.argb(), opacity.flt()));
        if (shader) {
            int glow = Colors.mulAlpha(color, 0.25f);
            ClickGuiScreen.roundedSurface(c, cx - 21, cy - 35, 42, 70, 12, glow, glow, 0);
        }
        if (mc.player != null) {
            // Vanilla skin pictures use absolute GUI coordinates, ignoring the drawer's pose.
            var pose = c.pose();
            int size = Math.max(1, Math.round(64 * pose.m00()));
            if (preview == null) preview = new PlayerSkinWidget(size, size, mc.getEntityModels(), () -> mc.player.getSkin());
            preview.setRectangle(size, size, Math.round(cx * pose.m00() + pose.m20()) - size / 2,
                    Math.round(cy * pose.m11() + pose.m21()) - size / 2);
            preview.extractRenderState(c, -1, -1, 0);
        }
        int stroke = Math.max(1, Math.round(width.flt() / (mc.getWindow().getGuiScale() * c.pose().m00())));
        if (shape.is("Skeleton")) bones(c, cx, cy, stroke, color);
        else if (!shader && !style.is("Fill")) frame(c, l, t, r, b, stroke, color);
        float size = 0.92f + (labelScale.flt() - 1f) * 0.4f;
        if (names.on()) {
            String name = StreamerMode.censor(mc.getUser().getName());
            if (!UiAtlas.supports(name)) name = "Player";
            while (name.length() > 1 && UiAtlas.width(name, size) > w / 2 - 22) name = name.substring(0, name.length() - 1);
            tag(c, name, cx, t - 15, light, size);
        }
        if (meters.on()) tag(c, distance + "m", cx, b + 4, light, size);
        if (healthBar.on()) {
            int bar = barWidth.intValue(), left = l - bar - 5;
            int missing = (b - t) / 5;
            pill(c, left - 1, t - 1, bar + 2, b - t + 2, 0xFF394055);
            pill(c, left, t + missing, bar, b - t - missing, healthColor(0.8f));
        }
    }

    private void palette(int type, int color, boolean gradient) {
        int i = type * 4;
        palette[i] = color;
        palette[i + 1] = Colors.mulAlpha(sameFill.on() ? color : fillColor.argb(), opacity.flt());
        palette[i + 2] = sameTracer.on() ? color : tracerColor.argb();
        int flags = TargetRenderer.ENABLED;
        if (gradient) {
            flags |= TargetRenderer.DYE_OUTLINE;
            if (sameFill.on()) flags |= TargetRenderer.DYE_FILL;
            if (sameTracer.on()) flags |= TargetRenderer.DYE_TRACER;
        }
        palette[i + 3] = flags;
    }

    @Override public void onRender3d(LevelRenderContext ctx) {
        if (mc.level == null || mc.player == null) return;
        boolean needsTargets = shape.is("Box") || tracers.on() || beam.on();
        if (!needsTargets && !healthBar.on() && !names.on() && !meters.on() && shape.is("Shader")) return;
        var players = mc.level.players();
        targets.clear();
        if (players.isEmpty()) return;
        var cam = EspDraw.cameraPos();
        double back = 1.0 - mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        double pad = !framed() ? 0 : padding.dbl(), limit = range.dbl();
        boolean health = mode.is("Health"), distance = mode.is("Distance");
        EspDraw.View view = EspDraw.view();
        var camera = mc.gameRenderer.mainCamera();
        double unit = 2 * Math.tan(Math.toRadians(camera.getFov()) * 0.5) * labelScale.dbl()
                / Math.max(1, mc.getWindow().getGuiScaledHeight());
        boolean skeleton = shape.is("Skeleton");
        Render3D.Batch batch = skeleton || shape.is("Corners") || shape.is("2D")
                ? Render3D.begin(ctx, view.cam, walls.on()) : null;
        for (int i = 0; i < players.size(); i++) {
            var p = players.get(i);
            // Translate the current pose's bounds to the interpolated render position.
            var b = p.getBoundingBox();
            double dx = (p.xOld - p.getX()) * back;
            double dy = (p.yOld - p.getY()) * back;
            double dz = (p.zOld - p.getZ()) * back;
            double x = (b.minX + b.maxX) * 0.5 + dx, z = (b.minZ + b.maxZ) * 0.5 + dz;
            double y = (b.minY + b.maxY) * 0.5 + dy;
            double d2 = view.dist2(x, y, z);
            if (d2 > limit * limit) continue;
            boolean front = view.inFront(x, y, z, 1.5);
            if ((!front && !tracers.on() && !beam.on()) || !shown(p)) continue;
            double dist = Math.sqrt(d2);
            float alpha = fade.on() ? (float) Math.max(0.1, 1 - dist / limit) : 1;
            double bottom = b.minY + dy - pad, top = b.maxY + dy + pad;
            if (skeleton && front) bones.draw(batch, p, Colors.mulAlpha(colorOf(p), alpha), width.flt());
            else if (batch != null && front)
                flat(batch, view, p, x, bottom, top, z, (b.maxX - b.minX) * 0.5 + pad + 0.1, alpha);
            PlayerOverlay overlay = overlays.get(p);
            if (overlay != null && view.inFront(x, y, z, 0)) {
                double depth = (x - cam.x) * view.fx() + (y - cam.y) * view.fy() + (z - cam.z) * view.fz();
                float scale = (float) (Math.max(0.1, depth) * unit);
                overlay.tint = Colors.lerp(colorOf(p) | 0xFF000000, 0xFFFFFFFF, 0.50f);
                overlay.alpha = Math.max(0.6f, alpha);
                overlay.distance = meters.on() && distances != null ? distances[(int) Math.round(dist)] : null;
                overlay.health = healthBar.on() ? Math.clamp(p.getHealth() / p.getMaxHealth(), 0f, 1f) : -1;
                overlay.healthColor = healthColor(overlay.health);
                overlay.barWidth = barWidth.flt();
                double half = (b.maxX - b.minX) * 0.5 + pad + 0.1;
                overlay.submit(ctx, mc.gameRenderer.mainCamera(), x - cam.x, bottom - cam.y, z - cam.z,
                        top - bottom, half, scale, walls.on());
            }
            if (!needsTargets) continue;
            int type = Friends.has(p) ? 2 : mc.player.isAlliedTo(p) ? 1 : 0;
            int dye = 0;
            if (health || distance) {
                float t = health ? p.getHealth() / p.getMaxHealth()
                        : (float) (dist / limit);
                dye = Colors.lerp(0xFFFF394C, 0xFF42FF83, t) & 0xFFFFFF;
            }
            targets.add(b.minX + dx - pad, b.minY + dy - pad, b.minZ + dz - pad,
                    b.maxX + dx + pad, b.maxY + dy + pad, b.maxZ + dz + pad, type, dye);
        }
        if (batch != null) batch.draw();
        if (targets.size() == 0) return;
        palette(0, health || distance ? 0xFFFFFFFF : playerColor.argb(), health || distance);
        palette(1, teamColor.argb(), false);
        palette(2, friendColor.argb(), false);
        draw.outline = shape.is("Box") && !style.is("Fill");
        draw.fill = shape.is("Box") && !style.is("Outline");
        draw.lineWidth = width.flt();
        draw.range = limit;
        draw.walls = walls.on();
        draw.fade = fade.on();
        draw.tracer = tracers.on();
        draw.beam = beam.on();
        draw.beamHeight = beamHeight.dbl();
        draw.beamColor = beamColor.argb();
        TargetRenderer.draw(ctx, targets, palette, draw);
    }
}
