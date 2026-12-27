package io.github.instantask.domain.model;

import java.util.Locale;

public enum AppLocale {
    PT_BR("pt-BR", Locale.of("pt", "BR"), "pt_BR"),
    EN("en", Locale.ENGLISH, "en");

    private final String tag;
    private final Locale javaLocale;
    private final String bundleSuffix;

    AppLocale(String tag, Locale javaLocale, String bundleSuffix) {
        this.tag = tag;
        this.javaLocale = javaLocale;
        this.bundleSuffix = bundleSuffix;
    }

    public String tag() {
        return tag;
    }

    public Locale toJavaLocale() {
        return javaLocale;
    }

    public String bundleSuffix() {
        return bundleSuffix;
    }

    public static AppLocale fromLocale(Locale locale) {
        if (locale == null) {
            return EN;
        }
        if ("pt".equalsIgnoreCase(locale.getLanguage())) {
            return PT_BR;
        }
        return EN;
    }

    public static AppLocale fromTag(String tag) {
        if (tag == null) {
            return EN;
        }
        String normalized = tag.trim().replace('_', '-').toLowerCase(Locale.ROOT);
        if (normalized.isEmpty()) {
            return EN;
        }
        if (normalized.equals("pt") || normalized.startsWith("pt-")) {
            return PT_BR;
        }
        return EN;
    }
}
