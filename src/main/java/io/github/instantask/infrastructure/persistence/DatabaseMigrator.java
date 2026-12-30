package io.github.instantask.infrastructure.persistence;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.util.List;
import java.util.Objects;

public final class DatabaseMigrator {

    private record Migration(int version, String description, List<String> statements) {
    }

    private static final List<Migration> MIGRATIONS = List.of(
            new Migration(
                    1,
                    "initial_schema",
                    List.of(
                            """
                            CREATE TABLE settings (
                                key   TEXT PRIMARY KEY,
                                value TEXT NOT NULL
                            )
                            """,
                            """
                            CREATE TABLE secrets (
                                provider_id     TEXT PRIMARY KEY,
                                encrypted_value TEXT NOT NULL,
                                updated_at      INTEGER NOT NULL
                            )
                            """,
                            """
                            CREATE TABLE profiles (
                                id          BLOB PRIMARY KEY CHECK(typeof(id) = 'blob' AND length(id) = 16),
                                name        TEXT NOT NULL,
                                icon        TEXT NOT NULL,
                                color       TEXT NOT NULL,
                                personality TEXT NOT NULL,
                                instruction TEXT NOT NULL,
                                sort_order  INTEGER NOT NULL,
                                created_at  INTEGER NOT NULL,
                                updated_at  INTEGER NOT NULL
                            )
                            """,
                            """
                            CREATE TABLE conversations (
                                id           BLOB PRIMARY KEY CHECK(typeof(id) = 'blob' AND length(id) = 16),
                                profile_id   BLOB REFERENCES profiles(id) ON DELETE SET NULL
                                             CHECK(profile_id IS NULL OR (typeof(profile_id) = 'blob' AND length(profile_id) = 16)),
                                profile_name TEXT NOT NULL,
                                provider_id  TEXT NOT NULL,
                                model_id     TEXT NOT NULL,
                                image_path   TEXT,
                                is_favorite  INTEGER NOT NULL DEFAULT 0,
                                created_at   INTEGER NOT NULL,
                                expires_at   INTEGER NOT NULL
                            )
                            """,
                            """
                            CREATE TABLE messages (
                                id              BLOB PRIMARY KEY CHECK(typeof(id) = 'blob' AND length(id) = 16),
                                conversation_id BLOB NOT NULL REFERENCES conversations(id) ON DELETE CASCADE
                                                CHECK(typeof(conversation_id) = 'blob' AND length(conversation_id) = 16),
                                role            TEXT NOT NULL,
                                content         TEXT NOT NULL,
                                seq             INTEGER NOT NULL,
                                created_at      INTEGER NOT NULL
                            )
                            """,
                            "CREATE INDEX idx_conversations_expiry ON conversations(is_favorite, expires_at)",
                            "CREATE INDEX idx_messages_conversation ON messages(conversation_id, seq)"
                    )
            )
    );

    private DatabaseMigrator() {
    }

    public static void migrate(SqliteDatabase database, Clock clock) {
        Objects.requireNonNull(database, "database must not be null");
        Objects.requireNonNull(clock, "clock must not be null");

        database.inTransaction(conn -> {
            ensureMigrationsTable(conn);
            for (Migration migration : MIGRATIONS) {
                if (!isApplied(conn, migration.version())) {
                    applyMigration(conn, migration, clock.millis());
                }
            }
            return null;
        });
    }

    private static void ensureMigrationsTable(Connection conn) throws SQLException {
        try (Statement stmt = conn.createStatement()) {
            stmt.execute("""
                    CREATE TABLE IF NOT EXISTS schema_migrations (
                        version     INTEGER PRIMARY KEY,
                        description TEXT NOT NULL,
                        applied_at  INTEGER NOT NULL
                    )
                    """);
        }
    }

    private static boolean isApplied(Connection conn, int version) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT 1 FROM schema_migrations WHERE version = ?")) {
            ps.setInt(1, version);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    private static void applyMigration(Connection conn, Migration migration, long appliedAtMillis)
            throws SQLException {
        try (Statement stmt = conn.createStatement()) {
            for (String sql : migration.statements()) {
                stmt.execute(sql);
            }
        }
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO schema_migrations (version, description, applied_at) VALUES (?, ?, ?)")) {
            ps.setInt(1, migration.version());
            ps.setString(2, migration.description());
            ps.setLong(3, appliedAtMillis);
            ps.executeUpdate();
        }
    }
}
