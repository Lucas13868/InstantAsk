package io.github.instantask.domain.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class DomainModelsTest {

    @Test
    void parsesProviderIdWheelModeAndProfileIconCaseInsensitively() {
        assertThat(ProviderId.fromId("openai")).isEqualTo(ProviderId.OPENAI);
        assertThat(ProviderId.fromId("  OpenRouter ")).isEqualTo(ProviderId.OPENROUTER);
        assertThatThrownBy(() -> ProviderId.fromId("anthropic")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ProviderId.fromId("  ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ProviderId.fromId(null)).isInstanceOf(IllegalArgumentException.class);

        assertThat(WheelMode.fromId("hold_and_release")).isEqualTo(WheelMode.HOLD_AND_RELEASE);
        assertThat(WheelMode.fromId("PRESS_AND_CLICK")).isEqualTo(WheelMode.PRESS_AND_CLICK);
        assertThatThrownBy(() -> WheelMode.fromId("unknown")).isInstanceOf(IllegalArgumentException.class);

        assertThat(ProfileIcon.fromId("book")).isEqualTo(ProfileIcon.BOOK);
        assertThat(ProfileIcon.fromId("  FILE_TEXT ")).isEqualTo(ProfileIcon.FILE_TEXT);
        assertThatThrownBy(() -> ProfileIcon.fromId("sparkle")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void validatesAndNormalizesProfileDraftAndProfile() {
        ProfileDraft draft = new ProfileDraft(
                "  Explain Code  ",
                ProfileIcon.CODE,
                " #3fb978 ",
                null,
                "  Explain this code clearly.  ");

        assertThat(draft.name()).isEqualTo("Explain Code");
        assertThat(draft.color()).isEqualTo("#3FB978");
        assertThat(draft.personality()).isEmpty();
        assertThat(draft.instruction()).isEqualTo("Explain this code clearly.");

        UUID id = UUID.fromString("019415a0-1234-7abc-8def-0123456789ab");
        Instant now = Instant.parse("2026-01-01T12:00:00Z");
        Profile profile = new Profile(
                id,
                "  Translator  ",
                ProfileIcon.LANGUAGES,
                "#2aa198",
                "   ",
                "Translate to Portuguese.",
                0,
                now,
                now);

        assertThat(profile.name()).isEqualTo("Translator");
        assertThat(profile.color()).isEqualTo("#2AA198");
        assertThat(profile.personality()).isEmpty();
        assertThat(profile.instruction()).isEqualTo("Translate to Portuguese.");

        // Exact inclusive length boundaries must be accepted (no off-by-one)
        String maxName = "N".repeat(ProfileDraft.MAX_NAME_LENGTH);
        String maxText = "T".repeat(ProfileDraft.MAX_TEXT_LENGTH);
        ProfileDraft maxDraft = new ProfileDraft(maxName, ProfileIcon.BOOK, "#000000", maxText, maxText);
        assertThat(maxDraft.name()).hasSize(80);
        assertThat(maxDraft.personality()).hasSize(4000);
        assertThat(maxDraft.instruction()).hasSize(4000);
    }

    @Test
    void rejectsInvalidProfileAndDraftFields() {
        Instant now = Instant.parse("2026-01-01T12:00:00Z");
        UUID id = UUID.fromString("019415a0-1234-7abc-8def-0123456789ab");

        assertThatThrownBy(() -> new ProfileDraft(null, ProfileIcon.BOOK, "#4B7BF5", "", "Instruction"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ProfileDraft("  ", ProfileIcon.BOOK, "#4B7BF5", "", "Instruction"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ProfileDraft("A".repeat(81), ProfileIcon.BOOK, "#4B7BF5", "", "Instruction"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ProfileDraft("Name", null, "#4B7BF5", "", "Instruction"))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new ProfileDraft("Name", ProfileIcon.BOOK, null, "", "Instruction"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ProfileDraft("Name", ProfileIcon.BOOK, "", "", "Instruction"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ProfileDraft("Name", ProfileIcon.BOOK, "4B7BF5", "", "Instruction"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ProfileDraft("Name", ProfileIcon.BOOK, "#FFF", "", "Instruction"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ProfileDraft("Name", ProfileIcon.BOOK, "#11223344", "", "Instruction"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ProfileDraft("Name", ProfileIcon.BOOK, "#GGGGGG", "", "Instruction"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ProfileDraft("Name", ProfileIcon.BOOK, "#4B7BF5", "", null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ProfileDraft("Name", ProfileIcon.BOOK, "#4B7BF5", "", "   "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ProfileDraft("Name", ProfileIcon.BOOK, "#4B7BF5", "P".repeat(4001), "Instruction"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ProfileDraft("Name", ProfileIcon.BOOK, "#4B7BF5", "", "I".repeat(4001)))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> new Profile(id, "Name", ProfileIcon.BOOK, "#4B7BF5", "", "Inst", -1, now, now))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Profile(null, "Name", ProfileIcon.BOOK, "#4B7BF5", "", "Inst", 0, now, now))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void buildsDefaultAppSettingsAndSupportsPerProviderModelsAndValidation() {
        AppSettings defaults = AppSettings.defaults(AppLocale.PT_BR);

        assertThat(defaults.activeProvider()).isEqualTo(ProviderId.OPENAI);
        assertThat(defaults.modelsByProvider()).isEmpty();
        assertThat(defaults.activeModel()).isEmpty();
        assertThat(defaults.activeProfileId()).isNull();
        assertThat(defaults.activeProfileIdOptional()).isEmpty();
        assertThat(defaults.locale()).isEqualTo(AppLocale.PT_BR);
        assertThat(defaults.captureHotkey()).isEqualTo("Ctrl+Shift+A");
        assertThat(defaults.wheelHotkey()).isEqualTo("Alt+Q");
        assertThat(defaults.wheelMode()).isEqualTo(WheelMode.HOLD_AND_RELEASE);
        assertThat(defaults.pinBubbleByDefault()).isTrue();
        assertThat(defaults.historyRetentionDays()).isEqualTo(14);
        assertThat(defaults.saveHistoryImages()).isTrue();
        assertThat(defaults.startWithWindows()).isFalse();

        UUID activeProfileId = UUID.fromString("019415a0-1234-7abc-8def-0123456789ab");
        AppSettings updated = defaults
                .withModel(ProviderId.OPENAI, "  gpt-4o-mini  ")
                .withModel(ProviderId.OPENROUTER, "anthropic/claude-sonnet-4")
                .withActiveProvider(ProviderId.OPENROUTER)
                .withActiveProfileId(activeProfileId)
                .withLocale(AppLocale.EN);

        assertThat(updated.modelFor(ProviderId.OPENAI)).contains("gpt-4o-mini");
        assertThat(updated.modelFor(ProviderId.OPENROUTER)).contains("anthropic/claude-sonnet-4");
        assertThat(updated.activeModel()).contains("anthropic/claude-sonnet-4");
        assertThat(updated.activeProfileIdOptional()).contains(activeProfileId);
        assertThat(updated.locale()).isEqualTo(AppLocale.EN);

        AppSettings clearedModel = updated.withModel(ProviderId.OPENROUTER, "   ");
        assertThat(clearedModel.modelFor(ProviderId.OPENROUTER)).isEmpty();
        assertThat(clearedModel.modelFor(ProviderId.OPENAI)).contains("gpt-4o-mini");

        // Defensive immutability of modelsByProvider map (both external mutation and returned map)
        Map<ProviderId, String> mutable = new HashMap<>();
        mutable.put(ProviderId.OPENAI, "  gpt-4.1  ");
        mutable.put(ProviderId.OPENROUTER, "   ");
        AppSettings immutableCheck = new AppSettings(
                ProviderId.OPENAI, mutable, null, AppLocale.EN,
                "  Ctrl+Shift+A  ", "  Alt+Q  ", WheelMode.HOLD_AND_RELEASE,
                true, 1, true, false);
        mutable.put(ProviderId.OPENROUTER, "mutated");
        assertThat(immutableCheck.modelFor(ProviderId.OPENAI)).contains("gpt-4.1");
        assertThat(immutableCheck.modelFor(ProviderId.OPENROUTER)).isEmpty();
        assertThat(immutableCheck.captureHotkey()).isEqualTo("Ctrl+Shift+A");
        assertThat(immutableCheck.wheelHotkey()).isEqualTo("Alt+Q");
        assertThat(immutableCheck.historyRetentionDays()).isEqualTo(1);
        assertThatThrownBy(() -> immutableCheck.modelsByProvider().put(ProviderId.OPENROUTER, "x"))
                .isInstanceOf(UnsupportedOperationException.class);

        // Inclusive upper bound for retention days
        AppSettings maxRetention = new AppSettings(
                ProviderId.OPENAI, Map.of(), null, AppLocale.EN,
                "Ctrl+Shift+A", "Alt+Q", WheelMode.HOLD_AND_RELEASE,
                true, 365, true, false);
        assertThat(maxRetention.historyRetentionDays()).isEqualTo(365);

        // Null key in modelsByProvider rejected
        Map<ProviderId, String> nullKeyMap = new HashMap<>();
        nullKeyMap.put(null, "gpt-4o");
        assertThatThrownBy(() -> new AppSettings(
                ProviderId.OPENAI, nullKeyMap, null, AppLocale.EN,
                "Ctrl+Shift+A", "Alt+Q", WheelMode.HOLD_AND_RELEASE,
                true, 14, true, false))
                .isInstanceOf(NullPointerException.class);

        // Retention bounds & blank/null hotkeys
        assertThatThrownBy(() -> new AppSettings(
                ProviderId.OPENAI, Map.of(), null, AppLocale.EN,
                "Ctrl+Shift+A", "Alt+Q", WheelMode.HOLD_AND_RELEASE,
                true, 0, true, false))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AppSettings(
                ProviderId.OPENAI, Map.of(), null, AppLocale.EN,
                "Ctrl+Shift+A", "Alt+Q", WheelMode.HOLD_AND_RELEASE,
                true, 366, true, false))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AppSettings(
                ProviderId.OPENAI, Map.of(), null, AppLocale.EN,
                "  ", "Alt+Q", WheelMode.HOLD_AND_RELEASE,
                true, 14, true, false))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AppSettings(
                ProviderId.OPENAI, Map.of(), null, AppLocale.EN,
                "Ctrl+Shift+A", "   ", WheelMode.HOLD_AND_RELEASE,
                true, 14, true, false))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AppSettings(
                ProviderId.OPENAI, Map.of(), null, AppLocale.EN,
                null, "Alt+Q", WheelMode.HOLD_AND_RELEASE,
                true, 14, true, false))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
