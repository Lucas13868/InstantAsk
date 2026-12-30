package io.github.instantask.domain.model;

import java.util.Locale;

public enum WheelMode {
    HOLD_AND_RELEASE("hold_and_release"),
    PRESS_AND_CLICK("press_and_click");

    private final String id;

    WheelMode(String id) {
        this.id = id;
    }

    public String id() {
        return id;
    }

    public static WheelMode fromId(String id) {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("Wheel mode id must not be null or blank");
        }
        String normalized = id.trim().toLowerCase(Locale.ROOT);
        for (WheelMode mode : values()) {
            if (mode.id.equals(normalized)) {
                return mode;
            }
        }
        throw new IllegalArgumentException("Unknown wheel mode id: " + id);
    }
}
