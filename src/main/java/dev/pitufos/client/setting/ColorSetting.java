package dev.pitufos.client.setting;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.awt.Color;
import java.util.regex.Pattern;

/** RGBA colour with optional animated rainbow mode. */
public class ColorSetting extends Setting<Integer> {
    public int r, g, b, a;
    public boolean rainbow;
    public double rainbowSpeed = 1.0;
    public boolean expanded; // GUI state only

    public ColorSetting(String name, int argb) {
        super(name, argb);
        setArgb(argb);
    }

    /** Colour from "#RRGGBB" or "#RRGGBBAA" (the # is optional). */
    public ColorSetting(String name, String hex) {
        this(name, parseArgb(hex));
    }

    private static final Pattern HEX = Pattern.compile("[0-9a-fA-F]{6}([0-9a-fA-F]{2})?");

    private static String digits(String hex) { return hex.startsWith("#") ? hex.substring(1) : hex; }

    /** "#RRGGBB" (opaque) or "#RRGGBBAA" -> ARGB; throws on anything else. */
    public static int parseArgb(String hex) {
        String h = digits(hex);
        if (!HEX.matcher(h).matches()) throw new IllegalArgumentException("bad hex colour: " + hex);
        long v = Long.parseLong(h, 16);
        return h.length() == 6 ? 0xFF000000 | (int) v : (int) (((v & 0xFF) << 24) | (v >>> 8));
    }

    /** "#RRGGBB" of the stored colour (alpha and rainbow not included). */
    public String hex() { return String.format("#%02X%02X%02X", r, g, b); }

    /** "#RRGGBBAA" of the stored colour; what the config file holds. */
    public String hexA() { return String.format("#%02X%02X%02X%02X", r, g, b, a); }

    /** Applies "#RRGGBB" (alpha kept) or "#RRGGBBAA"; false if malformed. */
    public boolean setHex(String hex) {
        String h = digits(hex);
        if (!HEX.matcher(h).matches()) return false;
        int argb = parseArgb(h);
        setArgb(h.length() == 6 ? (a << 24) | (argb & 0xFFFFFF) : argb);
        return true;
    }

    public void setArgb(int argb) {
        a = (argb >>> 24) & 255; r = (argb >> 16) & 255; g = (argb >> 8) & 255; b = argb & 255;
        value = argb;
    }

    /** Current colour as ARGB (rainbow resolved). */
    @Override public Integer get() { return argb(); }

    public int argb() {
        if (rainbow) {
            float hue = (float) ((System.currentTimeMillis() % 100000L) / (5000.0 / Math.max(0.05, rainbowSpeed))) % 1f;
            int rgb = Color.HSBtoRGB(hue, 0.75f, 1f) & 0xFFFFFF;
            return (a << 24) | rgb;
        }
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    public int rgb() { return argb() & 0xFFFFFF; }

    /** Same colour with alpha multiplied by factor (0..1). */
    public int argbScaled(float factor) {
        int c = argb();
        int al = Math.max(0, Math.min(255, Math.round(((c >>> 24) & 255) * factor)));
        return (al << 24) | (c & 0xFFFFFF);
    }

    public void setChannel(int idx, int v) {
        v = Math.max(0, Math.min(255, v));
        switch (idx) { case 0 -> r = v; case 1 -> g = v; case 2 -> b = v; default -> a = v; }
    }
    public int channel(int idx) { return switch (idx) { case 0 -> r; case 1 -> g; case 2 -> b; default -> a; }; }

    @Override public void reset() {
        setArgb(getDefault());
        rainbow = false;
        rainbowSpeed = 1.0;
    }

    @Override public JsonElement save() {
        JsonObject o = new JsonObject();
        o.addProperty("color", hexA());
        o.addProperty("rainbow", rainbow); o.addProperty("speed", rainbowSpeed);
        return o;
    }

    @Override public void load(JsonElement e) {
        if (e == null || !e.isJsonObject()) return;
        JsonObject o = e.getAsJsonObject();
        if (o.has("color")) setHex(o.get("color").getAsString());
        // configs saved before hex colours stored r/g/b/a numbers; still read them
        if (o.has("r")) r = clamp(o.get("r").getAsInt());
        if (o.has("g")) g = clamp(o.get("g").getAsInt());
        if (o.has("b")) b = clamp(o.get("b").getAsInt());
        if (o.has("a")) a = clamp(o.get("a").getAsInt());
        if (o.has("rainbow")) rainbow = o.get("rainbow").getAsBoolean();
        if (o.has("speed")) rainbowSpeed = o.get("speed").getAsDouble();
    }

    private static int clamp(int v) { return Math.max(0, Math.min(255, v)); }
}
