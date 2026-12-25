package dev.pitufos.client.modules.combat;

/** Presses back right after a hit, to step out of the opponent's reach. */
public final class STap extends HitTap {
    public STap() { super("STap", "Presses S for a moment after your hits on players.", "Presses S", 100, false); }

    @Override void tap(int ticks) { KeyTaps.back = ticks; }
}
