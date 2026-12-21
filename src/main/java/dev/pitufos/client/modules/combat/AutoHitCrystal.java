package dev.pitufos.client.modules.combat;

import dev.pitufos.client.module.Category;
import dev.pitufos.client.module.Module;
import dev.pitufos.client.setting.*;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

import java.util.concurrent.ThreadLocalRandom;

/**
 * Full hit-crystal cycle: place obsidian → place crystal → break crystal.
 * Visible slot switching, staggered timing, rotation spoofing, raycast checks.
 */
public final class AutoHitCrystal extends Module {

    // --- General ---
    private final HeaderSetting hGeneral = add(new HeaderSetting("General"));
    private final ModeSetting mode = add(new ModeSetting("Mode", "Hold", "Single", "Hold")
            .desc("Single = one cycle per press; Hold = continuous while held."));
    private final NumberSetting range = add(new NumberSetting("Range", 5.0, 2.0, 6.0, 0.5).suffix(" blocks"));
    private final NumberSetting baseDelay = add(new NumberSetting("Base Delay", 2, 1, 10, 1).suffix(" ticks")
            .desc("Minimum ticks between each step of the cycle."));

    // --- Anti-Detect ---
    private final HeaderSetting hAnti = add(new HeaderSetting("Anti-Detect"));
    private final ModeSetting rotationMode = add(new ModeSetting("Rotation", "GrimAC", "Off", "CC", "GrimAC", "Matrix")
            .desc("How rotations are spoofed to the server."));
    private final NumberSetting yawSteps = add(new NumberSetting("Yaw Steps", 3, 1, 6, 1).suffix(" ticks")
            .desc("Ticks to interpolate yaw toward the target."));
    private final NumberSetting timingJitter = add(new NumberSetting("Timing Jitter", 1, 0, 3, 1).suffix("± ticks")
            .desc("Random variation added to each step delay."));

    // --- Safety ---
    private final HeaderSetting hSafety = add(new HeaderSetting("Safety"));
    private final NumberSetting maxSelfDmg = add(new NumberSetting("Max Self Damage", 8.0, 0.0, 20.0, 0.5)
            .desc("Abort if estimated self damage exceeds this."));
    private final BoolSetting raycastCheck = add(new BoolSetting("Raycast Check", true)
            .desc("Verify line-of-sight before placing / attacking."));

    // cycle state
    private enum Phase { IDLE, ROTATE_OBS, PLACE_OBS, SWITCH_CRYSTAL, PLACE_CRYSTAL, ATTACK_CRYSTAL, RESTORE_SLOT }
    private Phase phase = Phase.IDLE;
    private int ticksWaiting;
    private int stepDelay;
    private int originalSlot = -1;
    private BlockPos obsTarget;
    private Player target;
    private float targetYaw, targetPitch;
    private float currentYaw, currentPitch;
    private int rotationTicks;
    private boolean cycleUsed;

    public AutoHitCrystal() {
        super("AutoHitCrystal", "Place obsidian, place crystal, break crystal — full cycle.", Category.COMBAT, "Crystal");
        yawSteps.visibleWhen(() -> !rotationMode.is("Off"));
    }

    @Override public void onEnable() { resetCycle(); }
    @Override public void onDisable() { resetCycle(); }

    private void resetCycle() {
        phase = Phase.IDLE;
        ticksWaiting = 0;
        originalSlot = -1;
        obsTarget = null;
        target = null;
        cycleUsed = false;
    }

    @Override
    public void onTick() {
        LocalPlayer p = mc.player;
        if (p == null || mc.level == null || mc.gameMode == null || !p.isAlive()) {
            resetCycle();
            return;
        }

        if (phase == Phase.IDLE) {
            if (mode.is("Single") && cycleUsed) return;
            target = findTarget(p);
            if (target == null) return;
            obsTarget = findObsidianSpot(p, target);
            if (obsTarget == null) return;
            if (estimateSelfDamage(p, obsTarget) > maxSelfDmg.dbl()) return;
            originalSlot = p.getInventory().getSelectedSlot();
            phase = Phase.ROTATE_OBS;
            rotationTicks = 0;
            computeRotation(p, Vec3.atCenterOf(obsTarget));
            stepDelay = jitteredDelay();
            ticksWaiting = 0;
        }

        switch (phase) {
            case ROTATE_OBS -> tickRotation(p, Phase.PLACE_OBS);
            case PLACE_OBS -> tickPlaceObsidian(p);
            case SWITCH_CRYSTAL -> tickSwitchCrystal(p);
            case PLACE_CRYSTAL -> tickPlaceCrystal(p);
            case ATTACK_CRYSTAL -> tickAttackCrystal(p);
            case RESTORE_SLOT -> tickRestoreSlot(p);
            default -> {}
        }
    }

