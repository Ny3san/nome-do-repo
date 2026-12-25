package dev.pitufos.client.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.pitufos.client.PitufosClient;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import net.fabricmc.loader.api.FabricLoader;

/** The client's JSON files. A crash while saving keeps the old file, and a broken file never stops the game. */
final class JsonFiles {
    static final Path DIR = FabricLoader.getInstance().getConfigDir().resolve(PitufosClient.MOD_ID);
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /** Null when the file is missing or broken. A broken file is kept next to it as {@code .corrupt}. */
    static JsonObject read(Path file) {
        if (!Files.exists(file)) return null;
        try {
            return JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        } catch (IOException | RuntimeException e) {
            PitufosClient.LOGGER.error("Could not read {}, using defaults", file, e);
            try {
                Files.move(file, file.resolveSibling(file.getFileName() + ".corrupt"), StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException kept) {
                PitufosClient.LOGGER.error("Could not set {} aside", file, kept);
            }
            return null;
        }
    }

    static boolean write(Path file, JsonObject json) {
        try {
            Files.createDirectories(file.getParent());
            Path temp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(temp, GSON.toJson(json));
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException | RuntimeException e) {
            PitufosClient.LOGGER.error("Could not save {}", file, e);
            return false;
        }
    }

    private JsonFiles() {}
}
