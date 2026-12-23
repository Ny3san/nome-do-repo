package dev.pitufos.client.module;

/** One entry per folder under {@code modules/}. */
public enum Category {
    COMBAT("Combat"), MOVEMENT("Movement"), MISC("Misc"), VISUAL("Visual"), DRDONUT("DrDonut");

    public final String label;
    Category(String label) { this.label = label; }
}
