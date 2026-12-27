package io.github.instantask.ui.theme;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class ThemePaletteTest {

    private static final Pattern HEX_COLOR = Pattern.compile("^#[0-9A-Fa-f]{6}$");

    @Test
    void exposesExactDesignSystemPaletteTokens() {
        assertThat(ThemePalette.BG_CANVAS).isEqualTo("#141417");
        assertThat(ThemePalette.BG_SURFACE).isEqualTo("#1B1B1F");
        assertThat(ThemePalette.BG_ELEVATED).isEqualTo("#232329");
        assertThat(ThemePalette.BORDER_SUBTLE).isEqualTo("#2C2C34");
        assertThat(ThemePalette.BORDER_FOCUS).isEqualTo("#4B7BF5");
        assertThat(ThemePalette.TEXT_PRIMARY).isEqualTo("#E4E4E8");
        assertThat(ThemePalette.TEXT_SECONDARY).isEqualTo("#9A9AA6");
        assertThat(ThemePalette.TEXT_MUTED).isEqualTo("#6B6B76");
        assertThat(ThemePalette.ACCENT).isEqualTo("#4B7BF5");
        assertThat(ThemePalette.ACCENT_HOVER).isEqualTo("#5E8AF7");
        assertThat(ThemePalette.DANGER).isEqualTo("#E05252");
        assertThat(ThemePalette.WARNING).isEqualTo("#D99B38");
        assertThat(ThemePalette.SUCCESS).isEqualTo("#3FB978");
    }

    @Test
    void exposesEightDistinctUnmodifiableCuratedProfileColors() {
        List<String> colors = ThemePalette.PROFILE_COLORS;

        assertThat(colors)
                .hasSize(8)
                .doesNotHaveDuplicates()
                .allMatch(color -> HEX_COLOR.matcher(color).matches())
                .containsExactly(
                        "#4B7BF5",
                        "#3FB978",
                        "#D99B38",
                        "#E06C75",
                        "#2AA198",
                        "#8E7CC3",
                        "#C678DD",
                        "#7F8C9B"
                );

        assertThatThrownBy(() -> colors.add("#000000"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void darkThemeStylesheetExistsAndDeclaresAllDesignSystemTokens() throws IOException {
        assertThat(ThemePalette.STYLESHEET_PATH).isEqualTo("/css/dark-theme.css");

        try (InputStream stream = ThemePalette.class.getResourceAsStream(ThemePalette.STYLESHEET_PATH)) {
            assertThat(stream)
                    .as("Stylesheet resource %s should exist on classpath", ThemePalette.STYLESHEET_PATH)
                    .isNotNull();

            String css = new String(stream.readAllBytes(), StandardCharsets.UTF_8);

            assertThat(css)
                    .contains("-bg-canvas: #141417;")
                    .contains("-bg-surface: #1B1B1F;")
                    .contains("-bg-elevated: #232329;")
                    .contains("-border-subtle: #2C2C34;")
                    .contains("-border-focus: #4B7BF5;")
                    .contains("-text-primary: #E4E4E8;")
                    .contains("-text-secondary: #9A9AA6;")
                    .contains("-text-muted: #6B6B76;")
                    .contains("-accent: #4B7BF5;")
                    .contains("-accent-hover: #5E8AF7;")
                    .contains("-danger: #E05252;")
                    .contains("-warning: #D99B38;")
                    .contains("-success: #3FB978;")
                    .doesNotContain("✨");
        }
    }
}
