package dev.pitufos.client.modules.movement;

import net.minecraft.world.entity.player.Input;

public final class SprintCheck {
    public static void run() {
        ToggleSprint sprint = new ToggleSprint();
        if (sprint.bind.get() != -1) throw new AssertionError("Modules must start unbound");
        sprint.bind.set(75);
        var saved = sprint.bind.save();
        sprint.bind.reset();
        if (sprint.bind.get() != -1) throw new AssertionError("Reset left a bind");
        sprint.bind.load(saved);
        if (sprint.bind.get() != 75) throw new AssertionError("Lost player bind");
        Input walk = new Input(true, false, true, false, true, false, false);
        Input run = new Input(true, false, true, false, true, false, true);
        Input back = new Input(false, true, false, false, false, false, false);
        if (!ToggleSprint.withSprint(walk, true, true).equals(run)
                || !ToggleSprint.withSprint(run, false, true).equals(walk)
                || ToggleSprint.withSprint(back, true, true).sprint()
                || !ToggleSprint.withSprint(back, true, false).sprint())
            throw new AssertionError("Sprint must respect direction and preserve other inputs");
    }
}
