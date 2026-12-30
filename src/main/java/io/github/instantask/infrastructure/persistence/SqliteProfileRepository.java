package io.github.instantask.infrastructure.persistence;

import io.github.instantask.domain.model.Profile;
import io.github.instantask.domain.model.ProfileIcon;
import io.github.instantask.domain.port.ProfileRepository;
import io.github.instantask.domain.service.UuidBytes;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public final class SqliteProfileRepository implements ProfileRepository {

    private static final String SQL_SELECT_ALL_ORDERED = """
            SELECT id, name, icon, color, personality, instruction, sort_order, created_at, updated_at
            FROM profiles
            ORDER BY sort_order ASC, id ASC
            """;

    private static final String SQL_SELECT_BY_ID = """
            SELECT id, name, icon, color, personality, instruction, sort_order, created_at, updated_at
            FROM profiles
            WHERE id = ?
            """;

    private static final String SQL_UPSERT = """
            INSERT INTO profiles (id, name, icon, color, personality, instruction, sort_order, created_at, updated_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(id) DO UPDATE SET
                name = excluded.name,
                icon = excluded.icon,
                color = excluded.color,
                personality = excluded.personality,
                instruction = excluded.instruction,
                sort_order = excluded.sort_order,
                updated_at = excluded.updated_at
            """;

    private static final String SQL_DELETE_BY_ID = "DELETE FROM profiles WHERE id = ?";
    private static final String SQL_UPDATE_SORT_ORDER = "UPDATE profiles SET sort_order = ? WHERE id = ?";
    private static final String SQL_COUNT = "SELECT COUNT(*) FROM profiles";

    private final SqliteDatabase database;

    public SqliteProfileRepository(SqliteDatabase database) {
        this.database = Objects.requireNonNull(database, "database must not be null");
    }

    @Override
    public List<Profile> findAllOrdered() {
        return database.execute(conn -> {
            List<Profile> results = new ArrayList<>();
            try (PreparedStatement ps = conn.prepareStatement(SQL_SELECT_ALL_ORDERED);
                 ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    results.add(mapRow(rs));
                }
            }
            return List.copyOf(results);
        });
    }

    @Override
    public Optional<Profile> findById(UUID id) {
        Objects.requireNonNull(id, "id must not be null");
        return database.execute(conn -> {
            try (PreparedStatement ps = conn.prepareStatement(SQL_SELECT_BY_ID)) {
                ps.setBytes(1, UuidBytes.toBytes(id));
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        return Optional.of(mapRow(rs));
                    }
                    return Optional.empty();
                }
            }
        });
    }

    @Override
    public Profile save(Profile profile) {
        Objects.requireNonNull(profile, "profile must not be null");
        database.execute(conn -> {
            try (PreparedStatement ps = conn.prepareStatement(SQL_UPSERT)) {
                ps.setBytes(1, UuidBytes.toBytes(profile.id()));
                ps.setString(2, profile.name());
                ps.setString(3, profile.icon().id());
                ps.setString(4, profile.color());
                ps.setString(5, profile.personality());
                ps.setString(6, profile.instruction());
                ps.setInt(7, profile.sortOrder());
                ps.setLong(8, profile.createdAt().toEpochMilli());
                ps.setLong(9, profile.updatedAt().toEpochMilli());
                ps.executeUpdate();
            }
            return null;
        });
        return profile;
    }

    @Override
    public boolean deleteById(UUID id) {
        Objects.requireNonNull(id, "id must not be null");
        return database.execute(conn -> {
            try (PreparedStatement ps = conn.prepareStatement(SQL_DELETE_BY_ID)) {
                ps.setBytes(1, UuidBytes.toBytes(id));
                return ps.executeUpdate() > 0;
            }
        });
    }

    @Override
    public void updateSortOrders(List<UUID> orderedIds) {
        Objects.requireNonNull(orderedIds, "orderedIds must not be null");
        Set<UUID> unique = new HashSet<>(orderedIds.size());
        for (UUID id : orderedIds) {
            Objects.requireNonNull(id, "orderedIds must not contain null");
            if (!unique.add(id)) {
                throw new IllegalArgumentException("orderedIds contains duplicate profile id: " + id);
            }
        }

        database.inTransaction(conn -> {
            try (PreparedStatement ps = conn.prepareStatement(SQL_UPDATE_SORT_ORDER)) {
                for (int i = 0; i < orderedIds.size(); i++) {
                    ps.setInt(1, i);
                    ps.setBytes(2, UuidBytes.toBytes(orderedIds.get(i)));
                    int updated = ps.executeUpdate();
                    if (updated != 1) {
                        throw new IllegalArgumentException(
                                "Profile not found during reorder: " + orderedIds.get(i));
                    }
                }
            }
            return null;
        });
    }

    @Override
    public int count() {
        return database.execute(conn -> {
            try (PreparedStatement ps = conn.prepareStatement(SQL_COUNT);
                 ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        });
    }

    private static Profile mapRow(ResultSet rs) throws SQLException {
        return new Profile(
                UuidBytes.fromBytes(rs.getBytes("id")),
                rs.getString("name"),
                ProfileIcon.fromId(rs.getString("icon")),
                rs.getString("color"),
                rs.getString("personality"),
                rs.getString("instruction"),
                rs.getInt("sort_order"),
                Instant.ofEpochMilli(rs.getLong("created_at")),
                Instant.ofEpochMilli(rs.getLong("updated_at")));
    }
}
