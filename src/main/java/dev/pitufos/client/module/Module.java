package dev.pitufos.client.module;

import com.google.gson.JsonObject;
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
    /** Section title shown in the list (e.g. "Crystal", "Sword"). */
    public final String group;
    public int bind = -1; // GLFW keycode, -1 = none
    private boolean enabled;
    public final List<Setting<?>> settings = new ArrayList<>();

    protected Module(String name, String description, Category category, String group) {
        this.name = name;
        this.displayName = name.replaceAll("([a-z])([A-Z])", "$1 $2");
        this.description = description;
        this.category = category;
        this.group = group;
    }

    protected <S extends Setting<?>> S add(S s) { settings.add(s); return s; }

    public boolean isEnabled() { return enabled; }

    public void setEnabled(boolean on) {
        if (on == enabled) return;
        enabled = on;
        if (on) onEnable(); else onDisable();
    }

    public void toggle() { setEnabled(!enabled); }

    public void onEnable() {}
    public void onDisable() {}
    public void onTick() {}
    public void onRender3d(LevelRenderContext ctx) {}

    /** Height of the picture above this module's settings; 0 = none. */
    public int previewHeight() { return 0; }
    public void drawPreview(GuiGraphicsExtractor gui, int x, int y, int width) {}
    /** A click inside the preview, relative to its top-left corner. */
    public void previewClick(int mouseX, int mouseY, int width) {}

    public void save(JsonObject o) {
        o.addProperty("enabled", enabled);
        o.addProperty("bind", bind);
        JsonObject s = new JsonObject();
        for (Setting<?> st : settings) {
            var el = st.save();
            if (el != null && !el.isJsonNull()) s.add(st.name, el);
        }
        o.add("settings", s);
    }

    public void load(JsonObject o) {
        if (o.has("bind")) bind = o.get("bind").getAsInt();
        if (o.has("settings") && o.get("settings").isJsonObject()) {
            JsonObject s = o.getAsJsonObject("settings");
            for (Setting<?> st : settings) if (s.has(st.name)) st.load(s.get(st.name));
        }
        if (o.has("enabled")) setEnabled(o.get("enabled").getAsBoolean());
    }

    public void resetSettings() { for (Setting<?> s : settings) s.reset(); }
}
