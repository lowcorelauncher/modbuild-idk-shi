package dev.lowcore.core;

public enum Category {
    PERFORMANCE("Optimize"),
    VISUALS("Visuals"),
    HUD("HUD"),
    COMBAT("PvP"),
    UTILITY("Utility");

    public final String label;

    Category(String label) {
        this.label = label;
    }
}
