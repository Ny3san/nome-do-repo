package dev.pitufos.client.modules.combat;

import dev.pitufos.client.memory.Layers;
import dev.pitufos.client.module.Category;
import dev.pitufos.client.module.Module;
import dev.pitufos.client.setting.BoolSetting;
import dev.pitufos.client.setting.RangeSetting;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** Hits a player by itself once the hit is worth it. The subclass picks the player. */
abstract class AutoHit extends Module {
    /** Ticks a player takes no damage after a hit. */
    private static final int IMMUNE = 10;

    private RangeSetting charge, delay;
    /** The charge the next hit waits for, a new one after every hit. */
    private int charged;
    private BoolSetting onlyVulnerable, crits, shieldCheck, weaponOnly, holding;
    /** Counts the ticks of this module. */
    int tick;
    private int hitAt = -1;
    /** The last hit of this module. The client shows it as damage only later, and never right after a broken shield. */
    private Player struck;
    private int struckAt;

    AutoHit(String name, String description) {
        super(name, description, Category.COMBAT, "Sword");
        Layers.onRelease(Layers.Layer.WORLD, () -> struck = null); // a player keeps its whole world in memory
    }

    /** Called last in the constructor, so these rows follow the module's own. */
    final void addHitRules() {
        charge = add(new RangeSetting("Attack Charge", 80, 100, 0, 100).suffix("%")
            .desc("Random attack charge each hit waits for. 0 hits at once but weakly, 100 with full damage. A mace smash never waits."));
        charged = charge.roll();
        delay = add(CombatRules.ms("Delay", 0, 500).desc("Random time between the hit being possible and the hit."));
        onlyVulnerable = add(new BoolSetting("Only Vulnerable", true)
            .desc("Waits while the player still takes no damage from the last hit."));
        crits = add(new BoolSetting("Wait For Crits", false)
            .desc("In a jump, waits until you fall with a charged weapon and lets go of W for a tick: a sprint hit is no crit."));
        shieldCheck = add(new BoolSetting("Shield Check", true).desc("Does not hit a raised shield that faces you. AutoShieldBreaker, if on, breaks it."));
        weaponOnly = add(new BoolSetting("Only With Weapon", true).desc("Only with a sword, axe, mace or trident in hand."));
        holding = add(new BoolSetting("While Holding Attack", false).desc("Only while you hold the attack key."));
    }

    /** The player to hit now, under the crosshair the server knows; null for nobody. Called every tick in which the module may act. */
    abstract Player target(LocalPlayer p);

    /** The module may not act in this tick. */
    void idle() {}

    @Override public void onDisable() {
        hitAt = -1;
        struck = null;
        idle();
    }

    @Override
    public final void onPreTick() {
        LocalPlayer p = mc.player;
        tick++;
        if (!AnchorMacro.canAct(p) || holding.on() && !mc.options.keyAttack.isDown() || !fits(p.getMainHandItem())) {
            hitAt = -1;
            idle();
            return;
        }
        Player target = target(p);
        if (target != null && AutoShieldBreaker.breakFor(p)) {
            hitAt = -1;
            return;
        }
        if (target == null || !worth(p, target)) {
            hitAt = -1;
            return;
        }
        if (hitAt < 0) hitAt = tick + CombatRules.ticks(delay);
        if (tick < hitAt) {
            if (crits.on() && !p.onGround()) KeyTaps.letGo = 1; // a sprint that starts again would cost the crit
            return;
        }
        hitAt = -1;
        struck = target;
        struckAt = tick;
        charged = charge.roll();
        AutoShieldBreaker.hit(p, target);
    }

    /** A spear stabs with a packet of its own, so it never fits. */
    private boolean fits(ItemStack held) {
        return !held.has(DataComponents.PIERCING_WEAPON)
            && (!weaponOnly.on() || held.is(ItemTags.SWORDS) || held.is(ItemTags.AXES) || held.is(Items.MACE) || held.is(Items.TRIDENT));
    }

    private boolean worth(LocalPlayer p, Player target) {
        boolean smash = p.getMainHandItem().is(Items.MACE) && AutoMace.canSmash(p);
        return (smash || p.getAttackStrengthScale(0.5f) * 100 >= Math.clamp(charged, charge.get().low(), charge.get().high()))
            && (!onlyVulnerable.on() || CombatRules.vulnerable(p, target) && !(target == struck && tick - struckAt < IMMUNE))
            && !(shieldCheck.on() && AutoShieldBreaker.shielded(p, target))
            && (!crits.on() || smash || critNow(p)); // last: it lets go of W
    }

    /** Falling, charged and not sprinting, as vanilla wants it. Where no crit is possible the hit does not wait. */
    private static boolean critNow(LocalPlayer p) {
        if (!HitSelect.critOrGround(p)) return false;
        if (p.onGround() || p.isInWater() || p.onClimbable() || p.isPassenger() || p.getAbilities().flying) return true;
        if (p.getAttackStrengthScale(0.5f) <= 0.9f) return false;
        if (!p.isSprinting()) return true;
        KeyTaps.letGo = 1; // ends the sprint in this tick, the hit goes out in the next
        return false;
    }
}
