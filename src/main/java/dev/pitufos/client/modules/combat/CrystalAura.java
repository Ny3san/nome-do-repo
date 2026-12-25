package dev.pitufos.client.modules.combat;

import dev.pitufos.client.config.Friends;
import dev.pitufos.client.module.Category;
import dev.pitufos.client.module.Module;
import dev.pitufos.client.rotation.Rotations;
import dev.pitufos.client.setting.BoolSetting;
import dev.pitufos.client.setting.NumberSetting;
import dev.pitufos.client.setting.RangeSetting;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ServerExplosion;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Breaks and places crystals around the closest enemy, always the one that hurts them most within the limits for the player.
 * One click per tick, on what the silent crosshair really points at.
 */
public final class CrystalAura extends Module {
    /** Twice the crystal's explosion power: the blast reaches this far. */
    private static final double BLAST = 12;
    /** Longest wait for the server to remove a crystal that was hit, and for the next click before the slot goes back. */
    private static final int STALL_TICKS = 20, IDLE_TICKS = 10;

    private final NumberSetting range = add(new NumberSetting("Target Range", 8, 2, 12, 0.5).suffix(" blocks")
        .desc("Farthest enemy to use crystals on."));
    private final NumberSetting fov = add(new NumberSetting("FOV", 180, 5, 180, 5).suffix("°")
        .desc("Farthest turn from your crosshair to a crystal or its block."));
    private final NumberSetting minDamage = add(new NumberSetting("Min Damage", 6, 0, 30, 0.5).suffix(" HP")
        .desc("Least damage a crystal must do to the enemy, after armor."));
    private final NumberSetting maxSelf = add(new NumberSetting("Max Self Damage", 8, 0, 30, 0.5).suffix(" HP")
        .desc("Most damage a crystal may do to you, after armor."));
    private final BoolSetting antiSuicide = add(new BoolSetting("Anti Suicide", true)
        .desc("Never uses a crystal that would kill you."));
    private final BoolSetting place = add(new BoolSetting("Place", true).desc("Places crystals on obsidian and bedrock. Off: only breaks them."));
    private final RangeSetting placeDelay = add(CombatRules.ms("Place Delay", 0, 500).desc("Random wait before the next crystal."));
    private final RangeSetting breakDelay = add(CombatRules.ms("Break Delay", 0, 500).desc("Random wait before the next hit on a crystal."));
    private final BoolSetting onlyVulnerable = add(new BoolSetting("Only Vulnerable", false)
        .desc("Waits with the hit while the enemy still takes no damage from the last one. Uses fewer crystals."));
    private final BoolSetting swapBack = add(new BoolSetting("Swap Back", true).desc("Returns to the previous slot afterwards."));

    private final SlotSwap swap = new SlotSwap();
    private int tick, placeAt, breakAt, clickedAt, hitAt, hitId = -1;
    private boolean aimed;

    public CrystalAura() {
        super("CrystalAura", "Places and breaks crystals near an enemy. Your camera stays still.", Category.COMBAT, "Crystal");
        placeDelay.visibleWhen(place::on);
        swapBack.visibleWhen(place::on);
        addBindMode();
    }

    @Override
    public void onDisable() {
        putBack(mc.player);
        stopAiming();
        hitId = -1;
    }

    @Override
    public void onPreTick() {
        LocalPlayer p = mc.player;
        tick++;
        Player target = AnchorMacro.canAct(p) ? closest(p) : null;
        if (target == null) {
            stopAiming();
            putBack(p);
            return;
        }
        if (swap.stolen(p)) swap.forget();
        if (tick - clickedAt > IDLE_TICKS) putBack(p);

        EndCrystal crystal = bestCrystal(p, target);
        if (crystal != null) {
            aimed = true;
            Rotations.silent(p, crystal.getBoundingBox().getCenter());
            CombatRules.pick();
            if (tick < breakAt || !(mc.hitResult instanceof EntityHitResult hit) || hit.getEntity() != crystal) return;
            if (onlyVulnerable.on() && !CombatRules.vulnerable(p, target)) return;
            while (mc.options.keyAttack.consumeClick()) {} // one hit per tick
            mc.gameMode.attack(p, crystal);
            p.swing(InteractionHand.MAIN_HAND);
            hitId = crystal.getId();
            clickedAt = hitAt = tick;
            breakAt = tick + 1 + CombatRules.ticks(breakDelay);
            return;
        }
        int slot = AnchorMacro.findInHotbar(p, Items.END_CRYSTAL);
        if (!place.on() || slot == AnchorMacro.NO_SLOT || tick < placeAt) return;
        BlockPos base = bestBase(p, target);
        if (base == null) {
            stopAiming();
            return;
        }
        aimed = true;
        if (!CombatRules.click(p, swap, slot, CombatRules.clearPoint(p, base, 0.49, hit -> hit.getBlockPos().equals(base)),
            hit -> hit.getBlockPos().equals(base))) return;
        clickedAt = tick;
        placeAt = tick + 1 + CombatRules.ticks(placeDelay);
    }

