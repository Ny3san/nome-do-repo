package dev.pitufos.client.config;

import com.google.gson.JsonObject;
import dev.pitufos.client.PitufosClient;
import dev.pitufos.client.modules.misc.StreamerMode;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.Connection;
import net.minecraft.world.level.storage.LevelResource;

/**
 * Named configurations, one file each. The index holds what is not part of a profile: server addresses, tags,
 * friends, the menu in use and the active profile. A file dropped into the folder shows up as a profile.
 */
public final class Profiles {
    public static final String DEFAULT = "Default";
    public static final String STREAMING = "Streaming";
    // Windows reserves the device names, with any extension
    private static final Pattern NAME = Pattern.compile("(?i)(?!(?:con|prn|aux|nul|com\\d|lpt\\d)(?:\\.|$))[a-z0-9][a-z0-9 _.-]{0,31}");

    public record Info(String address, String tag) {
        static final Info NONE = new Info("", "");
    }

    private static final Map<String, Info> ALL = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    private static String active = DEFAULT;
    /** Chosen by the player: stays until a server is joined that has its own profile. */
    private static boolean manual;
    /** The profile whose unsaved changes {@link #live} holds, or empty. */
    private static String liveOf = "";
    private static Connection joined;
    private static String address = "";

    private static Path file(String name) { return JsonFiles.dir().resolve("profiles").resolve(name + ".json"); }
    /** The live settings while another profile than Default is active: its own file changes only when it is saved. */
    private static Path live() { return JsonFiles.dir().resolve("live.json"); }
    private static Path index() { return JsonFiles.dir().resolve("profiles.json"); }

    public static String active() { return active; }
    public static Collection<String> names() { return ALL.keySet(); }
    public static Info info(String name) { return ALL.getOrDefault(name, Info.NONE); }
    /** The server (or singleplayer world folder) joined last, lower case. */
    public static String address() { return address; }

    // ---- files

    private static String account() { return Minecraft.getInstance().getUser().getName(); }

    public static void init() {
        JsonObject index = JsonFiles.read(index());
        String start = DEFAULT;
        if (index != null) {
            try {
                if (index.has("friends")) Friends.load(index.getAsJsonArray("friends"), account());
                Friends.USE.load(index.get("useFriends"));
                GuiSettings.V2.load(index.get("menuV2"));
                if (index.has("active")) start = index.get("active").getAsString();
                if (index.has("profiles")) for (var e : index.getAsJsonObject("profiles").entrySet()) {
                    JsonObject o = e.getValue().getAsJsonObject();
                    ALL.put(e.getKey(), new Info(o.get("address").getAsString(), o.get("tag").getAsString()));
                }
            } catch (RuntimeException e) {
                PitufosClient.LOGGER.error("Some of {} was ignored", index(), e);
            }
        }
        refresh();
        if (index == null && !Files.exists(file(DEFAULT))) {
            // First start with profiles: the single config file of older versions becomes Default and stays as a backup.
            JsonObject old = JsonFiles.read(FabricLoader.getInstance().getConfigDir().resolve(PitufosClient.MOD_ID + ".json"));
            if (old != null) {
                ConfigManager.apply(old);
                if (old.has("friends") && old.get("friends").isJsonArray()) Friends.load(old.getAsJsonArray("friends"), account());
            }
            ConfigManager.save();
            return;
        }
        active = ALL.containsKey(start) ? find(start) : DEFAULT;
        manual = !active.equalsIgnoreCase(DEFAULT);
        // indexes of older versions do not name it; there it was the chosen one
        liveOf = index != null && index.has("live") ? index.get("live").getAsString() : manual ? active : "";
        read(true);
    }

    /** Matches the list with the files on disk. */
    public static void refresh() {
        try {
            Files.createDirectories(file(DEFAULT).getParent());
            try (var files = Files.newDirectoryStream(file(DEFAULT).getParent(), "*.json")) {
                for (Path f : files) {
                    String name = f.getFileName().toString();
                    ALL.putIfAbsent(name.substring(0, name.length() - ".json".length()), Info.NONE);
                }
            }
            ALL.keySet().removeIf(name -> !Files.exists(file(name)));
        } catch (IOException e) {
            PitufosClient.LOGGER.error("Could not list profiles", e);
        }
        ALL.putIfAbsent(DEFAULT, Info.NONE);
    }

    /** Keeps the live settings for the next start, and writes the index. Only Default takes them over by itself. */
    static boolean write(JsonObject live) {
        boolean named = !active.equalsIgnoreCase(DEFAULT);
        boolean saved = JsonFiles.write(named ? live() : file(active), live);
        if (named && saved) liveOf = active;
        return writeIndex() && saved;
    }

    private static boolean writeIndex() {
        if (manual && active.equalsIgnoreCase(DEFAULT)) liveOf = ""; // loading another profile by hand drops the changes
        JsonObject index = new JsonObject();
        index.addProperty("live", liveOf);
        // an automatic choice belongs to the server it was made for
        index.addProperty("active", manual ? active : DEFAULT);
        index.add("friends", Friends.save());
        index.add("useFriends", Friends.USE.save());
        index.add("menuV2", GuiSettings.V2.save());
        JsonObject all = new JsonObject();
        ALL.forEach((name, info) -> {
            JsonObject o = new JsonObject();
            o.addProperty("address", info.address);
            o.addProperty("tag", info.tag);
            all.add(name, o);
        });
        index.add("profiles", all);
        return JsonFiles.write(index(), index);
    }

