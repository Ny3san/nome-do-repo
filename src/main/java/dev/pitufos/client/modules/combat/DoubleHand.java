package dev.pitufos.client.modules.combat;

import dev.pitufos.client.module.Category;
import dev.pitufos.client.module.Module;
import dev.pitufos.client.setting.BoolSetting;
import dev.pitufos.client.setting.NumberSetting;
import dev.pitufos.client.setting.RangeSetting;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/**
 * Holds a totem in the main hand while something next to the player would kill, so the one in the offhand is not the
 * last. Runs before the modules that click, which may take the slot for their own click.
 */
public class DoubleHand extends Module {
    /** Blocks from the feet that are searched for anchors and crystal bases. */
    private static final int SCAN = 5;
    private static final double ENEMY_RANGE = 10;
    /** How far a hit reaches, with room for what the client does not know yet, and how many ticks ahead enemies are followed. */
    private static final double REACH = 3.5;
    private static final int AHEAD = 4;

    private final BoolSetting crystals = add(new BoolSetting("Crystals", true).desc("A crystal near you that would kill."));
    private final BoolSetting predict = add(new BoolSetting("Predict Crystals", true)
        .desc("Also a free obsidian or bedrock block, while an enemy near it has a crystal in hand."));
    private final BoolSetting anchors = add(new BoolSetting("Anchors", true).desc("A charged respawn anchor near you that would kill."));
    private final BoolSetting maces = add(new BoolSetting("Maces", true)
        .desc("An enemy falling on you whose mace hit would kill. Any fall over 1.5 blocks counts, since they can swap to the mace last."));
    private final BoolSetting hits = add(new BoolSetting("Hits", true)
        .desc("A critical hit of an enemy in reach that would kill, while your offhand has no totem."));
    final NumberSetting margin = add(new NumberSetting("Health Margin", 2, 0, 20, 0.5).suffix(" HP")
        .desc("Counts something as deadly when it would leave you with this much health or less."));
    private final RangeSetting reswapDelay = add(CombatRules.ms("Reswap Delay", 0, 2000)
        .desc("Random time before the totem comes back after you pick another slot."));
    private final BoolSetting pause = add(new BoolSetting("Pause On Right Click", true)
        .desc("Leaves your slot alone while you hold right click."));
    private final BoolSetting swapBack = add(new BoolSetting("Swap Back", true).desc("Returns to the previous slot once the danger is over."));

    private final SlotSwap swap = new SlotSwap();
    private int tick, swapAt;

    public DoubleHand() { this("DoubleHand", "Holds a totem in your main hand too while an explosion or hit near you would kill."); }

    DoubleHand(String name, String description) { super(name, description, Category.COMBAT, "Crystal"); }

    @Override
    public void onDisable() { putBack(mc.player); }

    private void putBack(LocalPlayer p) {
        if (p != null && swapBack.on()) swap.back(p); else swap.forget();
    }

    @Override
    public void onPreTick() {
        LocalPlayer p = mc.player;
        tick++;
        if (!AnchorMacro.canAct(p) || pause.on() && mc.options.keyUse.isDown()) return;
        boolean danger = danger(p);
        int slot = totem(p, danger);
        if (slot == AnchorMacro.NO_SLOT || !danger) {
            putBack(p);
            return;
        }
        if (swap.stolen(p)) {
            swap.forget();
            swapAt = tick + CombatRules.ticks(reswapDelay);
        }
        if (tick >= swapAt) swap.to(p, slot);
    }

    /** Hotbar slot of the totem to hold, or NO_SLOT. Asked every tick, also without danger. */
    int totem(LocalPlayer p, boolean danger) { return AnchorMacro.findInHotbar(p, Items.TOTEM_OF_UNDYING); }

    boolean danger(LocalPlayer p) { return explosion(p) || hit(p); }

    private boolean hit(LocalPlayer p) {
        boolean open = hits.on() && !p.getOffhandItem().is(Items.TOTEM_OF_UNDYING);
        if (!open && !maces.on()) return false;
        double enough = p.getHealth() + p.getAbsorptionAmount() - margin.dbl();
        for (Player other : mc.level.players()) {
            if (!CombatRules.enemy(p, other)) continue;
            ItemStack held = other.getMainHandItem();
            double fallen = Track.fallen(other);
            boolean falling = maces.on() && fallen > 0;
            if (!falling && !open) continue;
            var way = Track.of(other);
            for (int tick = 0; tick <= AHEAD; tick++) {
                Vec3 moved = way.apply(tick);
                if (p.getBoundingBox().distanceToSqr(other.getEyePosition().add(moved)) > REACH * REACH) continue;
                double fall = fallen - moved.y;
                if (falling && fall > AutoMace.SMASH_FALL && CombatRules.hitDamage(p, other, held.is(Items.MACE) ? held : new ItemStack(Items.MACE), fall) >= enough
                    || open && CombatRules.hitDamage(p, other, held, 0) >= enough) return true;
            }
        }
        return false;
    }

    private boolean explosion(LocalPlayer p) {
        if (crystals.on()) for (EndCrystal crystal : mc.level.getEntitiesOfClass(EndCrystal.class, p.getBoundingBox().inflate(CombatRules.CRYSTAL_BLAST)))
            if (crystal.isAlive() && CombatRules.lethal(p, crystal.position(), margin.dbl())) return true;
        Player placer = crystals.on() && predict.on() ? placer(p) : null;
        if (placer == null && !anchors.on()) return false;
        BlockPos feet = p.blockPosition();
        for (BlockPos pos : BlockPos.betweenClosed(feet.offset(-SCAN, -SCAN, -SCAN), feet.offset(SCAN, SCAN, SCAN))) {
            if (anchors.on() && AnchorMacro.chargeAt(pos) > 0 && SafeAnchor.lethal(p, pos, margin.dbl())) return true;
            if (placer != null && AutoHitCrystal.holdsCrystals(pos) && mc.level.isEmptyBlock(pos.above())
                    && placer.getEyePosition().distanceTo(Vec3.atCenterOf(pos)) <= p.blockInteractionRange() + 1
                    && CombatRules.lethal(p, Vec3.atBottomCenterOf(pos.above()), margin.dbl())) return true;
        }
        return false;
    }

    /** The closest enemy, if they hold a crystal. */
    private static Player placer(LocalPlayer p) {
        Player enemy = CombatRules.closest(p, ENEMY_RANGE);
        return enemy != null && (enemy.getMainHandItem().is(Items.END_CRYSTAL) || enemy.getOffhandItem().is(Items.END_CRYSTAL)) ? enemy : null;
    }
}
