package io.github.instantask.infrastructure.win32;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.instantask.domain.model.ProviderId;
import io.github.instantask.domain.port.SecretStoreException;
import io.github.instantask.infrastructure.persistence.SqliteDatabase;
import java.nio.charset.StandardCharsets;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import org.junit.jupiter.api.Test;

class DpapiSecretStoreTest {

    private static final Clock FIXED_CLOCK =
            Clock.fixed(Instant.parse("2026-06-01T10:00:00Z"), ZoneOffset.UTC);

    private static final DataProtector REVERSIBLE_FAKE_PROTECTOR = new DataProtector() {
        @Override
        public byte[] protect(byte[] plaintext) {
            byte[] out = new byte[plaintext.length];
            for (int i = 0; i < plaintext.length; i++) {
                out[i] = (byte) (plaintext[i] ^ 0x5A);
            }
            return out;
        }

        @Override
        public byte[] unprotect(byte[] ciphertext) {
            return protect(ciphertext);
        }
    };

    @Test
    void savesReadsUpdatesAndDeletesProviderKeysIndependentlyWithoutStoringPlaintext() {
        String openAiKey = "sk-proj-secret-openai-12345";
        String openRouterKey = "sk-or-v1-secret-openrouter-98765";

        try (SqliteDatabase db = SqliteDatabase.openInMemory(FIXED_CLOCK)) {
            DpapiSecretStore store = new DpapiSecretStore(db, REVERSIBLE_FAKE_PROTECTOR, FIXED_CLOCK);

            assertThat(store.hasApiKey(ProviderId.OPENAI)).isFalse();
            assertThat(store.getApiKey(ProviderId.OPENAI)).isEmpty();

            store.saveApiKey(ProviderId.OPENAI, "  " + openAiKey + "  ");
            store.saveApiKey(ProviderId.OPENROUTER, openRouterKey);

            assertThat(store.hasApiKey(ProviderId.OPENAI)).isTrue();
            assertThat(store.hasApiKey(ProviderId.OPENROUTER)).isTrue();
            assertThat(store.getApiKey(ProviderId.OPENAI)).contains(openAiKey);
            assertThat(store.getApiKey(ProviderId.OPENROUTER)).contains(openRouterKey);

            // Raw DB value must not contain plaintext key
            String storedCiphertext = db.execute(conn -> {
                try (PreparedStatement ps = conn.prepareStatement(
                        "SELECT encrypted_value FROM secrets WHERE provider_id = ?")) {
                    ps.setString(1, ProviderId.OPENAI.id());
                    try (ResultSet rs = ps.executeQuery()) {
                        assertThat(rs.next()).isTrue();
                        return rs.getString("encrypted_value");
                    }
                }
            });
            assertThat(storedCiphertext).doesNotContain(openAiKey);

            // Update OpenAI key only
            String rotatedKey = "sk-proj-rotated-openai-99999";
            store.saveApiKey(ProviderId.OPENAI, rotatedKey);
            assertThat(store.getApiKey(ProviderId.OPENAI)).contains(rotatedKey);
            assertThat(store.getApiKey(ProviderId.OPENROUTER)).contains(openRouterKey);

            // Delete OpenAI key (idempotent) without touching OpenRouter
            store.deleteApiKey(ProviderId.OPENAI);
            store.deleteApiKey(ProviderId.OPENAI);
            assertThat(store.hasApiKey(ProviderId.OPENAI)).isFalse();
            assertThat(store.getApiKey(ProviderId.OPENAI)).isEmpty();
            assertThat(store.getApiKey(ProviderId.OPENROUTER)).contains(openRouterKey);
        }
    }

