package dev.pitufos.client.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.pitufos.client.PitufosClient;
import dev.pitufos.client.module.Module;
import dev.pitufos.client.modules.DrDonut.BaseClues.Kind;
import dev.pitufos.client.setting.Setting;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.loader.api.FabricLoader;

public final class ConfigManager {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    public static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("pitufosclient.json");

    public static boolean save() {
        try {
            JsonObject root = new JsonObject();
            JsonObject mods = new JsonObject();
            for (Module m : PitufosClient.modules().all()) {
                JsonObject o = new JsonObject();
                m.save(o);
                mods.add(m.name, o);
            }
            root.add("modules", mods);
            JsonObject gui = new JsonObject();
            for (Setting<?> s : GuiSettings.ALL) gui.add(s.name, s.save());
            root.add("gui", gui);
            root.add("friends", Friends.save());
            Files.createDirectories(FILE.getParent());
            Files.writeString(FILE, GSON.toJson(root));
            return true;
        } catch (IOException | RuntimeException e) {
            PitufosClient.LOGGER.error("Could not save config", e);
            return false;
        }
    }

    public static boolean load() {
        if (!Files.exists(FILE)) return false;
        try {
            JsonObject root = JsonParser.parseString(Files.readString(FILE)).getAsJsonObject();
            if (root.has("modules")) {
                JsonObject mods = root.getAsJsonObject("modules");
                mergeFinders(mods);
                for (Module m : PitufosClient.modules().all()) {
                    if (mods.has(m.name)) m.load(mods.getAsJsonObject(m.name));
                }
            }
            if (root.has("gui")) {
                JsonObject gui = root.getAsJsonObject("gui");
                for (Setting<?> s : GuiSettings.ALL) if (gui.has(s.name)) s.load(gui.get(s.name));
            }
            if (root.has("friends")) Friends.load(root.getAsJsonArray("friends"));
            return true;
        } catch (IOException | RuntimeException e) {
            PitufosClient.LOGGER.error("Could not load config", e);
            return false;
        }
    }

    // The old Base Finder used a numeric sensitivity, Chunk Finder used a confidence band.
    private static void mergeFinders(JsonObject mods) {
        JsonObject base = mods.getAsJsonObject("Base Finder");
        JsonObject chunk = mods.getAsJsonObject("Chunk Finder");
        JsonObject old = base == null ? null : base.getAsJsonObject("settings");
        if (chunk == null && (old == null || !old.has("Method"))) return;
        boolean baseOn = base != null && base.has("enabled") && base.get("enabled").getAsBoolean();
        boolean chunkOn = chunk != null && chunk.has("enabled") && chunk.get("enabled").getAsBoolean();
        boolean useBase = chunk == null || (baseOn && !chunkOn);
        JsonObject primary = useBase ? base : chunk;
        JsonObject secondary = useBase ? chunk : base;
        if ((!primary.has("bind") || primary.get("bind").getAsInt() < 0) && secondary != null && secondary.has("bind"))
            primary.add("bind", secondary.get("bind"));
        JsonObject settings = chunk != null && chunk.has("settings") ? chunk.getAsJsonObject("settings") : new JsonObject();
        if (old != null) {
            for (var e : old.entrySet()) {
                if (e.getKey().endsWith(" Color")) settings.add(e.getKey(), e.getValue());
            }
            if (useBase) {
                for (String key : new String[]{"Through Walls", "Tracers", "Discovery panel"})
                    if (old.has(key)) settings.add(key, old.get(key));
                if (old.has("Simulation distance")) settings.add("Simulation Distance", old.get("Simulation distance"));
                if (old.has("Object / inspect range")) settings.add("Range", old.get("Object / inspect range"));
                if (old.has("Look-to-inspect panel")) settings.add("Look-to-inspect", old.get("Look-to-inspect panel"));
                if (old.has("Sensitivity")) settings.add("Min Score", old.get("Sensitivity"));
                settings.addProperty("Sensitivity", "All");
                settings.addProperty("Render", true);
                settings.addProperty("Block Markers", true);
                settings.addProperty("Alerts", "Off");
                settings.addProperty("Live Players", false);
                settings.remove("Fill Opacity");
            }
        }
        if (!useBase && settings.has("Min Score") && settings.get("Min Score").getAsInt() == 0)
            settings.addProperty("Min Score", 2);
        if (baseOn && chunkOn) {
            settings.addProperty("Render", true);
            settings.addProperty("Block Markers", true);
        }
        if (!useBase) settings.addProperty("Discovery panel", baseOn && old != null && old.has("Discovery panel")
                && old.get("Discovery panel").getAsBoolean());
        String method = old != null && old.has("Method") ? old.get("Method").getAsString() : "Classic";
        JsonObject original = settings.deepCopy();
        for (var kind : Kind.values()) {
            if (kind == Kind.LIVE) continue;
            String prior = switch (kind) {
                case HIDDEN -> "Amethyst";
                case EQUIPMENT -> "Storage";
                case MACHINE -> "Redstone parts";
                default -> kind.label;
            };
            String key = "Signal " + prior;
            boolean inChunk = !original.has(key) || original.get(key).getAsBoolean();
            boolean inBase = switch (kind) {
                case STORAGE, EQUIPMENT, MACHINE -> method.equals("Classic") || method.equals("Objects");
                case GROWTH, CRYSTAL -> method.equals("Classic") || method.equals("Activity clues");
                case LIGHT -> method.equals("Classic") || method.equals("Lights");
                case HIDDEN -> !method.equals("Objects");
                default -> false;
            };
            settings.addProperty("Signal " + kind.label, useBase ? inBase : inChunk || (baseOn && inBase));
        }
        primary.add("settings", settings);
        mods.add("Base Finder", primary);
        mods.remove("Chunk Finder");
    }

    public static void resetAll() {
        for (Module m : PitufosClient.modules().all()) {
            m.resetSettings();
            m.bind = -1;
            m.setEnabled(false);
        }
        for (Setting<?> s : GuiSettings.ALL) s.reset();
        Friends.NAMES.clear();
    }

    private ConfigManager() {}
}
