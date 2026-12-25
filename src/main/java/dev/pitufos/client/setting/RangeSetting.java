package dev.pitufos.client.setting;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import java.util.concurrent.ThreadLocalRandom;

/** Two whole numbers, low <= high, picked on one slider. */
public class RangeSetting extends Setting<RangeSetting.Range> {
    public record Range(int low, int high) {}

    public final int min, max;
    public String suffix = "";

    public RangeSetting(String name, int low, int high, int min, int max) {
        super(name, new Range(low, high));
        this.min = min; this.max = max;
    }

    public RangeSetting suffix(String s) { this.suffix = s; return this; }

    @Override public void set(Range r) {
        int low = Math.clamp(r.low, min, max);
        value = new Range(low, Math.clamp(r.high, low, max));
    }

    /** Random value inside the range, both ends included. */
    public int roll() { return ThreadLocalRandom.current().nextInt(value.low, value.high + 1); }

    /** Position of a value in [0,1]. */
    public double progress(int v) { return (v - min) / (double) (max - min); }

    public int at(double p) { return (int) Math.round(min + (max - min) * p); }

    /** The end that stays put when a drag starts at {@code v}: the one farther from it. */
    public int farEnd(int v) { return v - value.low < value.high - v ? value.high : value.low; }

    /** Both ends, in any order. */
    public void setEnds(int a, int b) { set(new Range(Math.min(a, b), Math.max(a, b))); }

    /** Reads "low-high"; anything else leaves the value alone. */
    public boolean parse(String text) {
        String[] ends = text.split("-", -1);
        if (ends.length != 2 || !ends[0].matches("\\d{1,9}") || !ends[1].matches("\\d{1,9}")) return false;
        setEnds(Integer.parseInt(ends[0]), Integer.parseInt(ends[1]));
        return true;
    }

    public String display() { return value.low + " - " + value.high + suffix; }

    @Override public JsonElement save() {
        JsonArray a = new JsonArray();
        a.add(value.low);
        a.add(value.high);
        return a;
    }
    @Override public void load(JsonElement e) {
        // Delays used to be one number of ticks, up to 40.
        if (e != null && e.isJsonPrimitive() && e.getAsDouble() <= 40) setEnds(e.getAsInt() * 50, e.getAsInt() * 50);
        if (e != null && e.isJsonArray() && e.getAsJsonArray().size() == 2)
            set(new Range(e.getAsJsonArray().get(0).getAsInt(), e.getAsJsonArray().get(1).getAsInt()));
    }
}