    @Test
    void rejectsInvalidArgumentsAndThrowsSecretStoreExceptionOnCorruptedStoredData() {
        try (SqliteDatabase db = SqliteDatabase.openInMemory(FIXED_CLOCK)) {
            DpapiSecretStore store = new DpapiSecretStore(db, REVERSIBLE_FAKE_PROTECTOR, FIXED_CLOCK);

            assertThatThrownBy(() -> store.saveApiKey(null, "sk-123"))
                    .isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> store.saveApiKey(ProviderId.OPENAI, null))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> store.saveApiKey(ProviderId.OPENAI, "   "))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> store.getApiKey(null))
                    .isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> store.deleteApiKey(null))
                    .isInstanceOf(NullPointerException.class);
            assertThatThrownBy(() -> store.hasApiKey(null))
                    .isInstanceOf(NullPointerException.class);

            // Corrupt Base64 in DB directly
            db.execute(conn -> {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO secrets (provider_id, encrypted_value, updated_at) VALUES (?, ?, ?)")) {
                    ps.setString(1, ProviderId.OPENAI.id());
                    ps.setString(2, "!!!not-valid-base64!!!");
                    ps.setLong(3, FIXED_CLOCK.millis());
                    ps.executeUpdate();
                }
                return null;
            });

            assertThatThrownBy(() -> store.getApiKey(ProviderId.OPENAI))
                    .isInstanceOf(SecretStoreException.class)
                    .hasMessageNotContaining("!!!not-valid-base64!!!");
        }
    }

    @Test
    void wrapsDataProtectorFailuresOnSaveAndReadWithoutLeakingSecretOrPersistingPartialData() {
        String sensitiveKey = "sk-top-secret-do-not-leak";
        DataProtector runtimeFailingProtector = new DataProtector() {
            @Override
            public byte[] protect(byte[] plaintext) {
                throw new IllegalStateException("Simulated Win32 error 5");
            }

            @Override
            public byte[] unprotect(byte[] ciphertext) {
                throw new IllegalStateException("Simulated Win32 decrypt error");
            }
        };
        DataProtector secretExceptionProtector = new DataProtector() {
            @Override
            public byte[] protect(byte[] plaintext) {
                throw new SecretStoreException("DPAPI protect failed");
            }

            @Override
            public byte[] unprotect(byte[] ciphertext) {
                throw new SecretStoreException("DPAPI unprotect failed");
            }
        };

        try (SqliteDatabase db = SqliteDatabase.openInMemory(FIXED_CLOCK)) {
            DpapiSecretStore runtimeFailingStore = new DpapiSecretStore(db, runtimeFailingProtector, FIXED_CLOCK);
            DpapiSecretStore secretFailingStore = new DpapiSecretStore(db, secretExceptionProtector, FIXED_CLOCK);

            // RuntimeException during protect must be wrapped in SecretStoreException and persist nothing
            assertThatThrownBy(() -> runtimeFailingStore.saveApiKey(ProviderId.OPENAI, sensitiveKey))
                    .isInstanceOf(SecretStoreException.class)
                    .hasMessageContaining(ProviderId.OPENAI.id())
                    .hasMessageNotContaining(sensitiveKey)
                    .hasCauseInstanceOf(IllegalStateException.class);
            assertThat(runtimeFailingStore.hasApiKey(ProviderId.OPENAI)).isFalse();

            // SecretStoreException during protect must propagate cleanly and persist nothing
            assertThatThrownBy(() -> secretFailingStore.saveApiKey(ProviderId.OPENAI, sensitiveKey))
                    .isInstanceOf(SecretStoreException.class)
                    .hasMessageNotContaining(sensitiveKey);
            assertThat(secretFailingStore.hasApiKey(ProviderId.OPENAI)).isFalse();

            // Store valid Base64 bytes representing a secret unreadable by the current user/machine
            String validBase64Blob = Base64.getEncoder()
                    .encodeToString("foreign-user-dpapi-blob".getBytes(StandardCharsets.UTF_8));
            db.execute(conn -> {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO secrets (provider_id, encrypted_value, updated_at) VALUES (?, ?, ?)")) {
                    ps.setString(1, ProviderId.OPENROUTER.id());
                    ps.setString(2, validBase64Blob);
                    ps.setLong(3, FIXED_CLOCK.millis());
                    ps.executeUpdate();
                }
                return null;
            });

            assertThatThrownBy(() -> runtimeFailingStore.getApiKey(ProviderId.OPENROUTER))
                    .isInstanceOf(SecretStoreException.class)
                    .hasMessageContaining(ProviderId.OPENROUTER.id())
                    .hasMessageNotContaining(validBase64Blob)
                    .hasCauseInstanceOf(IllegalStateException.class);

            assertThatThrownBy(() -> secretFailingStore.getApiKey(ProviderId.OPENROUTER))
                    .isInstanceOf(SecretStoreException.class)
                    .hasMessageNotContaining(validBase64Blob);
        }
    }

    @Test
    void hasApiKeyChecksPresenceWithoutCallingDataProtectorUnprotect() {
        DataProtector forbidUnprotectProtector = new DataProtector() {
            @Override
            public byte[] protect(byte[] plaintext) {
                return REVERSIBLE_FAKE_PROTECTOR.protect(plaintext);
            }

            @Override
            public byte[] unprotect(byte[] ciphertext) {
                throw new AssertionError("hasApiKey must not invoke unprotect()");
            }
        };

        try (SqliteDatabase db = SqliteDatabase.openInMemory(FIXED_CLOCK)) {
            DpapiSecretStore store = new DpapiSecretStore(db, forbidUnprotectProtector, FIXED_CLOCK);
            store.saveApiKey(ProviderId.OPENAI, "sk-presence-check-only");

            assertThat(store.hasApiKey(ProviderId.OPENAI)).isTrue();
            assertThat(store.hasApiKey(ProviderId.OPENROUTER)).isFalse();
        }
    }
}
