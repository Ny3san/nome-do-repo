package dev.pitufos.client.config;

import dev.pitufos.client.text.Censor;
import dev.pitufos.client.gui.MenuCheck;
import dev.pitufos.client.modules.combat.CombatCheck;
import dev.pitufos.client.modules.movement.SprintCheck;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;

/** Lightweight regression checks run by {@code gradlew check}. */
public final class SelfCheck {
    public static void main(String[] args) throws IOException {
        coords("Base at -123, 64, 200!", "-123 64 200");
        coords("x: -123, y: 64, z: 200", "-123 64 200");
        coords("[123, 64, -200]", "123 64 -200");
        coords("go 10 64.5 -20", "10 64.5 -20");
        coords("\u00A7a10 64 20", "10 64 20");
        coords("paid 1,234,567 coins", null);
        coords("10 64", null);
        coords("at 12:30:45 today", null);

        Pattern name = Pattern.compile(Censor.name("Steve"));
        equal("<***> hi Steve2 and ***.", name.matcher("<Steve> hi Steve2 and Steve.").replaceAll("***"));

        Pattern host = Pattern.compile(Censor.host("mc.example.net:25565"));
        equal("join *, * or *", host.matcher("join play.example.net, example.net or 10.0.0.1:25565").replaceAll("*"));
        equal("other.net 1.2.3", host.matcher("other.net 1.2.3").replaceAll("*"));
        equal("b.com.br", Pattern.compile(Censor.host("a.com.br")).matcher("b.com.br").replaceAll("*"));

        // the name is split over two colours; the text around it keeps its own
        Component split = Component.literal("a St").withStyle(ChatFormatting.RED).append(Component.literal("eve b").withStyle(ChatFormatting.BLUE));
        equal("a *** b", Censor.replace(split, name, m -> "***", s -> s).getString());
        equal("Rank ***", Censor.replace(Component.literal("Rank Ste\u00A74ve"), name, m -> "***", s -> s).getString());

        Map<String, Profiles.Info> profiles = new LinkedHashMap<>();
        profiles.put("Default", new Profiles.Info("", ""));
        profiles.put("Any", new Profiles.Info("example.net", ""));
        profiles.put("Pvp", new Profiles.Info("pvp.example.net", ""));
        equal("Any", Profiles.match(profiles, "mc.example.net:25565"));
        equal("Pvp", Profiles.match(profiles, "eu.pvp.example.net"));
        equal("Pvp", Profiles.match(profiles, "pvp.example.net:25565"));
        equal("Default", Profiles.match(profiles, "other.org"));
        equal("You can't add yourself", Friends.add("sTeVe", "Steve"));
        equal(null, Friends.add("Alex", "Steve"));
        equal("Already in your friends list", Friends.add("alex", "Steve"));
        equal(1, Friends.save().size());
        equal(true, Friends.has("ALEX"));
        Friends.find("ALEX").alias = "Boss";
        Friends.compile();
        equal("<Boss> alexa and Boss", Friends.rename(Component.literal("<Alex> alexa and al\u00A74ex")).getString());
        Friends.find("Alex").on = false;
        equal(false, Friends.has("Alex"));
        var saved = Friends.save();
        saved.add("OldFormat");
        Friends.load(saved, "Steve");
        equal("Boss false", Friends.find("Alex").alias + " " + Friends.find("Alex").on);
        equal(true, Friends.has("oldformat"));
        Friends.USE.toggle();
        equal(false, Friends.has("OldFormat"));
        Friends.USE.toggle();
        Friends.remove("alex");
        equal(null, Friends.find("Alex"));
        Friends.remove("OldFormat");
        files();
        SprintCheck.run();
        CombatCheck.run();
        MenuCheck.run();
        System.out.println("Self-check passed.");
    }

    /** A broken file is set aside; one the disk refuses to read (a folder here) is neither moved nor overwritten. */
    private static void files() throws IOException {
        Path dir = Files.createTempDirectory("pitufos-check"), broken = dir.resolve("broken.json"), locked = dir.resolve("locked.json");
        JsonObject json = new JsonObject();
        json.addProperty("a", 1);
        Files.writeString(broken, "{ not json");
        equal(null, JsonFiles.read(broken));
        equal(true, Files.exists(dir.resolve("broken.json.corrupt")) && !Files.exists(broken));
        equal(true, JsonFiles.write(broken, json));
        equal(json, JsonFiles.read(broken));
        Files.createDirectory(locked);
        equal(null, JsonFiles.read(locked));
        equal(false, JsonFiles.write(locked, json));
        equal(true, Files.isDirectory(locked));
        Files.delete(locked);
        equal(null, JsonFiles.read(locked));
        equal(true, JsonFiles.write(locked, json));
        for (String name : new String[] {"broken.json", "broken.json.corrupt", "locked.json"}) Files.delete(dir.resolve(name));
        Files.delete(dir);
    }

    private static void coords(String text, String expected) {
        var m = Censor.COORDS.matcher(text);
        equal(expected, m.find() ? m.group("x") + " " + m.group("y") + " " + m.group("z") : null);
    }

    private static void equal(Object expected, Object actual) {
        if (!java.util.Objects.equals(expected, actual)) throw new AssertionError("expected " + expected + " but got " + actual);
    }
}
