package dev.pitufos.client.modules.visual;

import dev.pitufos.client.memory.Layers;
import dev.pitufos.client.module.Category;
import dev.pitufos.client.module.Module;
import dev.pitufos.client.modules.combat.Ballistics;
import dev.pitufos.client.render.EspDraw;
import dev.pitufos.client.render.Render3D;
import dev.pitufos.client.setting.BoolSetting;
import dev.pitufos.client.setting.ColorSetting;
import dev.pitufos.client.setting.NumberSetting;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Flight path of the projectile in hand. shortcut: no water drag, as in {@link Ballistics}. */
public final class Trajectories extends Module {
    /** How an item flies: {@code tilt} is added to the pitch, {@code arrow} moves before it slows down. */
    private record Shot(double speed, double gravity, double drag, float tilt, boolean arrow, boolean carried, boolean spread) {
        Shot(double speed, double gravity, double drag, float tilt, boolean arrow, boolean carried) { this(speed, gravity, drag, tilt, arrow, carried, false); }
    }

    private static final Shot THROWN = new Shot(1.5, 0.03, 0.99, 0, false, true), POTION = new Shot(0.5, 0.05, 0.99, -20, false, true),
        EXPERIENCE = new Shot(0.7, 0.07, 0.99, -20, false, true), WIND = new Shot(1.5, 0, 1, 0, false, true),
        TRIDENT = new Shot(2.5, 0.05, 0.99, 0, true, true), CROSSBOW = new Shot(3.15, 0.05, 0.99, 0, true, false), MULTISHOT = new Shot(3.15, 0.05, 0.99, 0, true, false, true);
    /** Angle between the arrows of a Multishot crossbow. */
    private static final float SPREAD = 10;
    private static final int MAX_TICKS = 200;
    /** Part of a flight tick over which the line leaves the hand and joins the real path. */
    private static final double HAND = 5;
    private static final double MARGIN = 0.3, MARK = 0.12;

    private final BoolSetting fullDraw = add(new BoolSetting("Full Draw Preview", true)
        .desc("Shows a fully drawn shot while the bow or trident is not drawn yet."));
    private final NumberSetting width = add(new NumberSetting("Line Width", 2, 0.5, 8, 0.5));
    private final ColorSetting color = add(new ColorSetting("Path Color", "#FFFFFF"));
    private final ColorSetting targetColor = add(new ColorSetting("Target Color", "#FF5555").desc("When the shot meets a player or mob."));

    private final BoolSetting pearls = add(new BoolSetting("Pearls In Flight", true)
        .desc("Where thrown pearls land, yours and others'. Servers show them up to about 64 blocks away."));
    private final ColorSetting pearlColor = add(new ColorSetting("Pearl Color", "#C77DFF"));

    /** Paths of the pearls in the air, rebuilt every tick. */
    private final List<List<Vec3>> flights = new ArrayList<>();
    /** The last path and what it was computed for: a still camera costs nothing until the next tick. */
    private List<Vec3> path;
    private Entity hit;
    /** The side arrows of Multishot. */
    private final List<List<Vec3>> sides = new ArrayList<>();
    private Shot lastShot;
    private Vec3 lastEye = Vec3.ZERO, lastLook = Vec3.ZERO;
    private long lastTime;

    public Trajectories() {
        super("Trajectories", "Shows where your arrow, pearl, potion or trident will land.", Category.VISUAL, "World");
        pearlColor.visibleWhen(pearls::on);
        Layers.onRelease(Layers.Layer.WORLD, this::onDisable);
    }

    @Override public void onDisable() {
        path = null;
        hit = null;
        sides.clear();
        flights.clear();
    }

    @Override public void onTick() {
        flights.clear();
        if (!pearls.on() || mc.level == null || mc.player == null) return;
        // Pearls in water are stasis chambers: they bob forever and land nowhere.
        for (Entity e : mc.level.entitiesForRendering()) if (e instanceof ThrownEnderpearl && !e.isInWater())
            flights.add(Ballistics.path(e.position(), e.getDeltaMovement(), THROWN.gravity, THROWN.drag, THROWN.arrow, MAX_TICKS, (from, to) -> {
                var block = block(mc.player, from, to);
                return block.getType() == HitResult.Type.MISS ? null : block.getLocation();
            }));
    }

    private Shot shot(LocalPlayer p, ItemStack stack) {
        boolean drawing = p.isUsingItem() && p.getUseItem() == stack;
        if (stack.is(Items.BOW)) {
            float power = drawing ? BowItem.getPowerForTime(p.getTicksUsingItem()) : fullDraw.on() ? 1 : 0;
            return power < 0.1f ? null : new Shot(power * 3, 0.05, 0.99, 0, true, true);
        }
        if (stack.is(Items.TRIDENT)) return drawing || fullDraw.on() ? TRIDENT : null;
        if (stack.is(Items.CROSSBOW)) {
            var loaded = stack.get(DataComponents.CHARGED_PROJECTILES);
            return loaded == null || loaded.isEmpty() || loaded.contains(Items.FIREWORK_ROCKET) ? null : loaded.items().size() > 1 ? MULTISHOT : CROSSBOW;
        }
        if (stack.is(Items.SNOWBALL) || stack.is(Items.ENDER_PEARL) || stack.is(ItemTags.EGGS)) return THROWN;
        if (stack.is(Items.SPLASH_POTION) || stack.is(Items.LINGERING_POTION)) return POTION;
        if (stack.is(Items.EXPERIENCE_BOTTLE)) return EXPERIENCE;
        return stack.is(Items.WIND_CHARGE) ? WIND : null;
    }

