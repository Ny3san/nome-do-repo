package dev.pitufos.client.modules.combat;

import dev.pitufos.client.memory.Layers;
import dev.pitufos.client.module.Category;
import dev.pitufos.client.module.Module;
import dev.pitufos.client.render.EspDraw;
import dev.pitufos.client.render.Render3D;
import dev.pitufos.client.setting.BoolSetting;
import dev.pitufos.client.setting.ColorSetting;
import dev.pitufos.client.setting.NumberSetting;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/** Flight of enemies in the air with a mace, their landing and what they can hit from there. shortcut: not while they glide, since {@link Track} knows falls only. */
public final class MacePrediction extends Module {
    private static final int MAX_TICKS = 100;
    private static final double REACH = 3, HALF_WIDTH = 0.3, HEIGHT = 1.8, LIFT = 0.05;
    /** The points of a circle with radius 1. */
    private static final double[] COS = new double[33], SIN = new double[33];

    static {
        for (int i = 0; i < COS.length; i++) {
            COS[i] = Math.cos(Math.PI * 2 * i / (COS.length - 1));
            SIN[i] = Math.sin(Math.PI * 2 * i / (COS.length - 1));
        }
    }

    private record Flight(List<Vec3> path, boolean danger) {}

    private final BoolSetting onlyMace = add(new BoolSetting("Only With Mace", true)
        .desc("Only enemies with a mace in hand. Off: every enemy who falls, since they can swap to it last."));
    private final NumberSetting range = add(new NumberSetting("Range", 40, 8, 64, 4).suffix(" blocks"));
    private final BoolSetting path = add(new BoolSetting("Path", true).desc("Line of the flight."));
    private final BoolSetting box = add(new BoolSetting("Landing Box", true).desc("Where the player lands."));
    private final BoolSetting circle = add(new BoolSetting("Reach Circle", true).desc("What a mace hit reaches from the landing."));
    private final ColorSetting color = add(new ColorSetting("Color", "#FFFFFF"));
    private final ColorSetting dangerColor = add(new ColorSetting("Danger Color", "#FF5555").desc("When you stand inside the circle."));
    private final NumberSetting width = add(new NumberSetting("Line Width", 2, 0.5, 8, 0.5));

    /** Rebuilt every tick. */
    private final List<Flight> flights = new ArrayList<>();

    public MacePrediction() {
        super("MacePrediction", "Shows where enemies with a mace will land and whether they reach you.", Category.COMBAT, "Spear x Mace");
        Layers.onRelease(Layers.Layer.WORLD, flights::clear);
    }

    @Override public void onDisable() { flights.clear(); }

    @Override
    public void onTick() {
        flights.clear();
        var p = mc.player;
        if (p == null || mc.level == null) return;
        for (Player other : mc.level.players()) {
            if (!CombatRules.enemy(p, other) || other.onGround() || other.isFallFlying() || other.distanceToSqr(p) > range.dbl() * range.dbl()
                || onlyMace.on() && !other.getMainHandItem().is(Items.MACE) && !other.getOffhandItem().is(Items.MACE)) continue;
            var way = Track.of(other);
            List<Vec3> points = new ArrayList<>();
            Vec3 last = other.position();
            points.add(last);
            for (int tick = 1; tick <= MAX_TICKS; tick++) {
                Vec3 at = other.position().add(way.apply(tick));
                boolean landed = at.y == last.y && tick > 1;
                points.add(last = at);
                if (landed) break;
            }
            if (points.getFirst().distanceToSqr(last) < 0.01) continue; // no news from the server
            double x = p.getX() - last.x, z = p.getZ() - last.z, reach = REACH + HALF_WIDTH;
            flights.add(new Flight(points, x * x + z * z <= reach * reach && Math.abs(p.getY() - last.y) <= REACH));
        }
    }

    @Override
    public void onRender3d(LevelRenderContext ctx) {
        if (flights.isEmpty()) return;
        var batch = Render3D.begin(ctx, EspDraw.cameraPos(), true);
        for (int f = 0; f < flights.size(); f++) {
            Flight flight = flights.get(f);
            int paint = flight.danger ? dangerColor.argb() : color.argb();
            if (path.on()) for (int i = 1; i < flight.path.size(); i++) {
                Vec3 a = flight.path.get(i - 1), b = flight.path.get(i);
                batch.line(a.x, a.y, a.z, b.x, b.y, b.z, paint, width.flt());
            }
            Vec3 end = flight.path.getLast();
            if (box.on()) batch.outline(end.x - HALF_WIDTH, end.y, end.z - HALF_WIDTH, end.x + HALF_WIDTH, end.y + HEIGHT, end.z + HALF_WIDTH, paint, width.flt());
            if (circle.on()) for (int i = 1; i < COS.length; i++)
                batch.line(end.x + COS[i - 1] * REACH, end.y + LIFT, end.z + SIN[i - 1] * REACH, end.x + COS[i] * REACH, end.y + LIFT, end.z + SIN[i] * REACH, paint, width.flt());
        }
        batch.draw();
    }
}
