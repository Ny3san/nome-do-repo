package dev.pitufos.client.config;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.pitufos.client.setting.BoolSetting;
import dev.pitufos.client.text.Censor;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

/** Persisted list of friends, the same in every profile (managed from the Friends drawer). */
public final class Friends {
    public static final int MAX_ALIAS = 16;

    public static final class Friend {
        public final String name;
        /** Shown instead of the name, empty for none. */
        public String alias = "";
        /** Off: this friend counts as any other player, for a duel. The nickname stays. */
        public boolean on = true;

        private Friend(String name) { this.name = name; }
    }

    public static final List<Friend> ALL = new ArrayList<>();
    /** The same switch for all friends at once. */
    public static final BoolSetting USE = new BoolSetting("Use Friends", true);
    /** Every name that has a nickname; null when none has. */
    private static Pattern aliases;

    /** Returns an error for the drawer or action bar, or null on success. */
    public static String addAndSave(String name) {
        Minecraft mc = Minecraft.getInstance();
        name = name.strip();
        if (mc.player != null && name.equalsIgnoreCase(mc.player.getGameProfile().name())) return "You can't add yourself";
        String error = add(name, mc.getUser().getName());
        if (error != null) return error;
        return ConfigManager.save() ? null : "Added, but could not save";
    }

    static String add(String name, String self) {
        if (name.isEmpty() || name.length() > 16) return "Enter a name of 1 to 16 characters";
        if (name.equalsIgnoreCase(self)) return "You can't add yourself";
        if (find(name) != null) return "Already in your friends list";
        ALL.add(new Friend(name));
        return null;
    }

    static void remove(String name) { ALL.removeIf(f -> f.name.equalsIgnoreCase(name)); }

    public static boolean removeAndSave(String name) {
        remove(name);
        changed();
        return ConfigManager.save();
    }

    public static void aliasAndSave(Friend friend, String alias) {
        friend.alias = alias.strip();
        changed();
        ConfigManager.save();
    }

    /** In the list, also while switched off. */
    public static Friend find(String name) {
        for (int i = 0; i < ALL.size(); i++) if (ALL.get(i).name.equalsIgnoreCase(name)) return ALL.get(i);
        return null;
    }

    /** Whether modules have to spare this player. */
    public static boolean has(String name) {
        if (!USE.on()) return false;
        Friend friend = find(name);
        return friend != null && friend.on;
    }

    public static boolean has(Player player) { return has(player.getGameProfile().name()); }

    public static boolean inBlastRange(ClientLevel level, Vec3 center, double radius) {
        if (ALL.isEmpty()) return false;
        for (Player p : level.players()) {
            if (p.isAlive() && !p.isSpectator() && p.distanceToSqr(center) <= radius * radius && has(p)) return true;
        }
        return false;
    }

    // ---- nicknames

    /** Puts nicknames over the names in a line, only for drawing. Colours and click events stay. */
    public static Component rename(Component text) {
        if (aliases == null || text == null || !aliases.matcher(text.getString()).find()) return text;
        return Censor.replace(text, aliases, match -> find(match.group().replaceAll("\u00A7.", "")).alias, style -> style);
    }

    static void compile() {
        String names = ALL.stream().filter(f -> !f.alias.isEmpty()).map(f -> Censor.name(f.name)).collect(Collectors.joining("|"));
        aliases = names.isEmpty() ? null : Pattern.compile(names, Pattern.CASE_INSENSITIVE);
    }

    /** The chat history is laid out once, so it is laid out again. */
    private static void changed() {
        compile();
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null) mc.gui.hud.getChat().rescaleChat();
    }

    // ---- file

    static JsonArray save() {
        JsonArray list = new JsonArray();
        for (Friend f : ALL) {
            JsonObject o = new JsonObject();
            o.addProperty("name", f.name);
            o.addProperty("alias", f.alias);
            o.addProperty("on", f.on);
            list.add(o);
        }
        return list;
    }

    /** Older versions saved plain names. */
    static void load(JsonArray list, String self) {
        ALL.clear();
        for (JsonElement e : list) {
            JsonObject o = e.isJsonObject() ? e.getAsJsonObject() : null;
            if (add((o == null ? e : o.get("name")).getAsString().strip(), self) != null || o == null) continue;
            Friend friend = ALL.getLast();
            if (o.has("alias")) friend.alias = o.get("alias").getAsString();
            if (o.has("on")) friend.on = o.get("on").getAsBoolean();
        }
        compile();
    }

    private Friends() {}
}
