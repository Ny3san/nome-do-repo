package dev.pitufos.client.config;

import com.google.gson.JsonArray;
import java.util.ArrayList;
import java.util.List;

/** Simple persisted list of friend names (managed from the Friends drawer). */
public final class Friends {
    public static final List<String> NAMES = new ArrayList<>();

    public static boolean add(String name) {
        name = name.trim();
        if (name.isEmpty() || name.length() > 16 || has(name)) return false;
        NAMES.add(name);
        return true;
    }
    public static void remove(String name) { NAMES.removeIf(n -> n.equalsIgnoreCase(name)); }
    public static boolean has(String name) { for (String n : NAMES) if (n.equalsIgnoreCase(name)) return true; return false; }

    public static JsonArray save() { JsonArray a = new JsonArray(); NAMES.forEach(a::add); return a; }
    public static void load(JsonArray a) { NAMES.clear(); a.forEach(e -> add(e.getAsString())); }

    private Friends() {}
}
