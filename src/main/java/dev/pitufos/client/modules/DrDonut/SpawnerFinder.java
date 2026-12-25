package dev.pitufos.client.modules.DrDonut;

import dev.pitufos.client.module.Category;
import dev.pitufos.client.module.Module;
import dev.pitufos.client.render.Colors;
import dev.pitufos.client.memory.Layers;
import dev.pitufos.client.render.ChunkScan;
import dev.pitufos.client.render.EspDraw;
import dev.pitufos.client.render.PaletteGhosts;
import dev.pitufos.client.render.TargetRenderer;
import dev.pitufos.client.render.TargetSet;
import dev.pitufos.client.setting.*;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraft.world.level.block.entity.TrialSpawnerBlockEntity;
import net.minecraft.network.chat.Component;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunk;

/** Highlights mob spawners (and optionally trial spawners) in loaded chunks. */
public class SpawnerFinder extends Module {
    private record Target(BlockPos pos, AABB box, boolean trial, double cx, double cy, double cz) {}

    private final HeaderSetting hTargets = add(new HeaderSetting("Targets"));
    private final BoolSetting trial = add(new BoolSetting("Trial Spawners", false).desc("Also highlight trial spawners."));
    private final BoolSetting ghosts = add(new BoolSetting("Removed / Hidden", true).desc("Also mark the 16x16x16 area whose block palette still lists a spawner that is not visible there: removed, or hidden by the server."));
    private final BoolSetting notify = add(new BoolSetting("Chat Notify", true).desc("Print coordinates in chat when a new spawner is found."));
    private final HeaderSetting hDisplay = add(new HeaderSetting("Display"));
    private final ModeSetting style = add(new ModeSetting("Style", "Both", EspDraw.STYLES).desc("Outline, filled box or both."));
    private final NumberSetting lineWidth = add(new NumberSetting("Line Width", 2.5, 0.5, 8.0, 0.5));
    private final NumberSetting fillAlpha = add(new NumberSetting("Fill Opacity", 0.3, 0.02, 1.0, 0.01));
    private final NumberSetting range = add(new NumberSetting("Range", 128, 16, 512, 8).suffix("m"));
    private final BoolSetting walls = add(new BoolSetting("Through Walls", true));
    private final BoolSetting fade = add(new BoolSetting("Distance Fade", false));
    private final HeaderSetting hLines = add(new HeaderSetting("Lines"));
    private final BoolSetting tracers = add(new BoolSetting("Tracers", false));
    private final BoolSetting tracerSame = add(new BoolSetting("Tracer Uses Outline Color", true));
    private final ColorSetting tracerColor = add(new ColorSetting("Tracer Color", "#FFFFFFC8"));
    private final BoolSetting beam = add(new BoolSetting("Sky Beam", false).desc("Vertical line above each spawner so it is easy to spot from afar."));
    private final NumberSetting beamHeight = add(new NumberSetting("Beam Height", 64, 8, 320, 8).suffix("m"));
    private final ColorSetting beamColor = add(new ColorSetting("Beam Color", "#28FF78B4"));
    private final HeaderSetting hColors = add(new HeaderSetting("Colors"));
    private final ColorSetting outlineColor = add(new ColorSetting("Outline Color", "#28FF78"));
    private final BoolSetting sameFill = add(new BoolSetting("Fill Matches Outline", true));
    private final ColorSetting fillColor = add(new ColorSetting("Fill Color", "#28FF78"));
    private final ColorSetting trialColor = add(new ColorSetting("Trial Spawner Color", "#FFBE28"));

    private final TargetSet set = new TargetSet();
    private final TargetRenderer.Style rs = new TargetRenderer.Style();
    private final int[] palette = new int[4 * 4];
    private final Set<BlockPos> announced = new HashSet<>();
    private int tickCounter;
    private final ChunkScan<Target> scanner = new ChunkScan<>(this::scanChunk);

    public SpawnerFinder() {
        super("SpawnerFinder", "Highlights mob spawners so you can find dungeons and farms.", Category.DRDONUT, "Spawners");
        fillAlpha.visibleWhen(() -> !style.is("Outline"));
        sameFill.visibleWhen(() -> !style.is("Outline"));
        fillColor.visibleWhen(() -> !style.is("Outline") && !sameFill.on());
        trialColor.visibleWhen(trial::on);
        beamHeight.visibleWhen(beam::on);
        beamColor.visibleWhen(beam::on);
        tracerSame.visibleWhen(tracers::on);
        tracerColor.visibleWhen(() -> tracers.on() && !tracerSame.on());
        Layers.onRelease(Layers.Layer.WORLD, this::releaseWorld);
    }

