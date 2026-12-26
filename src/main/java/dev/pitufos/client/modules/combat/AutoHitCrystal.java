package dev.pitufos.client.modules.combat;

import dev.pitufos.client.config.Friends;
import dev.pitufos.client.mixin.ClientLevelAccessor;
import dev.pitufos.client.mixin.MinecraftAccessor;
import dev.pitufos.client.module.Category;
import dev.pitufos.client.module.Module;
import dev.pitufos.client.modules.misc.AntiBot;
import dev.pitufos.client.rotation.Rotations;
import dev.pitufos.client.setting.*;
import java.util.function.Predicate;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Places obsidian where the player looks (or uses the obsidian/bedrock already there), places crystals on it and
 * breaks them, then returns to the previous slot. Every action is a single step of {@link #act}, which runs before the
 * movement packet like a vanilla click (later, GrimAC flags Post) and only clicks what the crosshair really points at.
 * One click per tick; the swap back waits for the tick after the last click.
 */
public final class AutoHitCrystal extends Module {
    private static final String HOLD = "Hold", TOGGLE = "Toggle";
    private static final String NONE = "None", SINGLE = "Single Tap", DOUBLE = "Double Tap", INFINITE = "Infinite";
    /** Longest wait for the server or the crosshair before the sequence gives up. */
    private static final int STALL_TICKS = 20;
    /** Players this close to the crystal count for Perfect Timing; dead ones this close to us for Pause On Kill. */
    private static final double NEARBY = 8;
    private static final double BLAST_RANGE = 12;

    private final ModeSetting bindMode = add(new ModeSetting("Bind Mode", HOLD, HOLD, TOGGLE)
        .desc("Hold: runs while the bind is held. Toggle: one press starts, another stops."));
    private final BoolSetting stopInAir = add(new BoolSetting("Stop In Air", false)
        .desc("Pauses while you are airborne."));
    private final BoolSetting swordOnly = add(new BoolSetting("Sword Only", false)
        .desc("Starts only while holding a sword."));
    private final BoolSetting pauseOnKill = add(new BoolSetting("Pause On Kill", false)
        .desc("Pauses while a dead body is nearby."));
    private final RangeSetting delay = add(new RangeSetting("Delay", 0, 0, 0, 200).suffix(" ms")
        .desc("Random wait between actions."));
    private final BoolSetting perfectTiming = add(new BoolSetting("Perfect Timing", false)
        .desc("Breaks the crystal when players near it can take damage again. Slower: about two per second."));
    private final ModeSetting crystals = add(new ModeSetting("Crystal", SINGLE, NONE, SINGLE, DOUBLE, INFINITE)
        .desc("Places one crystal, two, none, or keeps placing."));
    private final RangeSetting crystalDelay = add(new RangeSetting("Crystal Delay", 50, 150, 0, 200).suffix(" ms")
        .desc("Random wait between breaking a crystal and placing the next."));
    private final BoolSetting silentRotations = add(new BoolSetting("Silent Rotations", false)
        .desc("Keeps aiming at the obsidian and the crystal without moving the camera."));

    private final BoolSetting antiSuicide = add(new BoolSetting("Anti Suicide", true)
        .desc("No crystal that would kill you, unless a totem is in your offhand."));

    /** Toggle mode: the last press started a run. */
    private boolean toggled;
    /** This activation already did its job; wait for the next one. */
    private boolean done;

    /** Block under the crystals; null while no sequence runs. */
    private BlockPos base;
    private int crystalsLeft;
    /** A crystal was placed and the server has not shown it yet. */
    private boolean awaitingCrystal;
    /** Block action that placed the awaited crystal, and the last one the server answered. */
    private static int placeSequence, answeredSequence;
    /** Entity id of the last crystal hit; the client keeps showing it until the server removes it. */
    private int hitId;
    private final SlotSwap swap = new SlotSwap();
    private int tickCounter, readyAt, giveUpAt;

    public AutoHitCrystal() {
        super("AutoHitCrystal", "Places obsidian and a crystal where you look and breaks it.", Category.COMBAT, "Crystal");
        crystalDelay.visibleWhen(() -> crystals.is(DOUBLE) || crystals.is(INFINITE));
    }

    /** The server is done with every block action up to {@code sequence}; the crystals they placed were sent before this. */
    public static void blocksAcknowledged(int sequence) { answeredSequence = sequence; }

    /** The bind runs the module instead of turning it off. */
    @Override
    public void onKeybind() {
        setEnabled(true);
        toggled = bindMode.is(TOGGLE) && !toggled;
        done = false;
    }

    @Override
    public void onDisable() {
        stop();
        if (mc.player != null) swap.back(mc.player);
        toggled = done = false;
    }

    @Override
    public void onPreTick() {
        tickCounter++;
        LocalPlayer p = mc.player;
        boolean owned = ownsSlot();
        act(p);
        if (p == null || mc.level == null || !owned && !ownsSlot()) return;
        // A held use button must not place extra blocks or crystals from the slots this module selects.
        while (mc.options.keyUse.consumeClick()) {}
        MinecraftAccessor client = (MinecraftAccessor) mc;
        client.pitufos$rightClickDelay(Math.max(client.pitufos$rightClickDelay(), 2));

        if (base == null || !silentRotations.on()) return;
        EndCrystal crystal = crystalOnBase();
        Rotations.silent(p, crystal != null && crystal.getId() != hitId
            ? crystal.getBoundingBox().getCenter() : Vec3.atCenterOf(base));
    }

    private void act(LocalPlayer p) {
        if (p == null || mc.level == null || mc.gameMode == null) {
            stop();
            swap.forget();
            toggled = false;
            return;
        }
        boolean active = isActive();
        if (!active) {
            stop();
            done = false;
        }
        if (base == null) swap.back(p);
        if (!active || done) return;
        if (base != null && (swap.stolen(p) || friendAtBase(base) || deadlyAtBase(p))) {
            finish();
            return;
        }
        if (mc.gui.screen() != null || !p.isAlive() || p.isSpectator() || p.isUsingItem() || Combo.busy() || stopInAir.on() && !p.onGround()
                || pauseOnKill.on() && playerNear(p.position(), Player::isDeadOrDying)) {
            stop();
            return;
        }

        if (base != null && tickCounter > giveUpAt) {
            end();
        } else if (tickCounter >= readyAt) {
            CombatRules.pick();
            if (base == null) start(p); else step(p);
        }
    }

    private boolean isActive() {
        if (bindMode.is(TOGGLE)) return toggled;
        return bindDown();
    }

    // ---- Sequence ----

    private void start(LocalPlayer p) {
        if (swordOnly.on() && !p.getMainHandItem().is(ItemTags.SWORDS)) return;
        int count = crystals.is(NONE) ? 0 : crystals.is(SINGLE) ? 1 : crystals.is(DOUBLE) ? 2 : Integer.MAX_VALUE;

        if (count > 0 && mc.hitResult instanceof EntityHitResult hit && hit.getEntity() instanceof EndCrystal crystal) {
            begin(crystal.blockPosition().below(), count);
            return;
        }
        if (!(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) return;
        if (count > 0 && findInHotbar(p, Items.END_CRYSTAL) == -1) return;

        if (holdsCrystals(hit.getBlockPos())) {
            if (count > 0 && mc.level.isEmptyBlock(hit.getBlockPos().above())) begin(hit.getBlockPos(), count);
            return;
        }
        int obsidian = findInHotbar(p, Items.OBSIDIAN);
        if (obsidian == -1) return;
        BlockPos pos = CombatRules.spot(p, obsidian, hit);
        if (pos == null || count > 0 && !mc.level.isEmptyBlock(pos.above()) || !begin(pos, count)) return;
        swap.to(p, obsidian);
        if (!CombatRules.use(p, hit)) stop();
        else if (count == 0) giveUpAt = tickCounter; // done: ends next tick
    }

    private boolean friendAtBase(BlockPos pos) {
        return !crystals.is(NONE) && Friends.inBlastRange(mc.level, Vec3.atBottomCenterOf(pos.above()), BLAST_RANGE);
    }

    private boolean deadlyAtBase(LocalPlayer p) {
        return antiSuicide.on() && !crystals.is(NONE) && !p.getOffhandItem().is(Items.TOTEM_OF_UNDYING)
            && CombatRules.lethal(p, Vec3.atBottomCenterOf(base.above()), 0);
    }

    private boolean begin(BlockPos pos, int count) {
        if (friendAtBase(pos)) return false;
        base = pos.immutable();
        crystalsLeft = count;
        awaitingCrystal = false;
        hitId = -1;
        pace(delay);
        return true;
    }

    private void step(LocalPlayer p) {
        EndCrystal crystal = crystalOnBase();
        if (crystal != null) {
            if (crystal.getId() == hitId || !(mc.hitResult instanceof EntityHitResult hit) || hit.getEntity() != crystal) return;
            if (Friends.inBlastRange(mc.level, crystal.position(), BLAST_RANGE)) { finish(); return; }
            if (perfectTiming.on() && playerNear(crystal.position(), o -> !CombatRules.vulnerable(p, o))) return;
            mc.gameMode.attack(p, crystal);
            p.swing(InteractionHand.MAIN_HAND);
            hitId = crystal.getId();
            if (awaitingCrystal) awaitingCrystal = false;
            else crystalsLeft--; // it was already there: it counts as one of ours
            if (crystalsLeft <= 0) end();
            else pace(crystalDelay);
            return;
        }
        if (awaitingCrystal && answeredSequence >= placeSequence) { // refused: on the server someone stands there
            awaitingCrystal = false;
            crystalsLeft++;
        }
        if (awaitingCrystal || !holdsCrystals(base)
                || !(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK
                || !hit.getBlockPos().equals(base)) return;
        int slot = findInHotbar(p, Items.END_CRYSTAL);
        if (slot == -1) {
            finish();
            return;
        }
        swap.to(p, slot);
        boolean placed = CombatRules.use(p, hit);
        readyAt = tickCounter + CombatRules.ticks(delay);
        if (!placed) return;
        awaitingCrystal = true;
        placeSequence = ((ClientLevelAccessor) mc.level).pitufos$predictions().currentSequence();
        answeredSequence = placeSequence - 1; // sequences start over in every world
        crystalsLeft--;
        giveUpAt = tickCounter + STALL_TICKS;
    }

    private void pace(RangeSetting wait) {
        readyAt = tickCounter + CombatRules.ticks(wait);
        giveUpAt = readyAt + STALL_TICKS;
    }

    /** The sequence is over; Infinite looks for the next block, the other modes wait for a new activation. */
    private void end() {
        if (crystals.is(INFINITE)) stop(); else finish();
    }

    private void finish() {
        stop();
        done = true;
        toggled = false;
    }

    /** Ends the sequence; {@link #act} swaps back in the next tick. */
    private void stop() {
        if (base == null) return;
        base = null;
        if (silentRotations.on()) Rotations.clear();
    }

    private boolean ownsSlot() { return base != null || swap.pending(); }

    // ---- World ----

    private EndCrystal crystalOnBase() {
        BlockPos above = base.above();
        for (EndCrystal crystal : mc.level.getEntitiesOfClass(EndCrystal.class, new AABB(above)))
            if (crystal.isAlive() && crystal.blockPosition().equals(above)) return crystal;
        return null;
    }

    static boolean holdsCrystals(BlockPos pos) {
        var state = mc.level.getBlockState(pos);
        return state.is(Blocks.OBSIDIAN) || state.is(Blocks.BEDROCK);
    }

    static boolean playerNear(Vec3 pos, Predicate<Player> test) {
        for (Player other : mc.level.players())
            if (other != mc.player && other.distanceToSqr(pos) <= NEARBY * NEARBY && !Friends.has(other)
                    && test.test(other) && !AntiBot.isBot(other)) return true;
        return false;
    }

    private static int findInHotbar(LocalPlayer p, Item item) {
        for (int i = 0; i < 9; i++) if (p.getInventory().getItem(i).is(item)) return i;
        return -1;
    }
}