    @Override public void onRender3d(LevelRenderContext ctx) {
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null) return;
        Shot shot = shot(p, p.getMainHandItem());
        if (shot == null) shot = shot(p, p.getOffhandItem());
        if (shot == null && flights.isEmpty()) return;
        var batch = Render3D.begin(ctx, EspDraw.cameraPos(), true);
        for (int f = 0; f < flights.size(); f++) {
            List<Vec3> flight = flights.get(f);
            for (int i = 1; i < flight.size(); i++) {
                Vec3 a = flight.get(i - 1), b = flight.get(i);
                batch.line(a.x, a.y, a.z, b.x, b.y, b.z, pearlColor.argb(), width.flt());
            }
            mark(batch, flight.getLast(), pearlColor.argb());
        }
        if (shot != null) held(batch, p, shot);
        batch.draw();
    }

    private void mark(Render3D.Batch batch, Vec3 end, int paint) {
        batch.outline(end.x - MARK, end.y - MARK, end.z - MARK, end.x + MARK, end.y + MARK, end.z + MARK, paint, width.flt());
    }

    private void held(Render3D.Batch batch, LocalPlayer p, Shot shot) {
        float partial = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        Vec3 eye = p.getEyePosition(partial), look = p.getViewVector(partial);
        long time = mc.level.getGameTime();
        if (path == null || time != lastTime || !shot.equals(lastShot) || !eye.equals(lastEye) || !look.equals(lastLook)) {
            compute(p, shot, eye);
            lastTime = time;
            lastShot = shot;
            lastEye = eye;
            lastLook = look;
        }
        // Seen from the eye the path would be a point: start it at the hand.
        double yaw = Math.toRadians(p.getYRot()), handX = -Math.cos(yaw) * 0.3, handZ = -Math.sin(yaw) * 0.3;
        int paint = hit == null ? color.argb() : targetColor.argb();
        for (int s = 0; s < sides.size(); s++) {
            List<Vec3> side = sides.get(s);
            for (int i = 2; i < side.size(); i++) {
                Vec3 a = side.get(i - 1), b = side.get(i);
                batch.line(a.x, a.y, a.z, b.x, b.y, b.z, color.argb(), width.flt());
            }
            mark(batch, side.getLast(), color.argb());
        }
        for (int i = 1; i < path.size(); i++) {
            Vec3 a = path.get(i - 1), b = path.get(i);
            double from = Math.max(0, 1 - (i - 1) / HAND), to = Math.max(0, 1 - i / HAND);
            if (i == path.size() - 1) to = 0;
            batch.line(a.x + handX * from, a.y - 0.15 * from, a.z + handZ * from, b.x + handX * to, b.y - 0.15 * to, b.z + handZ * to, paint, width.flt());
        }
        if (hit != null) batch.outline(hit.getBoundingBox(), paint, width.flt());
        else mark(batch, path.getLast(), paint);
    }

    private void compute(LocalPlayer p, Shot shot, Vec3 eye) {
        // Projectile.shootFromRotation: the tilt changes the height only.
        Vec3 flat = Vec3.directionFromRotation(p.getXRot(), p.getYRot());
        Vec3 velocity = new Vec3(flat.x, -Math.sin(Math.toRadians(p.getXRot() + shot.tilt)), flat.z).normalize().scale(shot.speed);
        if (shot.carried) velocity = velocity.add(p.getX() - p.xo, p.onGround() ? 0 : p.getY() - p.yo, p.getZ() - p.zo);
        sides.clear();
        if (shot.spread) for (int side = -1; side <= 1; side += 2) {
            // Vanilla turns the side arrows around the player's own up direction, not around the world's.
            Vec3 look = p.getViewVector(1), right = look.cross(p.getUpVector(1));
            double angle = Math.toRadians(SPREAD * side);
            Vec3 way = look.scale(Math.cos(angle)).add(right.scale(Math.sin(angle))).scale(shot.speed);
            sides.add(Ballistics.path(eye.subtract(0, 0.1, 0), way, shot.gravity, shot.drag, shot.arrow, MAX_TICKS, (from, to) -> stop(p, from, to)));
        }
        hit = null; // the middle arrow last: its target gets the box
        path = Ballistics.path(eye.subtract(0, 0.1, 0), velocity, shot.gravity, shot.drag, shot.arrow, MAX_TICKS, (from, to) -> stop(p, from, to));
    }

    private static BlockHitResult block(LocalPlayer p, Vec3 from, Vec3 to) {
        return mc.level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p));
    }

    private Vec3 stop(LocalPlayer p, Vec3 from, Vec3 to) {
        var block = block(p, from, to);
        Vec3 end = block.getType() == HitResult.Type.MISS ? null : block.getLocation();
        double nearest = from.distanceToSqr(end == null ? to : end);
        for (Entity entity : mc.level.getEntities(p, new AABB(from, to).inflate(1), EntitySelector.CAN_BE_PICKED)) {
            Vec3 touch = entity.getBoundingBox().inflate(MARGIN).clip(from, to).orElse(null);
            if (touch == null || from.distanceToSqr(touch) >= nearest) continue;
            nearest = from.distanceToSqr(touch);
            end = touch;
            hit = entity;
        }
        return end;
    }
}