    /** Makes the active profile live, with its unsaved changes if there are any and they are wanted. */
    private static void read(boolean unsaved) {
        boolean forced = StreamerMode.leaveProfile();
        JsonObject root = unsaved && active.equals(liveOf) ? JsonFiles.read(live()) : null;
        if (root == null) root = JsonFiles.read(file(active));
        ConfigManager.apply(root == null ? new JsonObject() : root);
        StreamerMode.enterProfile(forced, info(active).tag);
    }

    // ---- actions; each returns false when it cannot be done

    /** The stored spelling of a profile name, or null. */
    private static String find(String name) {
        for (String n : ALL.keySet()) if (n.equalsIgnoreCase(name)) return n;
        return null;
    }

    /** Switches to a profile, or goes back to the saved state of the active one. */
    public static boolean load(String name) {
        refresh();
        if (find(name) == null) return false;
        activate(find(name), true);
        return true;
    }

    private static void activate(String name, boolean byHand) {
        if (!name.equals(active)) ConfigManager.save();
        active = name;
        manual = byHand;
        read(!byHand);
        if (active.equalsIgnoreCase(DEFAULT)) writeIndex();
        else ConfigManager.save(); // what the next start reads
    }

    /** Saves the live settings under a name, new or not, and makes it the active profile. */
    public static boolean save(String name) {
        refresh();
        String n = find(name) == null ? name : find(name);
        if (!NAME.matcher(n).matches() || !JsonFiles.write(file(n), ConfigManager.live())) return false;
        ALL.putIfAbsent(n, Info.NONE);
        if (!n.equals(active)) StreamerMode.enterProfile(StreamerMode.leaveProfile(), info(n).tag);
        active = n;
        manual = true;
        return ConfigManager.save();
    }

    public static boolean exists(String name) { return find(name) != null; }

    /** New profile holding the live settings. */
    public static boolean create(String name) {
        refresh();
        if (!NAME.matcher(name).matches() || find(name) != null || !JsonFiles.write(file(name), ConfigManager.live())) return false;
        ALL.put(name, Info.NONE);
        return writeIndex();
    }

    public static boolean delete(String name) {
        String n = find(name);
        if (n == null || n.equalsIgnoreCase(DEFAULT)) return false;
        if (n.equals(active)) activate(DEFAULT, true);
        try {
            Files.deleteIfExists(file(n));
        } catch (IOException e) {
            PitufosClient.LOGGER.error("Could not delete profile {}", n, e);
            return false;
        }
        ALL.remove(n);
        if (n.equals(liveOf)) liveOf = "";
        return writeIndex();
    }

    public static boolean rename(String old, String name) {
        refresh();
        String n = find(old);
        if (n == null || n.equalsIgnoreCase(DEFAULT) || !NAME.matcher(name).matches() || find(name) != null && !name.equalsIgnoreCase(n)) return false;
        try {
            Files.move(file(n), file(name));
        } catch (IOException e) {
            PitufosClient.LOGGER.error("Could not rename profile {}", n, e);
            return false;
        }
        ALL.put(name, ALL.remove(n));
        if (n.equals(active)) active = name;
        if (n.equals(liveOf)) liveOf = name;
        return writeIndex();
    }

    public static boolean setServer(String profile, String server) {
        String n = find(profile);
        if (n == null) return false;
        ALL.put(n, new Info(server.strip().toLowerCase(Locale.ROOT), info(n).tag));
        return writeIndex();
    }

    public static boolean setTag(String profile, String tag) {
        String n = find(profile);
        if (n == null) return false;
        ALL.put(n, new Info(info(n).address, tag.strip()));
        if (n.equals(active)) StreamerMode.enterProfile(StreamerMode.leaveProfile(), tag.strip());
        return writeIndex();
    }

    // ---- automatic switching

    /** Exact address first, then the longest stored text the address contains, then Default. */
    static String match(Map<String, Info> profiles, String server) {
        String best = DEFAULT;
        int length = 0;
        for (var e : profiles.entrySet()) {
            String wanted = e.getValue().address;
            if (wanted.isEmpty()) continue;
            if (server.equals(wanted) || server.equals(wanted + ":25565")) return e.getKey();
            if (server.contains(wanted) && wanted.length() > length) {
                best = e.getKey();
                length = wanted.length();
            }
        }
        return best;
    }

    /** Every client tick. Only a new connection counts as a join: proxies change worlds on the same one. */
    public static void tick(Minecraft mc) {
        Connection now = joined != null && joined.isConnected() ? joined : null;
        if (mc.level != null && mc.getConnection() != null) now = mc.getConnection().getConnection();
        if (now == joined) return;
        joined = now;
        if (now == null) {
            if (!manual && !active.equalsIgnoreCase(DEFAULT)) activate(DEFAULT, false);
            return;
        }
        address = where(mc, now).toLowerCase(Locale.ROOT);
        String wanted = match(ALL, address);
        if (manual && wanted.equalsIgnoreCase(DEFAULT)) return; // no server of its own here: the player's choice stays
        if (wanted.equals(active)) manual = false;
        else activate(wanted, false);
    }

    private static String where(Minecraft mc, Connection connection) {
        if (mc.getSingleplayerServer() != null)
            return mc.getSingleplayerServer().getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize().getFileName().toString();
        ServerData server = mc.getCurrentServer();
        if (server == null) return String.valueOf(connection.getRemoteAddress());
        // a realm gets another address every time it starts
        return server.isRealm() ? "realm " + server.name : server.ip;
    }

    public static List<String> tags() { return List.of("Survival", "PvP", "Minigames", STREAMING, "Creative"); }

    private Profiles() {}
}
