package io.github.instantask.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.instantask.domain.port.PersistenceException;
import io.github.instantask.domain.service.UuidBytes;
import io.github.instantask.domain.service.UuidV7Generator;
import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SqliteDatabaseMigrationTest {

    private static final Clock FIXED_CLOCK =
            Clock.fixed(Instant.parse("2026-06-01T10:00:00Z"), ZoneOffset.UTC);

    @Test
    void enablesWalAndForeignKeysAndCreatesAllV1TablesIdempotently(@TempDir Path tempDir) {
        Path dbFile = tempDir.resolve("nested/instantask.db");

        try (SqliteDatabase db = SqliteDatabase.openFile(dbFile, FIXED_CLOCK)) {
            assertThat(dbFile).exists();

            String journalMode = db.execute(conn -> {
                try (PreparedStatement ps = conn.prepareStatement("PRAGMA journal_mode");
                     ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    return rs.getString(1);
                }
            });
            assertThat(journalMode).isEqualToIgnoringCase("wal");

            int foreignKeys = db.execute(conn -> {
                try (PreparedStatement ps = conn.prepareStatement("PRAGMA foreign_keys");
                     ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    return rs.getInt(1);
                }
            });
            assertThat(foreignKeys).isEqualTo(1);

            int busyTimeout = db.execute(conn -> {
                try (PreparedStatement ps = conn.prepareStatement("PRAGMA busy_timeout");
                     ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    return rs.getInt(1);
                }
            });
            assertThat(busyTimeout).isEqualTo(5_000);

            Set<String> tables = db.execute(conn -> {
                Set<String> names = new HashSet<>();
                try (PreparedStatement ps = conn.prepareStatement(
                        "SELECT name FROM sqlite_master WHERE type = 'table'");
                     ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        names.add(rs.getString(1));
                    }
                }
                return names;
            });

            assertThat(tables).contains(
                    "schema_migrations", "settings", "secrets", "profiles", "conversations", "messages");

            Set<String> indices = db.execute(conn -> {
                Set<String> names = new HashSet<>();
                try (PreparedStatement ps = conn.prepareStatement(
                        "SELECT name FROM sqlite_master WHERE type = 'index'");
                     ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        names.add(rs.getString(1));
                    }
                }
                return names;
            });

            assertThat(indices).contains("idx_conversations_expiry", "idx_messages_conversation");

            // Re-running migrations must be idempotent.
            DatabaseMigrator.migrate(db, FIXED_CLOCK);
            DatabaseMigrator.migrate(db, FIXED_CLOCK);

            int migrationCount = db.execute(conn -> {
                try (PreparedStatement ps = conn.prepareStatement("SELECT COUNT(*) FROM schema_migrations");
                     ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    return rs.getInt(1);
                }
            });
            assertThat(migrationCount).isEqualTo(1);
        }
    }

    @Test
    void enforces16ByteBlobConstraintOnPrimaryAndForeignKeys() {
        UuidV7Generator uuidGen = new UuidV7Generator(FIXED_CLOCK);
        UUID validConversationId = uuidGen.next();

        try (SqliteDatabase db = SqliteDatabase.openInMemory(FIXED_CLOCK)) {
            assertThatThrownBy(() -> db.execute(conn -> {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO profiles (id, name, icon, color, personality, instruction, sort_order, created_at, updated_at) "
                                + "VALUES (?, 'Bad', 'code', '#4B7BF5', '', 'Inst', 0, 1000, 1000)")) {
                    ps.setBytes(1, new byte[15]);
                    ps.executeUpdate();
                }
                return null;
            }))
                    .isInstanceOf(PersistenceException.class)
                    .hasCauseInstanceOf(SQLException.class)
                    .rootCause()
                    .message()
                    .containsIgnoringCase("CHECK constraint failed");

            // 16-char TEXT has length() == 16 in SQLite; typeof(id) = 'blob' must reject it.
            assertThatThrownBy(() -> db.execute(conn -> {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO profiles (id, name, icon, color, personality, instruction, sort_order, created_at, updated_at) "
                                + "VALUES (?, 'TextId', 'code', '#4B7BF5', '', 'Inst', 0, 1000, 1000)")) {
                    ps.setString(1, "0123456789abcdef");
                    ps.executeUpdate();
                }
                return null;
            }))
                    .isInstanceOf(PersistenceException.class)
                    .hasCauseInstanceOf(SQLException.class)
                    .rootCause()
                    .message()
                    .containsIgnoringCase("CHECK constraint failed");

            assertThatThrownBy(() -> db.execute(conn -> {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO conversations (id, profile_id, profile_name, provider_id, model_id, image_path, is_favorite, created_at, expires_at) "
                                + "VALUES (?, NULL, 'Test', 'openai', 'gpt-4o', NULL, 0, 1000, 2000)")) {
                    ps.setBytes(1, new byte[17]);
                    ps.executeUpdate();
                }
                return null;
            }))
                    .isInstanceOf(PersistenceException.class)
                    .hasCauseInstanceOf(SQLException.class)
                    .rootCause()
                    .message()
                    .containsIgnoringCase("CHECK constraint failed");

            assertThatThrownBy(() -> db.execute(conn -> {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO conversations (id, profile_id, profile_name, provider_id, model_id, image_path, is_favorite, created_at, expires_at) "
                                + "VALUES (?, ?, 'Test', 'openai', 'gpt-4o', NULL, 0, 1000, 2000)")) {
                    ps.setBytes(1, UuidBytes.toBytes(validConversationId));
                    ps.setBytes(2, new byte[15]);
                    ps.executeUpdate();
                }
                return null;
            }))
                    .isInstanceOf(PersistenceException.class)
                    .hasCauseInstanceOf(SQLException.class)
                    .rootCause()
                    .message()
                    .containsIgnoringCase("CHECK constraint failed");

            // Insert valid conversation to test messages BLOB(16) CHECK constraints
            db.execute(conn -> {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO conversations (id, profile_id, profile_name, provider_id, model_id, image_path, is_favorite, created_at, expires_at) "
                                + "VALUES (?, NULL, 'Test', 'openai', 'gpt-4o', NULL, 0, 1000, 2000)")) {
                    ps.setBytes(1, UuidBytes.toBytes(validConversationId));
                    ps.executeUpdate();
                }
                return null;
            });

            assertThatThrownBy(() -> db.execute(conn -> {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO messages (id, conversation_id, role, content, seq, created_at) "
                                + "VALUES (?, ?, 'USER', 'Hi', 1, 1000)")) {
                    ps.setBytes(1, new byte[15]);
                    ps.setBytes(2, UuidBytes.toBytes(validConversationId));
                    ps.executeUpdate();
                }
                return null;
            }))
                    .isInstanceOf(PersistenceException.class)
                    .hasCauseInstanceOf(SQLException.class)
                    .rootCause()
                    .message()
                    .containsIgnoringCase("CHECK constraint failed");

            assertThatThrownBy(() -> db.execute(conn -> {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO messages (id, conversation_id, role, content, seq, created_at) "
                                + "VALUES (?, ?, 'USER', 'Hi', 1, 1000)")) {
                    ps.setBytes(1, UuidBytes.toBytes(uuidGen.next()));
                    ps.setString(2, "0123456789abcdef");
                    ps.executeUpdate();
                }
                return null;
            }))
                    .isInstanceOf(PersistenceException.class)
                    .hasCauseInstanceOf(SQLException.class)
                    .rootCause()
                    .message()
                    .containsIgnoringCase("CHECK constraint failed");
        }
    }

    @Test
    void enforcesOnDeleteSetNullForConversationsAndOnDeleteCascadeForMessages() {
        UuidV7Generator uuidGen = new UuidV7Generator(FIXED_CLOCK);
        UUID profileId = uuidGen.next();
        UUID conversationId = uuidGen.next();
        UUID messageId = uuidGen.next();

        try (SqliteDatabase db = SqliteDatabase.openInMemory(FIXED_CLOCK)) {
            db.inTransaction(conn -> {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO profiles (id, name, icon, color, personality, instruction, sort_order, created_at, updated_at) "
                                + "VALUES (?, 'Explain Code', 'code', '#3FB978', '', 'Explain it', 0, 1000, 1000)")) {
                    ps.setBytes(1, UuidBytes.toBytes(profileId));
                    ps.executeUpdate();
                }
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO conversations (id, profile_id, profile_name, provider_id, model_id, image_path, is_favorite, created_at, expires_at) "
                                + "VALUES (?, ?, 'Explain Code', 'openai', 'gpt-4o', NULL, 1, 1000, 2000)")) {
                    ps.setBytes(1, UuidBytes.toBytes(conversationId));
                    ps.setBytes(2, UuidBytes.toBytes(profileId));
                    ps.executeUpdate();
                }
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO messages (id, conversation_id, role, content, seq, created_at) "
                                + "VALUES (?, ?, 'ASSISTANT', 'Answer', 1, 1000)")) {
                    ps.setBytes(1, UuidBytes.toBytes(messageId));
                    ps.setBytes(2, UuidBytes.toBytes(conversationId));
                    ps.executeUpdate();
                }
                return null;
            });

            // Deleting profile must preserve conversation and set profile_id = NULL.
            db.execute(conn -> {
                try (PreparedStatement ps = conn.prepareStatement("DELETE FROM profiles WHERE id = ?")) {
                    ps.setBytes(1, UuidBytes.toBytes(profileId));
                    ps.executeUpdate();
                }
                return null;
            });

            db.execute(conn -> {
                try (PreparedStatement ps = conn.prepareStatement(
                        "SELECT profile_id, profile_name, is_favorite FROM conversations WHERE id = ?")) {
                    ps.setBytes(1, UuidBytes.toBytes(conversationId));
                    try (ResultSet rs = ps.executeQuery()) {
                        assertThat(rs.next()).isTrue();
                        assertThat(rs.getBytes("profile_id")).isNull();
                        assertThat(rs.getString("profile_name")).isEqualTo("Explain Code");
                        assertThat(rs.getInt("is_favorite")).isEqualTo(1);
                    }
                }
                return null;
            });

            // Deleting conversation must cascade-delete messages.
            db.execute(conn -> {
                try (PreparedStatement ps = conn.prepareStatement("DELETE FROM conversations WHERE id = ?")) {
                    ps.setBytes(1, UuidBytes.toBytes(conversationId));
                    ps.executeUpdate();
                }
                return null;
            });

            int remainingMessages = db.execute(conn -> {
                try (PreparedStatement ps = conn.prepareStatement("SELECT COUNT(*) FROM messages");
                     ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    return rs.getInt(1);
                }
            });
            assertThat(remainingMessages).isZero();

            // Inserting orphan message must fail FK check.
            assertThatThrownBy(() -> db.execute(conn -> {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO messages (id, conversation_id, role, content, seq, created_at) "
                                + "VALUES (?, ?, 'USER', 'Orphan', 1, 1000)")) {
                    ps.setBytes(1, UuidBytes.toBytes(uuidGen.next()));
                    ps.setBytes(2, UuidBytes.toBytes(uuidGen.next()));
                    ps.executeUpdate();
                }
                return null;
            }))
                    .isInstanceOf(PersistenceException.class)
                    .hasCauseInstanceOf(SQLException.class)
                    .rootCause()
                    .message()
                    .containsIgnoringCase("FOREIGN KEY constraint failed");
        }
    }

    @Test
    void rollsBackTransactionsOnRuntimeAndSqlFailuresAndRejectsClosedDatabase() {
        SqliteDatabase db = SqliteDatabase.openInMemory(FIXED_CLOCK);
        try {
            // RuntimeException mid-transaction must roll back prior writes
            assertThatThrownBy(() -> db.inTransaction(conn -> {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO settings (key, value) VALUES ('tx.runtime', 'should_rollback')")) {
                    ps.executeUpdate();
                }
                throw new IllegalStateException("Simulated failure mid-transaction");
            })).isInstanceOf(IllegalStateException.class);

            // SQLException mid-transaction must roll back prior writes
            assertThatThrownBy(() -> db.inTransaction(conn -> {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO settings (key, value) VALUES ('tx.sql', 'should_rollback')")) {
                    ps.executeUpdate();
                }
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT INTO profiles (id, name, icon, color, personality, instruction, sort_order, created_at, updated_at) "
                                + "VALUES (?, 'Bad', 'code', '#4B7BF5', '', 'Inst', 0, 1000, 1000)")) {
                    ps.setBytes(1, new byte[15]);
                    ps.executeUpdate();
                }
                return null;
            }))
                    .isInstanceOf(PersistenceException.class)
                    .hasCauseInstanceOf(SQLException.class)
                    .rootCause()
                    .message()
                    .containsIgnoringCase("CHECK constraint failed");

            int survivingRows = db.execute(conn -> {
                try (PreparedStatement ps = conn.prepareStatement("SELECT COUNT(*) FROM settings");
                     ResultSet rs = ps.executeQuery()) {
                    rs.next();
                    return rs.getInt(1);
                }
            });
            assertThat(survivingRows).isZero();
        } finally {
            db.close();
        }

        // Operations on a closed database must fail explicitly
        assertThatThrownBy(() -> db.execute(conn -> null))
                .isInstanceOf(PersistenceException.class)
                .hasMessageContaining("closed");
        assertThatThrownBy(() -> db.inTransaction(conn -> null))
                .isInstanceOf(PersistenceException.class)
                .hasMessageContaining("closed");
    }
}
