package io.github.instantask.domain.model;

import java.util.Locale;

public enum ProfileIcon {
    BOOK("book"),
    CODE("code"),
    LANGUAGES("languages"),
    TERMINAL("terminal"),
    SEARCH("search"),
    LIGHTBULB("lightbulb"),
    MESSAGE("message"),
    WRENCH("wrench"),
    FILE_TEXT("file_text"),
    EYE("eye"),
    GLOBE("globe"),
    CHECK_CIRCLE("check_circle");

    private final String id;

    ProfileIcon(String id) {
        this.id = id;
    }

    public String id() {
        return id;
    }

    public static ProfileIcon fromId(String id) {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("Profile icon id must not be null or blank");
        }
        String normalized = id.trim().toLowerCase(Locale.ROOT);
        for (ProfileIcon icon : values()) {
            if (icon.id.equals(normalized)) {
                return icon;
            }
        }
        throw new IllegalArgumentException("Unknown profile icon id: " + id);
    }
}
