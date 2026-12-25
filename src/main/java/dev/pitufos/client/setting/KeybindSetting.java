package dev.pitufos.client.setting;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;
import com.mojang.blaze3d.platform.InputConstants;
import dev.pitufos.client.module.Module;
import java.util.BitSet;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.input.KeyEvent;
import org.lwjgl.glfw.GLFW;

/** A key and what it does. GLFW keycode, or a mouse button (0-7, below every keycode); -1 = none. */
public class KeybindSetting extends Setting<Integer> {
    /** A Shift + middle click on a player belongs to Friends until the button is released. */
    public static boolean middleClickConsumed;
    /** Keys that went down since the last tick, so a tap shorter than a tick still counts. */
    private static final BitSet TAPS = new BitSet();
    /** Null for a key that belongs to the client itself. */
    public final Module owner;
    public final Runnable action;
    private boolean wasDown;

    public KeybindSetting(String name, int def, Module owner, Runnable action) {
        super(name, def);
        this.owner = owner;
        this.action = action;
    }

    public static void tapped(int key) { if (key >= 0) TAPS.set(key); }
    /** Once per tick, after every bind was asked. */
    public static void clearTaps() { TAPS.clear(); }

    public boolean isDown() {
        int key = get();
        if (key < 0 || key == GLFW.GLFW_MOUSE_BUTTON_MIDDLE && middleClickConsumed) return false;
        var window = Minecraft.getInstance().getWindow();
        return key <= GLFW.GLFW_MOUSE_BUTTON_LAST
            ? GLFW.glfwGetMouseButton(window.handle(), key) == GLFW.GLFW_PRESS
            : InputConstants.isKeyDown(window, key);
    }

    /** Call once per tick; true on the tick the key goes down. A key already held when {@code active} starts does not count. */
    public boolean pressed(boolean active) {
        int key = get();
        boolean tap = key >= 0 && TAPS.get(key) && !(key == GLFW.GLFW_MOUSE_BUTTON_MIDDLE && middleClickConsumed);
        boolean down = !active || tap || isDown();
        boolean pressed = active && down && !wasDown;
        wasDown = down;
        return pressed;
    }

    /** The key being bound is still held: it must not also fire. */
    @Override public void set(Integer key) {
        super.set(key);
        wasDown = true;
    }

    @Override public void reset() { set(getDefault()); }

    public String keyName() {
        int key = get();
        return key < 0 ? "Unbound" : keyName(key);
    }

    private static String keyName(int key) {
        if (key <= GLFW.GLFW_MOUSE_BUTTON_LAST) return "MB" + (key + 1);
        if (key == GLFW.GLFW_KEY_RIGHT_SHIFT) return "R-Shift";
        if (key == GLFW.GLFW_KEY_LEFT_SHIFT) return "L-Shift";
        if (key == GLFW.GLFW_KEY_RIGHT_CONTROL) return "R-Ctrl";
        if (key == GLFW.GLFW_KEY_LEFT_CONTROL) return "L-Ctrl";
        if (key == GLFW.GLFW_KEY_RIGHT_ALT) return "R-Alt";
        if (key == GLFW.GLFW_KEY_LEFT_ALT) return "L-Alt";
        String n = GLFW.glfwGetKeyName(key, 0);
        if (n != null) return n.toUpperCase(Locale.ROOT);
        String s = InputConstants.getKey(new KeyEvent(key, 0, 0)).getDisplayName().getString();
        return s == null || s.isEmpty() ? "Key " + key : s;
    }

    @Override public JsonElement save() { return new JsonPrimitive(get()); }
    @Override public void load(JsonElement e) {
        if (e == null || !e.isJsonPrimitive()) return;
        int key = e.getAsInt();
        if (key >= -1 && key <= GLFW.GLFW_KEY_LAST) set(key);
    }
}