    // --- Phase handlers ---

    private void tickRotation(LocalPlayer p, Phase next) {
        if (rotationMode.is("Off")) { phase = next; return; }
        rotationTicks++;
        int steps = yawSteps.intValue();
        float frac = Math.min(1f, (float) rotationTicks / steps);
        currentYaw = lerpAngle(p.getYRot(), targetYaw, frac);
        currentPitch = lerp(p.getXRot(), targetPitch, frac);
        sendRotation(p, currentYaw, currentPitch);
        if (rotationTicks >= steps) { phase = next; ticksWaiting = 0; stepDelay = jitteredDelay(); }
    }

    private void tickPlaceObsidian(LocalPlayer p) {
        if (ticksWaiting++ < stepDelay) return;
        int obsSlot = findHotbarItem(p, Items.OBSIDIAN);
        if (obsSlot == -1) { resetCycle(); return; }
        switchSlotVisibly(p, obsSlot);
        if (raycastCheck.on() && !canSee(p, Vec3.atCenterOf(obsTarget))) { resetCycle(); return; }
        placeBlock(p, obsTarget);
        phase = Phase.SWITCH_CRYSTAL;
        ticksWaiting = 0;
        stepDelay = jitteredDelay();
    }

    private void tickSwitchCrystal(LocalPlayer p) {
        if (ticksWaiting++ < stepDelay) return;
        int crystalSlot = findHotbarItem(p, Items.END_CRYSTAL);
        if (crystalSlot == -1) { resetCycle(); return; }
        switchSlotVisibly(p, crystalSlot);
        phase = Phase.PLACE_CRYSTAL;
        ticksWaiting = 0;
        stepDelay = jitteredDelay();
        rotationTicks = 0;
        computeRotation(p, Vec3.atCenterOf(obsTarget).add(0, 1, 0));
    }

    private void tickPlaceCrystal(LocalPlayer p) {
        if (!rotationMode.is("Off")) {
            rotationTicks++;
            float frac = Math.min(1f, (float) rotationTicks / yawSteps.intValue());
            currentYaw = lerpAngle(p.getYRot(), targetYaw, frac);
            currentPitch = lerp(p.getXRot(), targetPitch, frac);
            sendRotation(p, currentYaw, currentPitch);
            if (rotationTicks < yawSteps.intValue()) return;
        }
        if (ticksWaiting++ < stepDelay) return;
        if (raycastCheck.on() && !canSee(p, Vec3.atCenterOf(obsTarget).add(0, 1, 0))) { resetCycle(); return; }
        placeCrystalOn(p, obsTarget);
        phase = Phase.ATTACK_CRYSTAL;
        ticksWaiting = 0;
        stepDelay = jitteredDelay();
        rotationTicks = 0;
        computeRotation(p, Vec3.atCenterOf(obsTarget).add(0, 1, 0));
    }

    private void tickAttackCrystal(LocalPlayer p) {
        if (!rotationMode.is("Off")) {
            rotationTicks++;
            float frac = Math.min(1f, (float) rotationTicks / yawSteps.intValue());
            currentYaw = lerpAngle(p.getYRot(), targetYaw, frac);
            currentPitch = lerp(p.getXRot(), targetPitch, frac);
            sendRotation(p, currentYaw, currentPitch);
            if (rotationTicks < yawSteps.intValue()) return;
        }
        if (ticksWaiting++ < stepDelay) return;
        EndCrystal crystal = findCrystalNear(obsTarget);
        if (crystal == null) { resetCycle(); return; }
        if (raycastCheck.on() && !canSee(p, crystal.position())) { resetCycle(); return; }
        mc.gameMode.attack(p, crystal);
        p.swing(InteractionHand.MAIN_HAND);
        phase = Phase.RESTORE_SLOT;
        ticksWaiting = 0;
        stepDelay = jitteredDelay();
    }

