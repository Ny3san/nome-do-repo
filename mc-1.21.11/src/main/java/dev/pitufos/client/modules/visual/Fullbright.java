package dev.pitufos.client.modules.visual;

import dev.pitufos.client.module.Category;
import dev.pitufos.client.module.Module;

/** 1.21.11 has no lightmap render state: LightTextureMixin changes the values on their way to the shader. */
public final class Fullbright extends Module {
    private static Fullbright instance;

    public Fullbright() {
        super("Fullbright", "Lights up dark areas without changing your video settings.", Category.VISUAL, "World");
        instance = this;
    }

    public static boolean on() { return instance != null && instance.isEnabled(); }
}
