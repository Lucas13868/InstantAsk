package io.github.instantask.infrastructure.persistence;

import io.github.instantask.domain.port.PersistenceException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.util.Objects;
import java.util.concurrent.locks.ReentrantLock;

public final class SqliteDatabase implements AutoCloseable {

    private static final int BUSY_TIMEOUT_MS = 5_000;

    private final Connection connection;
    private final ReentrantLock lock = new ReentrantLock();
    private volatile boolean closed = false;

    @FunctionalInterface
    public interface SqlAction<T> {
        T apply(Connection connection) throws SQLException;
    }

    private SqliteDatabase(Connection connection, boolean fileBacked) throws SQLException {
        this.connection = connection;
        configurePragmas(connection, fileBacked);
    }

    public static SqliteDatabase openFile(Path databasePath, Clock clock) {
        Objects.requireNonNull(databasePath, "databasePath must not be null");
        Objects.requireNonNull(clock, "clock must not be null");
        try {
            Path absolutePath = databasePath.toAbsolutePath();
            Path parent = absolutePath.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Connection conn = DriverManager.getConnection("jdbc:sqlite:" + absolutePath);
            SqliteDatabase database = new SqliteDatabase(conn, true);
            try {
                DatabaseMigrator.migrate(database, clock);
                return database;
            } catch (RuntimeException e) {
                database.close();
                throw e;
            }
        } catch (IOException | SQLException e) {
            throw new PersistenceException("Failed to open SQLite database at " + databasePath, e);
        }
    }

    public static SqliteDatabase openInMemory(Clock clock) {
        Objects.requireNonNull(clock, "clock must not be null");
        try {
            Connection conn = DriverManager.getConnection("jdbc:sqlite::memory:");
            SqliteDatabase database = new SqliteDatabase(conn, false);
            try {
                DatabaseMigrator.migrate(database, clock);
                return database;
            } catch (RuntimeException e) {
                database.close();
                throw e;
            }
        } catch (SQLException e) {
            throw new PersistenceException("Failed to open in-memory SQLite database", e);
        }
    }

    private static void configurePragmas(Connection connection, boolean fileBacked) throws SQLException {
        try (Statement stmt = connection.createStatement()) {
            stmt.execute("PRAGMA foreign_keys = ON;");
            stmt.execute("PRAGMA busy_timeout = " + BUSY_TIMEOUT_MS + ";");
            if (fileBacked) {
                stmt.execute("PRAGMA journal_mode = WAL;");
            }
        }
    }

    public <T> T execute(SqlAction<T> action) {
        Objects.requireNonNull(action, "action must not be null");
        lock.lock();
        try {
            ensureOpen();
            return action.apply(connection);
        } catch (SQLException e) {
            throw new PersistenceException("SQLite operation failed", e);
        } finally {
            lock.unlock();
        }
    }

    public <T> T inTransaction(SqlAction<T> action) {
        Objects.requireNonNull(action, "action must not be null");
        lock.lock();
        try {
            ensureOpen();
            boolean previousAutoCommit = connection.getAutoCommit();
            if (!previousAutoCommit) {
                return action.apply(connection);
            }
            connection.setAutoCommit(false);
            try {
                T result = action.apply(connection);
                connection.commit();
                return result;
            } catch (SQLException | RuntimeException e) {
                try {
                    connection.rollback();
                } catch (SQLException rollbackEx) {
                    e.addSuppressed(rollbackEx);
                }
                if (e instanceof RuntimeException runtimeEx) {
                    throw runtimeEx;
                }
                throw new PersistenceException("SQLite transaction failed", e);
            } finally {
                try {
                    connection.setAutoCommit(true);
                } catch (SQLException autoCommitEx) {
                    throw new PersistenceException("Failed to restore autoCommit", autoCommitEx);
                }
            }
        } catch (SQLException e) {
            throw new PersistenceException("SQLite transaction setup failed", e);
        } finally {
            lock.unlock();
        }
    }

    private void ensureOpen() {
        if (closed) {
            throw new PersistenceException("SQLite database is already closed");
        }
    }

    @Override
    public void close() {
        lock.lock();
        try {
            if (!closed) {
                closed = true;
                try {
                    connection.close();
                } catch (SQLException e) {
                    throw new PersistenceException("Failed to close SQLite database", e);
                }
            }
        } finally {
            lock.unlock();
        }
    }
}
