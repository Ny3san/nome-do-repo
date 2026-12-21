package dev.pitufos.client.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.pitufos.client.PitufosClient;
import dev.pitufos.client.module.Module;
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
