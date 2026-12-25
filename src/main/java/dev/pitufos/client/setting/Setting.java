package dev.pitufos.client.setting;

import com.google.gson.JsonElement;
import java.util.function.BooleanSupplier;

/** Base class for every configurable value of a module. */
public abstract class Setting<T> {
    public final String name;
    public final String displayName;
    public String description = "";
    protected T value;
    private final T defaultValue;
    private BooleanSupplier visible = () -> true;

    protected Setting(String name, T defaultValue) {
        this.name = name;
        this.displayName = name.replaceAll("([a-z])([A-Z])", "$1 $2");
        this.value = defaultValue;
        this.defaultValue = defaultValue;
    }

    public T get() { return value; }
    public void set(T v) { this.value = v; }
    public T getDefault() { return defaultValue; }
    public void reset() { this.value = defaultValue; }

    @SuppressWarnings("unchecked")
    public <S extends Setting<T>> S desc(String d) { this.description = d; return (S) this; }

    @SuppressWarnings("unchecked")
    public <S extends Setting<T>> S visibleWhen(BooleanSupplier s) { this.visible = s; return (S) this; }

    public boolean isVisible() { return visible.getAsBoolean(); }

    public abstract JsonElement save();
    public abstract void load(JsonElement e);
}
