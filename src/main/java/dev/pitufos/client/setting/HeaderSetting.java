package dev.pitufos.client.setting;

import com.google.gson.JsonElement;
import com.google.gson.JsonNull;

/** Purely visual section title inside a settings list. */
public class HeaderSetting extends Setting<String> {
    public HeaderSetting(String title) { super(title, title); }
    @Override public JsonElement save() { return JsonNull.INSTANCE; }
    @Override public void load(JsonElement e) {}
}
