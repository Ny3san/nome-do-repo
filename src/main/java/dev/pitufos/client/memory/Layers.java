package dev.pitufos.client.memory;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import net.minecraft.client.multiplayer.ClientLevel;

/**
 * CPC (camada por camada): memory is owned by layers. A layer loads lazily when something needs it
 * and is released as a whole when it is left, so nothing from a previous layer lingers.
 *
 * <ul>
 *   <li>WORLD - ESP caches and native buffers; released on join, dimension change and disconnect.</li>
 *   <li>GUI   - menu atlas, fog texture; released when the ClickGUI closes.</li>
 *   <li>HEADS - friend head textures; released when the Friends panel is left.</li>
 * </ul>
 *
 * Everything runs on the main/render thread. Register once (static init or constructor) with
 * {@link #onRelease}; the callback must free whatever the owner allocated for that layer.
 */
public final class Layers {
    public enum Layer { WORLD, GUI, HEADS }

    private static final EnumMap<Layer, List<Runnable>> RELEASERS = new EnumMap<>(Layer.class);
    private static WeakReference<ClientLevel> level = new WeakReference<>(null);

    private Layers() {}

    public static void onRelease(Layer layer, Runnable release) {
        RELEASERS.computeIfAbsent(layer, k -> new ArrayList<>()).add(release);
    }

    public static void release(Layer layer) {
        List<Runnable> list = RELEASERS.get(layer);
        if (list != null) for (Runnable r : list) r.run();
    }

    /** Call every client tick. A different ClientLevel (or none) means the WORLD layer is stale. */
    public static void tick(ClientLevel now) {
        if (level.get() != now) {
            release(Layer.WORLD);
            level = new WeakReference<>(now);
        }
    }
}