    // WORLD layer: drop the chunk cache, announced spawners and the off-heap target buffer.
    private void releaseWorld() { scanner.clear(); announced.clear(); set.release(); }

    @Override public void onEnable() { tickCounter = 0; releaseWorld(); }
    @Override public void onDisable() { releaseWorld(); }

    @Override public void onTick() {
        if (mc.level == null || mc.player == null) { set.clear(); return; }
        if (tickCounter++ % 10 != 0) return;
        int radius = (int) Math.ceil(range.dbl() / 16.0) + 1;
        List<Target> all = scanner.collect(mc.level, mc.player.blockPosition().getX() >> 4, mc.player.blockPosition().getZ() >> 4, radius);
        if (notify.on()) {
            Vec3 pp = mc.player.position();
            double r2 = range.dbl() * range.dbl();
            for (Target t : all) {
                if (t.trial && !trial.on()) continue;
                double dx = t.cx - pp.x, dy = t.cy - pp.y, dz = t.cz - pp.z;
                if (dx * dx + dy * dy + dz * dz > r2) continue;
                if (announced.add(t.pos)) {
                    mc.player.sendSystemMessage(Component.literal("§b[Los Pitufos] §f" + (t.trial ? "Trial spawner" : "Spawner")
                        + " found at §a" + t.pos.getX() + " " + t.pos.getY() + " " + t.pos.getZ()));
                }
            }
        }
        set.clear();
        // one tracer per chunk: further spawners there use types 2 and 3, which have none
        Set<Long> traced = new HashSet<>();
        for (Target t : all) {
            int type = t.trial ? 1 : 0;
            long key = (((long) (t.pos.getX() >> 4)) << 33) | ((t.pos.getZ() >> 4 & 0xFFFFFFFFL) << 1) | type;
            set.add(t.box, traced.add(key) ? type : type + 2, 0);
        }
        // types 2 and 3: same colours, no tracer
        if (ghosts.on()) PaletteGhosts.forEach(mc.level, mc.player.blockPosition().getX() >> 4, mc.player.blockPosition().getZ() >> 4, radius, (chunk, section) -> {
            if (section.blocks().contains(Blocks.SPAWNER)) set.add(section.box(), 2, 0);
            if (section.blocks().contains(Blocks.TRIAL_SPAWNER)) set.add(section.box(), 3, 0);
        });
    }

    private List<Target> scanChunk(LevelChunk wc) {
        List<Target> out = new ArrayList<>();
        for (BlockEntity be : wc.getBlockEntities().values()) {
            boolean isTrial = be instanceof TrialSpawnerBlockEntity;
            if (!(be instanceof SpawnerBlockEntity) && !isTrial) continue;
            BlockPos p = be.getBlockPos().immutable();
            out.add(new Target(p, new AABB(p), isTrial, p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5));
        }
        return out;
    }

    @Override public void onRender3d(LevelRenderContext ctx) {
        if (set.size() == 0 || mc.player == null) return;
        for (int type = 0; type < 2; type++) {
            int outline = type == 1 ? trialColor.argb() : outlineColor.argb();
            int fill = Colors.mulAlpha(sameFill.on() ? outline : fillColor.argb(), fillAlpha.flt());
            int i = type * 4;
            palette[i] = outline;
            palette[i + 1] = fill;
            palette[i + 2] = tracerSame.on() ? outline : tracerColor.argb();
            palette[i + 3] = type == 1 && !trial.on() ? 0 : TargetRenderer.ENABLED;
            System.arraycopy(palette, i, palette, i + 8, 4);
            palette[i + 10] = 0;
        }
        rs.outline = !style.is("Fill");
        rs.fill = !style.is("Outline");
        rs.tracer = tracers.on();
        rs.beam = beam.on();
        rs.beamHeight = beamHeight.dbl();
        rs.beamColor = beamColor.argb();
        rs.fade = fade.on();
        rs.walls = walls.on();
        rs.lineWidth = lineWidth.flt();
        rs.range = range.dbl();
        TargetRenderer.draw(ctx, set, palette, rs);
    }
}