    private void tickRestoreSlot(LocalPlayer p) {
        if (ticksWaiting++ < stepDelay) return;
        if (originalSlot >= 0 && originalSlot < 9) switchSlotVisibly(p, originalSlot);
        cycleUsed = true;
        resetCycle();
        if (mode.is("Hold")) cycleUsed = false;
    }

    // --- Target selection ---

    private Player findTarget(LocalPlayer self) {
        double r2 = range.dbl() * range.dbl();
        Player best = null;
        double bestDist = Double.MAX_VALUE;
        for (Player other : mc.level.players()) {
            if (other == self || !other.isAlive() || other.isSpectator() || other.isCreative()) continue;
            if (self.isAlliedTo(other)) continue;
            double d = self.distanceToSqr(other);
            if (d <= r2 && d < bestDist) { best = other; bestDist = d; }
        }
        return best;
    }

    // --- Obsidian placement search ---

    private BlockPos findObsidianSpot(LocalPlayer p, Player target) {
        BlockPos targetFeet = target.blockPosition();
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                for (int dy = -1; dy <= 0; dy++) {
                    BlockPos pos = targetFeet.offset(dx, dy, dz);
                    if (!canPlaceObsidian(pos)) continue;
                    if (!hasSolidNeighbor(pos)) continue;
                    if (p.distanceToSqr(Vec3.atCenterOf(pos)) > range.dbl() * range.dbl()) continue;
                    if (raycastCheck.on() && !canSee(p, Vec3.atCenterOf(pos))) continue;
                    double dist = target.distanceToSqr(Vec3.atCenterOf(pos));
                    if (dist < bestDist) { best = pos; bestDist = dist; }
                }
            }
        }
        return best;
    }

    private boolean canPlaceObsidian(BlockPos pos) {
        if (!mc.level.getBlockState(pos).isAir()) return false;
        // crystal needs 2 blocks of air above the obsidian
        if (!mc.level.getBlockState(pos.above()).isAir()) return false;
        if (!mc.level.getBlockState(pos.above(2)).isAir()) return false;
        // no entities in the crystal spawn box
        AABB box = new AABB(pos.above());
        return mc.level.getEntities((Entity) null, box, e -> !(e instanceof LocalPlayer)).isEmpty();
    }

    private boolean hasSolidNeighbor(BlockPos pos) {
        for (Direction d : Direction.values()) {
            if (!mc.level.getBlockState(pos.relative(d)).isAir()) return true;
        }
        return false;
    }

    // --- Crystal finder ---

    private EndCrystal findCrystalNear(BlockPos obsPos) {
        AABB search = new AABB(obsPos.above()).inflate(1);
        for (Entity e : mc.level.getEntities((Entity) null, search, e -> e instanceof EndCrystal && e.isAlive())) {
            return (EndCrystal) e;
        }
        return null;
    }

    // --- Interaction helpers ---

    private void placeBlock(LocalPlayer p, BlockPos pos) {
        // find a solid neighbor to click against
        for (Direction d : Direction.values()) {
            BlockPos neighbor = pos.relative(d);
            if (mc.level.getBlockState(neighbor).isAir()) continue;
            // click the face of the neighbor that faces the target pos
            Direction clickFace = d.getOpposite();
            Vec3 hitVec = Vec3.atCenterOf(neighbor).add(
                    clickFace.getStepX() * 0.5,
                    clickFace.getStepY() * 0.5,
                    clickFace.getStepZ() * 0.5);
            BlockHitResult hit = new BlockHitResult(hitVec, clickFace, neighbor, false);
            mc.gameMode.useItemOn(p, InteractionHand.MAIN_HAND, hit);
            return;
        }
    }

    private void placeCrystalOn(LocalPlayer p, BlockPos obsPos) {
        // crystal is placed by right-clicking the TOP face of the obsidian block
        Vec3 hitVec = Vec3.atBottomCenterOf(obsPos.above());
        BlockHitResult hit = new BlockHitResult(hitVec, Direction.UP, obsPos, false);
        mc.gameMode.useItemOn(p, InteractionHand.MAIN_HAND, hit);
    }

    private void switchSlotVisibly(LocalPlayer p, int slot) {
        p.getInventory().setSelectedSlot(slot);
        p.connection.send(new ServerboundSetCarriedItemPacket(slot));
    }

    private int findHotbarItem(LocalPlayer p, net.minecraft.world.item.Item item) {
        for (int i = 0; i < 9; i++) if (p.getInventory().getItem(i).is(item)) return i;
        return -1;
    }

    // --- Rotation spoofing ---

    private void computeRotation(LocalPlayer p, Vec3 target) {
        Vec3 eyes = p.getEyePosition();
        double dx = target.x - eyes.x;
        double dy = target.y - eyes.y;
        double dz = target.z - eyes.z;
        double horiz = Math.sqrt(dx * dx + dz * dz);
        targetYaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        targetPitch = (float) Math.toDegrees(-Math.atan2(dy, horiz));
    }

    private void sendRotation(LocalPlayer p, float yaw, float pitch) {
        switch (rotationMode.get()) {
            case "CC" -> p.connection.send(new ServerboundMovePlayerPacket.Rot(yaw, pitch, p.onGround(), p.horizontalCollision));
            case "GrimAC" -> {
                p.connection.send(new ServerboundMovePlayerPacket.PosRot(
                        p.getX(), p.getY(), p.getZ(), yaw, pitch, p.onGround(), p.horizontalCollision));
            }
            case "Matrix" -> {
                p.connection.send(new ServerboundMovePlayerPacket.PosRot(
                        p.getX(), p.getY(), p.getZ(), yaw, pitch, p.onGround(), p.horizontalCollision));
            }
        }
    }

    // --- Raycast / LOS ---

    private boolean canSee(LocalPlayer p, Vec3 target) {
        Vec3 eyes = p.getEyePosition();
        ClipContext ctx = new ClipContext(eyes, target, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p);
        BlockHitResult hit = mc.level.clip(ctx);
        return hit.getType() == HitResult.Type.MISS
                || hit.getBlockPos().equals(BlockPos.containing(target));
    }

    // --- Damage estimation ---

    private double estimateSelfDamage(LocalPlayer p, BlockPos obsPos) {
        Vec3 crystalPos = Vec3.atCenterOf(obsPos.above());
        double dist = p.position().distanceTo(crystalPos);
        if (dist > 12) return 0;
        double exposure = getExposure(crystalPos, p);
        double impact = (1.0 - dist / 12.0) * exposure;
        double rawDmg = (impact * impact + impact) * 7 * 6 + 1;
        // rough armor reduction
        double armor = p.getArmorValue();
        double toughness = 0; // simplified
        double dmgAfterArmor = rawDmg * (1 - Math.min(20, Math.max(armor / 5.0, armor - rawDmg / (2.0 + toughness / 4.0))) / 25.0);
        return dmgAfterArmor;
    }

    private double getExposure(Vec3 source, Entity entity) {
        AABB box = entity.getBoundingBox();
        double xStep = 1.0 / (2 * 3 + 1);
        double yStep = 1.0 / (2 * 3 + 1);
        double zStep = 1.0 / (2 * 3 + 1);
        int total = 0, hit = 0;
        for (double x = 0; x <= 1; x += xStep) {
            for (double y = 0; y <= 1; y += yStep) {
                for (double z = 0; z <= 1; z += zStep) {
                    Vec3 point = new Vec3(
                            box.minX + (box.maxX - box.minX) * x,
                            box.minY + (box.maxY - box.minY) * y,
                            box.minZ + (box.maxZ - box.minZ) * z);
                    total++;
                    ClipContext ctx = new ClipContext(point, source, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty());
                    if (mc.level.clip(ctx).getType() == HitResult.Type.MISS) hit++;
                }
            }
        }
        return total == 0 ? 0 : (double) hit / total;
    }

    // --- Timing ---

    private int jitteredDelay() {
        int jitter = timingJitter.intValue();
        int base = baseDelay.intValue();
        return base + (jitter > 0 ? ThreadLocalRandom.current().nextInt(-jitter, jitter + 1) : 0);
    }

    // --- Math ---

    private static float lerpAngle(float from, float to, float frac) {
        float diff = ((to - from) % 360 + 540) % 360 - 180;
        return from + diff * frac;
    }

    private static float lerp(float a, float b, float t) { return a + (b - a) * t; }
}
