package dev.pitufos.client.modules.combat;

import net.minecraft.world.entity.player.Input;

/** Movement keys the combat modules press or let go of, in ticks left. It counts down with the player's own ticks, so nothing gets stuck. */
public final class KeyTaps {
    static int jump, back, letGo;

    /** Called once per tick with the keys vanilla just read. */
    public static Input apply(Input keys) {
        if (jump <= 0 && back <= 0 && letGo <= 0) return keys;
        boolean stop = back > 0 || letGo > 0;
        Input out = new Input(keys.forward() && !stop, keys.backward() || back > 0, keys.left(), keys.right(),
            keys.jump() || jump > 0, keys.shift(), keys.sprint() && !stop);
        jump--;
        back--;
        letGo--;
        return out;
    }

    private KeyTaps() {}
}
