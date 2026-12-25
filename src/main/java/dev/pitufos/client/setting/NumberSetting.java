package dev.pitufos.client.setting;

import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;

public class NumberSetting extends Setting<Double> {
    public final double min, max, step;
    public String suffix = "";

    public NumberSetting(String name, double def, double min, double max, double step) {
        super(name, def);
        this.min = min; this.max = max; this.step = step;
    }

    public NumberSetting suffix(String s) { this.suffix = s; return this; }
    public double dbl() { return value; }
    public float flt() { return value.floatValue(); }
    public int intValue() { return (int) Math.round(value); }

    @Override public void set(Double v) {
        double c = Math.max(min, Math.min(max, v));
        if (step > 0) c = Math.round(c / step) * step;
        // avoid 0.30000000000000004 style noise
        value = Math.round(c * 10000.0) / 10000.0;
    }

    /** Position of the value in [0,1]. */
    public double progress() { return (value - min) / (max - min); }
    public void setProgress(double p) { set(min + (max - min) * Math.max(0, Math.min(1, p))); }

    public String digits() { return java.math.BigDecimal.valueOf(value).stripTrailingZeros().toPlainString(); }

    public String display() { return digits() + suffix; }

    public boolean parse(String text) {
        if (!text.matches("-?(?:\\d+[.,]?\\d*|[.,]\\d+)")) return false;
        double number = Double.parseDouble(text.replace(',', '.'));
        if (!Double.isFinite(number)) return false;
        set(number);
        return true;
    }

    @Override public JsonElement save() { return new JsonPrimitive(value); }
    @Override public void load(JsonElement e) { if (e != null && e.isJsonPrimitive()) set(e.getAsDouble()); }
}
