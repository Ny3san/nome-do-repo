package dev.pitufos.client.modules.visual;

import dev.pitufos.client.config.Friends;
import dev.pitufos.client.memory.Layers;
import dev.pitufos.client.module.Category;
import dev.pitufos.client.module.Module;
import dev.pitufos.client.render.*;
import dev.pitufos.client.setting.*;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;

public final class PlayerESP extends Module {
    private final ModeSetting style = add(new ModeSetting("Style", "Both", EspDraw.STYLES));
    private final NumberSetting width = add(new NumberSetting("Line Width", 2, 0.5, 8, 0.5));
    private final NumberSetting opacity = add(new NumberSetting("Fill Opacity", 0.18, 0.01, 1, 0.01));
    private final NumberSetting padding = add(new NumberSetting("Box Padding", 0.05, 0, 0.5, 0.01).suffix("m"));
    private final NumberSetting range = add(new NumberSetting("Range", 128, 8, 512, 4).suffix("m")
            .desc("Maximum camera distance. Only players loaded by the client can appear."));
    private final BoolSetting walls = add(new BoolSetting("Through Walls", true));
    private final BoolSetting fade = add(new BoolSetting("Distance Fade", false));

    private final HeaderSetting filters = add(new HeaderSetting("Players"));
    private final BoolSetting friends = add(new BoolSetting("Friends", true));
    private final BoolSetting team = add(new BoolSetting("Teammates", true));
    private final BoolSetting invisible = add(new BoolSetting("Invisible Players", true));
    private final BoolSetting spectators = add(new BoolSetting("Spectators", false));

    private final HeaderSetting colors = add(new HeaderSetting("Colors"));
    private final ModeSetting mode = add(new ModeSetting("Color Mode", "Custom", "Custom", "Health", "Distance")
            .desc("Health and distance use a red-to-green gradient. Friends and teammates keep their colors."));
    private final ColorSetting playerColor = add(new ColorSetting("Player Color", "#FF546E"));
    private final ColorSetting friendColor = add(new ColorSetting("Friend Color", "#42E5FF"));
    private final ColorSetting teamColor = add(new ColorSetting("Team Color", "#67F893"));
    private final BoolSetting sameFill = add(new BoolSetting("Fill Matches Outline", true));
    private final ColorSetting fillColor = add(new ColorSetting("Custom Fill", "#FFFFFF"));

    private final HeaderSetting lines = add(new HeaderSetting("Tracers and Beams"));
    private final BoolSetting tracers = add(new BoolSetting("Tracers", false));
    private final BoolSetting sameTracer = add(new BoolSetting("Tracer Uses Player Color", true));
    private final ColorSetting tracerColor = add(new ColorSetting("Tracer Color", "#FFFFFFC8"));
    private final BoolSetting beam = add(new BoolSetting("Sky Beam", false));
    private final NumberSetting beamHeight = add(new NumberSetting("Beam Height", 64, 8, 320, 8).suffix("m"));
    private final ColorSetting beamColor = add(new ColorSetting("Beam Color", "#FFFFFFB4"));

    private final TargetSet targets = new TargetSet();
    private final TargetRenderer.Style draw = new TargetRenderer.Style();
    private final int[] palette = new int[3 * 4];

    public PlayerESP() {
        super("PlayerESP", "Highlights other players with boxes, tracers and beams.", Category.VISUAL, "ESP");
        width.visibleWhen(() -> !style.is("Fill") || tracers.on() || beam.on());
        opacity.visibleWhen(() -> !style.is("Outline"));
        sameFill.visibleWhen(() -> !style.is("Outline"));
        fillColor.visibleWhen(() -> !style.is("Outline") && !sameFill.on());
        playerColor.visibleWhen(() -> mode.is("Custom"));
        friendColor.visibleWhen(friends::on);
        teamColor.visibleWhen(team::on);
        sameTracer.visibleWhen(tracers::on);
        tracerColor.visibleWhen(() -> tracers.on() && !sameTracer.on());
        beamHeight.visibleWhen(beam::on);
        beamColor.visibleWhen(beam::on);
        Layers.onRelease(Layers.Layer.WORLD, targets::release);
    }

    @Override public void onDisable() { targets.release(); }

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
        var players = mc.level.players();
        targets.clear();
        if (players.size() < 2) return;
        var cam = EspDraw.cameraPos();
        double back = 1.0 - mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        double pad = padding.dbl(), limit = range.dbl();
        boolean health = mode.is("Health"), distance = mode.is("Distance");
        for (int i = 0; i < players.size(); i++) {
            var p = players.get(i);
            if (p == mc.player || !p.isAlive() || (p.isSpectator() && !spectators.on())
                    || (p.isInvisible() && !invisible.on())) continue;
            boolean friend = Friends.has(p.getGameProfile().name());
            boolean ally = !friend && mc.player.isAlliedTo(p);
            if ((friend && !friends.on()) || (ally && !team.on())) continue;

            // Translate the current pose's bounds to the interpolated render position.
            var b = p.getBoundingBox();
            double dx = (p.xOld - p.getX()) * back;
            double dy = (p.yOld - p.getY()) * back;
            double dz = (p.zOld - p.getZ()) * back;
            int dye = 0;
            if (health || distance) {
                float t = health ? p.getHealth() / p.getMaxHealth()
                        : (float) (cam.distanceTo(p.position()) / limit);
                dye = Colors.lerp(0xFFFF394C, 0xFF42FF83, t) & 0xFFFFFF;
            }
            targets.add(b.minX + dx - pad, b.minY + dy - pad, b.minZ + dz - pad,
                    b.maxX + dx + pad, b.maxY + dy + pad, b.maxZ + dz + pad, friend ? 1 : ally ? 2 : 0, dye);
        }
        if (targets.size() == 0) return;
        palette(0, health || distance ? 0xFFFFFFFF : playerColor.argb(), health || distance);
        palette(1, friendColor.argb(), false);
        palette(2, teamColor.argb(), false);
        draw.outline = !style.is("Fill");
        draw.fill = !style.is("Outline");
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