    private void putBack(LocalPlayer p) {
        if (p != null && swapBack.on()) swap.back(p); else swap.forget();
    }

    private void stopAiming() {
        if (aimed) Rotations.clear();
        aimed = false;
    }

    private Player closest(LocalPlayer p) {
        Player best = null;
        double least = range.dbl() * range.dbl();
        for (Player other : mc.level.players()) {
            double distance = other.distanceToSqr(p);
            if (distance > least || other.isCreative() || !CombatRules.enemy(p, other)) continue;
            least = distance;
            best = other;
        }
        return best;
    }

    private EndCrystal bestCrystal(LocalPlayer p, Player target) {
        EndCrystal best = null;
        double most = 0;
        for (EndCrystal crystal : mc.level.getEntitiesOfClass(EndCrystal.class, p.getBoundingBox().inflate(p.entityInteractionRange() + 1))) {
            // The client shows a crystal until the server removes it.
            if (!crystal.isAlive() || crystal.getId() == hitId && tick - hitAt < STALL_TICKS || !reaches(p, crystal.getBoundingBox())
                    || !p.hasLineOfSight(crystal)) continue;
            double damage = worth(p, target, crystal.position(), most);
            if (damage <= most) continue;
            most = damage;
            best = crystal;
        }
        return best;
    }

    /** Obsidian or bedrock for the best crystal that could be hit from here too. */
    private BlockPos bestBase(LocalPlayer p, Player target) {
        BlockPos best = null, feet = p.blockPosition();
        double most = 0;
        int reach = (int) Math.ceil(p.blockInteractionRange()) + 1;
        for (BlockPos pos : BlockPos.betweenClosed(feet.offset(-reach, -reach, -reach), feet.offset(reach, reach, reach))) {
            if (!AutoHitCrystal.holdsCrystals(pos)) continue;
            BlockPos above = pos.above();
            Vec3 at = Vec3.atBottomCenterOf(above);
            if (!mc.level.isEmptyBlock(above) || !reaches(p, new AABB(at, at).inflate(1, 0, 1).expandTowards(0, 2, 0))
                    || !mc.level.getEntities(null, new AABB(above).expandTowards(0, 1, 0)).isEmpty()) continue; // vanilla's own check
            double damage = worth(p, target, at, most);
            if (damage <= most) continue;
            BlockPos base = pos.immutable();
            if (CombatRules.clearPoint(p, base, 0.49, hit -> hit.getBlockPos().equals(base)) == null) continue;
            most = damage;
            best = base;
        }
        return best;
    }

    private boolean reaches(LocalPlayer p, AABB crystal) {
        double reach = p.entityInteractionRange();
        return crystal.distanceToSqr(p.getEyePosition()) < reach * reach && CombatRules.angle(p, crystal.getCenter()) <= fov.dbl();
    }

    /**
     * Damage to {@code target} from a crystal at {@code at}; 0 when it is too little or not above {@code most}, or too much for
     * the player or a friend. Tries the damage in full view first: that costs no ray, and cover only lowers it.
     */
    private double worth(LocalPlayer p, Player target, Vec3 at, double most) {
        double ceiling = damage(target, at, 1);
        if (ceiling < minDamage.dbl() || ceiling <= most) return 0;
        double damage = damage(target, at, ServerExplosion.getSeenPercent(at, target));
        if (damage < minDamage.dbl() || damage <= most || Friends.inBlastRange(mc.level, at, BLAST)) return 0;
        return tooMuch(p, damage(p, at, 1)) && tooMuch(p, damage(p, at, ServerExplosion.getSeenPercent(at, p))) ? 0 : damage;
    }

    private boolean tooMuch(LocalPlayer p, double self) {
        return self > maxSelf.dbl() || antiSuicide.on() && self >= p.getHealth() + p.getAbsorptionAmount();
    }

    /** A crystal at {@code at} would kill {@code p}, who has no totem in the offhand. */
    static boolean deadly(LocalPlayer p, Vec3 at) {
        return !p.getOffhandItem().is(Items.TOTEM_OF_UNDYING)
            && damage(p, at, ServerExplosion.getSeenPercent(at, p)) >= p.getHealth() + p.getAbsorptionAmount();
    }

    private static double damage(Player player, Vec3 at, double exposure) {
        if (player.distanceToSqr(at) > BLAST * BLAST) return 0;
        return SafeAnchor.damage(player, at, BLAST, exposure, mc.level.damageSources().explosion(null, null));
    }
}
