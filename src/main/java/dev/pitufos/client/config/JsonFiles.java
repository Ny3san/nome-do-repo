package dev.pitufos.client.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.pitufos.client.PitufosClient;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashSet;
import java.util.Set;
import net.fabricmc.loader.api.FabricLoader;

/** The client's JSON files. A crash while saving keeps the old file, and a broken file never stops the game. */
final class JsonFiles {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    /** Files the disk refused to read, for example while a backup tool holds them. They may be fine, so nothing overwrites them. */
    private static final Set<Path> UNREAD = new HashSet<>();

    static Path dir() { return FabricLoader.getInstance().getConfigDir().resolve(PitufosClient.MOD_ID); }

    /** Null when the file is missing, broken or unreadable. A broken file is kept next to it as {@code .corrupt}. */
    static JsonObject read(Path file) {
        UNREAD.remove(file);
        if (!Files.exists(file)) return null;
        String text;
        try {
            text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        } catch (IOException e) {
            PitufosClient.LOGGER.error("Could not read {}, it stays as it is until it loads again", file, e);
            UNREAD.add(file);
            return null;
        }
        try {
            return JsonParser.parseString(text).getAsJsonObject();
        } catch (RuntimeException e) {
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
        if (UNREAD.contains(file)) {
            PitufosClient.LOGGER.warn("{} could not be read before, not saving over it", file);
            return false;
        }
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
