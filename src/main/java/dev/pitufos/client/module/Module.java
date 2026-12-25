package dev.pitufos.client.module;

import com.google.gson.JsonObject;
import dev.pitufos.client.PitufosClient;
import dev.pitufos.client.setting.KeybindSetting;
import dev.pitufos.client.setting.HeaderSetting;
import dev.pitufos.client.setting.ModeSetting;
import dev.pitufos.client.setting.Setting;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

public abstract class Module {
    protected static final Minecraft mc = Minecraft.getInstance();

    public final String name;
    public final String displayName;
    public final String description;
    public final Category category;
    /** Section title shown in the list (a key of {@code ClickGuiScreen.GROUPS}). */
    public final String group;
    public final KeybindSetting bind;
    private boolean enabled;
    /** Null when the key always toggles, or runs the module in its own way. */
    private ModeSetting bindMode;
    /** On only while the key is down. */
    private boolean held;
    public final List<Setting<?>> settings = new ArrayList<>();

    protected Module(String name, String description, Category category, String group) {
        this.name = name;
        this.displayName = name.replaceAll("([a-z])([A-Z])", "$1 $2");
        this.description = description;
        this.category = category;
        this.group = group;
        this.bind = new KeybindSetting("Bind", -1, this, this::onKeybind);
    }

    protected <S extends Setting<?>> S add(S s) { settings.add(s); return s; }

    /** Lets the player choose that the module only runs while its key is held. */
    protected final void addBindMode() { addBindMode("Toggle"); }

    protected final void addBindMode(String mode) {
        bindMode = add(new ModeSetting("Bind Mode", mode, "Hold", "Toggle")
            .desc("Hold: on while the bind is held. Toggle: the bind switches the module on and off."));
    }

    public boolean isEnabled() { return enabled; }

    public void setEnabled(boolean on) {
        held = false;
        if (on == enabled) return;
        enabled = on;
        if (on) onEnable(); else onDisable();
    }

    public void toggle() { setEnabled(!enabled); }

    public boolean bindDown() { return bind.isDown(); }

    public void onEnable() {}
    public void onDisable() {}
    public void onTick() {}
    /** Start of the client tick, before vanilla reads clicks and picks the crosshair target. */
    public void onPreTick() {}
    /** The module's bind was pressed. Runs even while the module is disabled. */
    public void onKeybind() {
        if (bindMode == null || bindMode.is("Toggle")) {
            toggle();
            return;
        }
        setEnabled(true);
        held = enabled; // onEnable may refuse
    }

    /** Bind Mode Hold: the key is up again. */
    final boolean released() { return held && !bindDown(); }

    public void onRender3d(LevelRenderContext ctx) {}

    /** Height of the picture above this module's settings; 0 = none. */
    public int previewHeight(HeaderSetting page) { return 0; }
    public void drawPreview(GuiGraphicsExtractor gui, int x, int y, int width, int mouseX, int mouseY) {}
    /** A click inside the preview, relative to its top-left corner. */
    public void previewClick(int mouseX, int mouseY, int width) {}

    /** Name of this module's entry in the config file. */
    public String configKey() { return name; }

    public void save(JsonObject o) {
        o.addProperty("enabled", enabled && !held); // the next start has no key down
        o.add("bind", bind.save());
        JsonObject s = new JsonObject();
        for (Setting<?> st : settings) {
            var el = st.save();
            if (el != null && !el.isJsonNull()) s.add(st.name, el);
        }
        o.add("settings", s);
    }

    public void load(JsonObject o) {
        bind.load(o.get("bind"));
        if (o.has("settings") && o.get("settings").isJsonObject()) {
            JsonObject s = o.getAsJsonObject("settings");
            for (Setting<?> st : settings) {
                if (!s.has(st.name)) continue;
                try {
                    st.load(s.get(st.name));
                } catch (RuntimeException e) { // one bad value keeps its default, the others still load
                    PitufosClient.LOGGER.error("Could not load {} of {}", st.name, name, e);
                    st.reset();
                }
            }
        }
        if (o.has("enabled")) setEnabled(o.get("enabled").getAsBoolean());
    }

    public void resetSettings() { for (Setting<?> s : settings) s.reset(); }
}
