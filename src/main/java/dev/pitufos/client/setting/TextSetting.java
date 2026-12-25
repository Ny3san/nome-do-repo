package dev.pitufos.client.setting;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;

/** Free text typed in the menu; {@link #description} is the hint shown while empty. */
public class TextSetting extends Setting<String> {
    public final int maxLength;

    public TextSetting(String name, int maxLength) { this(name, "", maxLength); }

    public TextSetting(String name, String def, int maxLength) {
        super(name, def);
        this.maxLength = maxLength;
    }

    @Override public JsonElement save() { return new JsonPrimitive(value); }
    @Override public void load(JsonElement e) { if (e != null && e.isJsonPrimitive()) value = e.getAsString(); }
}
