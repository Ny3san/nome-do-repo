package dev.pitufos.client.modules.combat;

import dev.pitufos.client.PitufosClient;
import dev.pitufos.client.module.Category;
import dev.pitufos.client.module.Module;
import dev.pitufos.client.setting.BoolSetting;
import dev.pitufos.client.setting.RangeSetting;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;

/**
 * A short sequence of swaps and clicks. Only one runs at a time. It ends by itself after its tick limit, and when the
 * player opens a screen, dies, leaves the world or picks another slot; the swap back is never in the tick of a click.
 */
abstract class Combo extends Module {
    private static Combo running;

    /** For the subclass to {@code add}: time from the bind to the action. */
    final RangeSetting delay = CombatRules.ms("Delay", 0, 500);
    private final BoolSetting swapBack = new BoolSetting("Swap Back", true);
    private final RangeSetting swapBackDelay = CombatRules.ms("Swap Back Delay", 0, 500);
    final SlotSwap swap = new SlotSwap();
    /** The bind runs the sequence once instead of switching the module on and off. */
    private final boolean keyed;
    private int tick, ticksLeft;
    /** Ticks when the pressed bind acts and when the slot goes back; -1 when none is due. */
    private int actAt = -1, backAt = -1;

    Combo(String name, String description, String group, boolean keyed) {
        super(name, description, Category.COMBAT, group);
        this.keyed = keyed;
        delay.desc("Random time between the key and the action.");
        swapBack.desc("Returns to the previous slot afterwards.");
        swapBackDelay.desc("Random time before the slot goes back.").visibleWhen(swapBack::on);
    }

    /** Called last in the constructor of modules that swap, so these rows follow the module's own. */
    final void addSwapBack() {
        add(swapBack);
        add(swapBackDelay);
    }

    /** Some sequence is running, or a totem moves to the offhand; the other combat modules wait for it. */
    static boolean busy() { return running != null || OverTotem.refilling(); }

    /** Every tick while nothing runs, or once per press of the bind: {@link #begin} when it is time. */
    abstract void watch(LocalPlayer p);

    /** Every tick of the running sequence, from the one after {@link #begin}. */
    abstract void step(LocalPlayer p);

    /** The sequence is over, for whatever reason. */
    void stopped() {}

    /** The player can go on with the sequence. */
    boolean ready(LocalPlayer p) { return AnchorMacro.playing(p) && !p.isUsingItem(); }

    final void begin(int ticks) {
        running = this;
        ticksLeft = ticks;
        PitufosClient.LOGGER.debug("{}: started", name);
    }

    final void state(String state, int ticks) {
        ticksLeft = ticks;
        PitufosClient.LOGGER.debug("{}: {}", name, state);
    }

    final void end(String reason) {
        if (running != this) return;
        running = null;
        PitufosClient.LOGGER.debug("{}: ended, {}", name, reason);
        stopped();
    }

    /** Tells the player why nothing (more) happens. */
    final void fail(String reason) {
        PitufosClient.LOGGER.debug("{}: failed, {}", name, reason);
        if (mc.player != null) mc.player.sendOverlayMessage(Component.literal(displayName + ": " + reason));
        end(reason);
    }

    @Override
    public void onKeybind() {
        if (!keyed) {
            toggle();
            return;
        }
        setEnabled(true);
        if (actAt < 0) actAt = tick + 1 + CombatRules.ticks(delay);
    }

    @Override
    public void onDisable() {
        end("disabled");
        actAt = -1;
        if (mc.player != null) putBack(mc.player); else swap.forget();
    }

    @Override
    public void onPreTick() {
        LocalPlayer p = mc.player;
        tick++;
        if (!ready(p)) actAt = -1; // no late action after a screen closes
        if (p == null || mc.level == null) {
            end("left the world");
            swap.forget();
        } else if (running == this) {
            if (!ready(p)) end("interrupted");
            else if (swap.stolen(p)) end("another slot was picked");
            else if (ticksLeft-- <= 0) end("timed out");
            else step(p);
        } else if (!busy() && ready(p) && (keyed ? actAt >= 0 && tick >= actAt : !swap.pending())) {
            // A new press goes first; the slot to go back to stays the same.
            actAt = backAt = -1;
            if (swap.stolen(p)) swap.forget();
            watch(p);
        } else returnSlot(p);
    }

    /** Call every tick from the one after the swap: puts the slot back once Swap Back Delay is over. */
    final void returnSlot(LocalPlayer p) {
        if (!swap.pending()) return;
        if (backAt < 0) backAt = tick + CombatRules.ticks(swapBackDelay);
        if (tick >= backAt) putBack(p);
    }

    private void putBack(LocalPlayer p) {
        backAt = -1;
        if (swapBack.on()) swap.back(p); else swap.forget();
    }
}
