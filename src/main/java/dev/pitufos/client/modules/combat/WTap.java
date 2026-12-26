package dev.pitufos.client.modules.combat;

/** Lets go of forward right after a sprint hit, so the next one can be a sprint hit again. */
public final class WTap extends HitTap {
    public WTap() { super("WTap", "Lets go of W for a moment after your sprint hits on players.", "Lets go of W", 100, true); }

    @Override void tap(int ticks) { KeyTaps.letGo = ticks; }
}
