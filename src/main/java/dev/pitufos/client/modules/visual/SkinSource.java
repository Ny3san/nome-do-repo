package dev.pitufos.client.modules.visual;

import dev.pitufos.client.gui.HeadCache;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Turns what the user typed (player name, skin link, texture hash or PNG file) into skin PNG bytes. */
final class SkinSource {
    private static final String TEXTURES = "https://textures.minecraft.net/texture/";
    private static final Pattern NAME = Pattern.compile("\\w{1,16}");
    private static final Pattern HASH = Pattern.compile("(?<![0-9a-f])[0-9a-f]{50,64}(?![0-9a-f])");
    private static final Pattern PROFILE = Pattern.compile("(?:namemc\\.com/profile/|crafty\\.gg/@)(\\w{1,16})(?![\\w-])");
    private static final Pattern NAMEMC_SKIN = Pattern.compile("namemc\\.com/skin/([0-9a-f]{16})");

    /** A player name, an https/http address or a file: address. Throws with a message for the menu. */
    static String parse(String in) {
        if (NAME.matcher(in).matches()) return in;
        Matcher m;
        if ((m = HASH.matcher(in)).find()) return TEXTURES + m.group();
        if ((m = PROFILE.matcher(in)).find()) return m.group(1);
        if ((m = NAMEMC_SKIN.matcher(in)).find()) return "https://s.namemc.com/i/" + m.group(1) + ".png";
        if (in.startsWith("https://") || in.startsWith("http://")) return in;
        // Windows' "Copy as path" adds quotes. Path.of throws the same exception type on bad characters.
        Path file = Path.of(in.replace("\"", ""));
        if (!Files.isRegularFile(file)) throw new IllegalArgumentException("Not a player name, link or PNG file");
        return file.toUri().toString();
    }

    static byte[] download(String in) throws Exception {
        String source = parse(in);
        if (source.startsWith("file:")) return Files.readAllBytes(Path.of(java.net.URI.create(source)));
        if (!source.contains("/")) return HeadCache.get(HeadCache.skinUrl(HeadCache.uuidOf(source)));
        byte[] body = HeadCache.get(source);
        if (!source.contains("crafty.gg/") || !source.contains("/skins/")) return body;
        // The page of a crafty.gg skin names its texture before any other one.
        Matcher m = HASH.matcher(new String(body, StandardCharsets.UTF_8));
        if (!m.find()) throw new IllegalArgumentException("No skin on that crafty.gg page");
        return HeadCache.get(TEXTURES + m.group());
    }

    /** Self-check: run this class with -ea. */
    public static void main(String[] args) {
        String hash = "bb384a1079b9a6f2811520c7991b6e8150d02e5a96457e44509e30822f72f38e";
        assert parse("Notch").equals("Notch");
        assert parse(hash).equals(TEXTURES + hash);
        assert parse("http://textures.minecraft.net/texture/" + hash).equals(TEXTURES + hash);
        assert parse("https://namemc.com/profile/Notch.1").equals("Notch");
        assert parse("https://crafty.gg/@Notch").equals("Notch");
        assert parse("https://pt.namemc.com/skin/12b92a9206470fe2").equals("https://s.namemc.com/i/12b92a9206470fe2.png");
        assert parse("https://crafty.gg/skins/0ae49fd5-0601-4f04-967b-f044ae0c87f8").startsWith("https://crafty.gg/skins/");
        assert Capes.NAMES[Capes.fromLink("https://crafty.gg/capes/hero")].equals("Hero");
        assert Capes.fromLink("https://crafty.gg/capes") == -1;
        try { parse("not a skin"); assert false; } catch (IllegalArgumentException expected) {}
        System.out.println("ok");
    }

    private SkinSource() {}
}
