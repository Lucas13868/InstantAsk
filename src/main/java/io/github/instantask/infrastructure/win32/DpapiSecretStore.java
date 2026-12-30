package io.github.instantask.infrastructure.win32;

import io.github.instantask.domain.model.ProviderId;
import io.github.instantask.domain.port.SecretStore;
import io.github.instantask.domain.port.SecretStoreException;
import io.github.instantask.infrastructure.persistence.SqliteDatabase;
import java.nio.charset.StandardCharsets;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Clock;
import java.util.Arrays;
import java.util.Base64;
import java.util.Objects;
import java.util.Optional;

public final class DpapiSecretStore implements SecretStore {

    private static final String SQL_UPSERT = """
            INSERT INTO secrets (provider_id, encrypted_value, updated_at)
            VALUES (?, ?, ?)
            ON CONFLICT(provider_id) DO UPDATE SET
                encrypted_value = excluded.encrypted_value,
                updated_at = excluded.updated_at
            """;

    private static final String SQL_SELECT = "SELECT encrypted_value FROM secrets WHERE provider_id = ?";
    private static final String SQL_DELETE = "DELETE FROM secrets WHERE provider_id = ?";
    private static final String SQL_EXISTS = "SELECT 1 FROM secrets WHERE provider_id = ?";

    private final SqliteDatabase database;
    private final DataProtector dataProtector;
    private final Clock clock;

    public DpapiSecretStore(SqliteDatabase database, DataProtector dataProtector, Clock clock) {
        this.database = Objects.requireNonNull(database, "database must not be null");
        this.dataProtector = Objects.requireNonNull(dataProtector, "dataProtector must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Override
    public void saveApiKey(ProviderId providerId, String apiKey) {
        Objects.requireNonNull(providerId, "providerId must not be null");
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalArgumentException("API key must not be null or blank");
        }

        byte[] plaintextBytes = apiKey.trim().getBytes(StandardCharsets.UTF_8);
        String encodedCiphertext;
        try {
            byte[] protectedBytes = dataProtector.protect(plaintextBytes);
            encodedCiphertext = Base64.getEncoder().encodeToString(protectedBytes);
        } catch (SecretStoreException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new SecretStoreException("Failed to protect API key for provider: " + providerId.id(), e);
        } finally {
            Arrays.fill(plaintextBytes, (byte) 0);
        }

        database.execute(conn -> {
            try (PreparedStatement ps = conn.prepareStatement(SQL_UPSERT)) {
                ps.setString(1, providerId.id());
                ps.setString(2, encodedCiphertext);
                ps.setLong(3, clock.millis());
                ps.executeUpdate();
            }
            return null;
        });
    }

    @Override
    public Optional<String> getApiKey(ProviderId providerId) {
        Objects.requireNonNull(providerId, "providerId must not be null");

        Optional<String> encodedOpt = database.execute(conn -> {
            try (PreparedStatement ps = conn.prepareStatement(SQL_SELECT)) {
                ps.setString(1, providerId.id());
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        return Optional.ofNullable(rs.getString("encrypted_value"));
                    }
                    return Optional.empty();
                }
            }
        });

        if (encodedOpt.isEmpty()) {
            return Optional.empty();
        }

        byte[] ciphertext;
        try {
            ciphertext = Base64.getDecoder().decode(encodedOpt.get());
        } catch (IllegalArgumentException e) {
            throw new SecretStoreException(
                    "Stored secret encoding is corrupted for provider: " + providerId.id(), e);
        }

        byte[] plaintextBytes = null;
        try {
            plaintextBytes = dataProtector.unprotect(ciphertext);
            return Optional.of(new String(plaintextBytes, StandardCharsets.UTF_8));
        } catch (SecretStoreException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new SecretStoreException("Failed to unprotect API key for provider: " + providerId.id(), e);
        } finally {
            if (plaintextBytes != null) {
                Arrays.fill(plaintextBytes, (byte) 0);
            }
        }
    }

    @Override
    public void deleteApiKey(ProviderId providerId) {
        Objects.requireNonNull(providerId, "providerId must not be null");
        database.execute(conn -> {
            try (PreparedStatement ps = conn.prepareStatement(SQL_DELETE)) {
                ps.setString(1, providerId.id());
                ps.executeUpdate();
            }
            return null;
        });
    }

    @Override
    public boolean hasApiKey(ProviderId providerId) {
        Objects.requireNonNull(providerId, "providerId must not be null");
        return database.execute(conn -> {
            try (PreparedStatement ps = conn.prepareStatement(SQL_EXISTS)) {
                ps.setString(1, providerId.id());
                try (ResultSet rs = ps.executeQuery()) {
                    return rs.next();
                }
            }
        });
    }
}
