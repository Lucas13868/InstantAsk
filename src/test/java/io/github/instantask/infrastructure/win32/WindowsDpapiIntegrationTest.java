package io.github.instantask.infrastructure.win32;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.instantask.domain.model.ProviderId;
import io.github.instantask.domain.port.SecretStoreException;
import io.github.instantask.infrastructure.persistence.SqliteDatabase;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

@EnabledOnOs(OS.WINDOWS)
class WindowsDpapiIntegrationTest {

    private static final Clock FIXED_CLOCK =
            Clock.fixed(Instant.parse("2026-06-01T10:00:00Z"), ZoneOffset.UTC);

    @Test
    void roundTripsRealWindowsDpapiSecretsAcrossSqliteReopen(@TempDir Path tempDir) {
        Path dbFile = tempDir.resolve("instantask.db");
        String openAiKey = "sk-proj-real-dpapi-test-αβγ-1234567890";
        String openRouterKey = "sk-or-v1-real-dpapi-test-9876543210";
        WindowsDpapiDataProtector protector = new WindowsDpapiDataProtector();

        try (SqliteDatabase db = SqliteDatabase.openFile(dbFile, FIXED_CLOCK)) {
            DpapiSecretStore store = new DpapiSecretStore(db, protector, FIXED_CLOCK);
            store.saveApiKey(ProviderId.OPENAI, openAiKey);
            store.saveApiKey(ProviderId.OPENROUTER, openRouterKey);

            String rawStored = db.execute(conn -> {
                try (PreparedStatement ps = conn.prepareStatement(
                        "SELECT encrypted_value FROM secrets WHERE provider_id = ?")) {
                    ps.setString(1, ProviderId.OPENAI.id());
                    try (ResultSet rs = ps.executeQuery()) {
                        assertThat(rs.next()).isTrue();
                        return rs.getString("encrypted_value");
                    }
                }
            });
            assertThat(rawStored).isNotBlank();
            assertThat(rawStored).doesNotContain(openAiKey);
        }

        try (SqliteDatabase reopened = SqliteDatabase.openFile(dbFile, FIXED_CLOCK)) {
            DpapiSecretStore store = new DpapiSecretStore(reopened, protector, FIXED_CLOCK);
            assertThat(store.getApiKey(ProviderId.OPENAI)).contains(openAiKey);
            assertThat(store.getApiKey(ProviderId.OPENROUTER)).contains(openRouterKey);
        }
    }

    @Test
    void failsCleanlyWhenUnprotectingCorruptedBytes() {
        WindowsDpapiDataProtector protector = new WindowsDpapiDataProtector();
        byte[] garbage = "not-a-dpapi-blob".getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> protector.unprotect(garbage))
                .isInstanceOf(SecretStoreException.class);
    }

    @Test
    void failsCleanlyThroughSecretStoreWhenStoredBase64ContainsCorruptedDpapiBlob() {
        WindowsDpapiDataProtector protector = new WindowsDpapiDataProtector();
        String corruptedBase64 = Base64.getEncoder()
                .encodeToString("corrupted-dpapi-payload".getBytes(StandardCharsets.UTF_8));

        try (SqliteDatabase db = SqliteDatabase.openInMemory(FIXED_CLOCK)) {
            db.execute(conn -> {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO secrets (provider_id, encrypted_value, updated_at) VALUES (?, ?, ?)")) {
                    ps.setString(1, ProviderId.OPENAI.id());
                    ps.setString(2, corruptedBase64);
                    ps.setLong(3, FIXED_CLOCK.millis());
                    ps.executeUpdate();
                }
                return null;
            });

            DpapiSecretStore store = new DpapiSecretStore(db, protector, FIXED_CLOCK);
            assertThat(store.hasApiKey(ProviderId.OPENAI)).isTrue();
            assertThatThrownBy(() -> store.getApiKey(ProviderId.OPENAI))
                    .isInstanceOf(SecretStoreException.class)
                    .hasMessageNotContaining(corruptedBase64);
        }
    }
}
