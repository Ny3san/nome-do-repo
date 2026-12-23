package dev.pitufos.client.setting;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.awt.Color;
import java.util.LinkedHashMap;
import java.util.Map;

/** Selected item ids and their hue in degrees. */
public class ItemListSetting extends Setting<Map<String, Integer>> {
    private int version;

    public ItemListSetting(String name) { super(name, Map.of()); value = new LinkedHashMap<>(); }

    public int version() { return version; }
    public int color(String id) { return Color.HSBtoRGB(value.get(id) / 360f, 0.74f, 1f); }

    private void select(String id) {
        int hue = (43 + value.size() * 137) % 360;
        for (int i = 0; i < 360 && value.containsValue(hue); i++) hue = (hue + 137) % 360;
        value.put(id, hue);
    }

    public void toggle(String id) {
        if (value.remove(id) == null) select(id);
        version++;
    }

    public void cycleColor(String id) {
        if (!value.containsKey(id)) select(id);
        else value.put(id, (value.get(id) + 30) % 360);
        version++;
    }

    @Override public void reset() { value.clear(); version++; }

    @Override public JsonElement save() {
        JsonObject colors = new JsonObject();
        value.forEach(colors::addProperty);
        return colors;
    }

    @Override public void load(JsonElement e) {
        if (e == null || !(e.isJsonArray() || e.isJsonObject())) return;
        reset();
        if (e.isJsonArray()) {
            // Older profiles stored only ids.
            for (JsonElement id : e.getAsJsonArray()) if (id.isJsonPrimitive()) select(id.getAsString());
        } else {
            for (var entry : e.getAsJsonObject().entrySet()) {
                var hue = entry.getValue();
                if (hue.isJsonPrimitive() && hue.getAsJsonPrimitive().isNumber())
                    value.put(entry.getKey(), Math.floorMod(hue.getAsInt(), 360));
            }
        }
    }
}
