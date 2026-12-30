package io.github.instantask.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.instantask.domain.model.Profile;
import io.github.instantask.domain.model.ProfileIcon;
import io.github.instantask.domain.service.UuidV7Generator;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SqliteProfileRepositoryTest {

    private static final Instant T0 = Instant.parse("2026-06-01T10:00:00Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(T0, ZoneOffset.UTC);

    @Test
    void persistsProfilesAs16ByteBlobAndReadsInSortOrder() {
        UuidV7Generator uuidGen = new UuidV7Generator(FIXED_CLOCK);

        try (SqliteDatabase db = SqliteDatabase.openInMemory(FIXED_CLOCK)) {
            SqliteProfileRepository repo = new SqliteProfileRepository(db);

            Profile second = new Profile(
                    uuidGen.next(), "Second", ProfileIcon.CODE, "#3FB978",
                    "", "Explain code", 1, T0, T0);
            Profile first = new Profile(
                    uuidGen.next(), "First", ProfileIcon.BOOK, "#4B7BF5",
                    "Patient teacher", "Help me learn", 0, T0, T0);

            repo.save(second);
            repo.save(first);

            assertThat(repo.count()).isEqualTo(2);
            assertThat(repo.findAllOrdered()).containsExactly(first, second);
            assertThat(repo.findById(second.id())).contains(second);

            // Verify raw SQLite storage type and length
            db.execute(conn -> {
                try (PreparedStatement ps = conn.prepareStatement(
                        "SELECT typeof(id) AS t, length(id) AS len FROM profiles");
                        ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        assertThat(rs.getString("t")).isEqualTo("blob");
                        assertThat(rs.getInt("len")).isEqualTo(16);
                    }
                }
                return null;
            });
        }
    }

    @Test
    void upsertsExistingProfileUpdatesSortOrdersAndDeletesCleanly() {
        UuidV7Generator uuidGen = new UuidV7Generator(FIXED_CLOCK);

        try (SqliteDatabase db = SqliteDatabase.openInMemory(FIXED_CLOCK)) {
            SqliteProfileRepository repo = new SqliteProfileRepository(db);

            Profile a = new Profile(uuidGen.next(), "A", ProfileIcon.BOOK, "#4B7BF5", "P1", "I1", 0, T0, T0);
            Profile b = new Profile(uuidGen.next(), "B", ProfileIcon.CODE, "#3FB978", "", "I2", 1, T0, T0);
            Profile c = new Profile(uuidGen.next(), "C", ProfileIcon.LANGUAGES, "#2AA198", "P3", "I3", 2, T0, T0);
            repo.save(a);
            repo.save(b);
            repo.save(c);

            // Update A via save
            Instant t1 = T0.plusSeconds(60);
            Profile updatedA = new Profile(a.id(), "A Edited", ProfileIcon.TERMINAL, "#D99B38", "", "I1 edited", 0, T0,
                    t1);
            repo.save(updatedA);

            assertThat(repo.count()).isEqualTo(3);
            assertThat(repo.findById(a.id())).contains(updatedA);

            // Reorder: C, A, B
            repo.updateSortOrders(List.of(c.id(), a.id(), b.id()));
            assertThat(repo.findAllOrdered())
                    .extracting(Profile::id, Profile::sortOrder)
                    .containsExactly(
                            org.assertj.core.groups.Tuple.tuple(c.id(), 0),
                            org.assertj.core.groups.Tuple.tuple(a.id(), 1),
                            org.assertj.core.groups.Tuple.tuple(b.id(), 2));

            // Invalid reorder with duplicate IDs must fail without corrupting order
            assertThatThrownBy(() -> repo.updateSortOrders(List.of(c.id(), c.id(), b.id())))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThat(repo.findAllOrdered())
                    .extracting(Profile::id)
                    .containsExactly(c.id(), a.id(), b.id());

            // Delete existing and non-existing
            assertThat(repo.deleteById(a.id())).isTrue();
            assertThat(repo.deleteById(a.id())).isFalse();
            assertThat(repo.findById(a.id())).isEmpty();
            assertThat(repo.count()).isEqualTo(2);
        }
    }

    @Test
    void rollsBackPartialReorderAtomicallyWhenAnyProfileIdIsUnknown() {
        UuidV7Generator uuidGen = new UuidV7Generator(FIXED_CLOCK);

        try (SqliteDatabase db = SqliteDatabase.openInMemory(FIXED_CLOCK)) {
            SqliteProfileRepository repo = new SqliteProfileRepository(db);

            Profile a = new Profile(uuidGen.next(), "A", ProfileIcon.BOOK, "#4B7BF5", "", "I1", 0, T0, T0);
            Profile b = new Profile(uuidGen.next(), "B", ProfileIcon.CODE, "#3FB978", "", "I2", 1, T0, T0);
            Profile c = new Profile(uuidGen.next(), "C", ProfileIcon.LANGUAGES, "#2AA198", "", "I3", 2, T0, T0);
            repo.save(a);
            repo.save(b);
            repo.save(c);

            UUID unknownId = uuidGen.next();

            // First two UPDATEs execute inside the transaction before the third fails
            assertThatThrownBy(() -> repo.updateSortOrders(List.of(c.id(), a.id(), unknownId)))
                    .isInstanceOf(IllegalArgumentException.class);

            // Original order and sortOrder values must be completely intact (rollback verified)
            assertThat(repo.findAllOrdered())
                    .extracting(Profile::id, Profile::sortOrder)
                    .containsExactly(
                            org.assertj.core.groups.Tuple.tuple(a.id(), 0),
                            org.assertj.core.groups.Tuple.tuple(b.id(), 1),
                            org.assertj.core.groups.Tuple.tuple(c.id(), 2));
        }
    }

    @Test
    void roundTripsUnicodeQuotesMultilineSqlInjectionPayloadsAndMaxLengthFields() {
        UuidV7Generator uuidGen = new UuidV7Generator(FIXED_CLOCK);

        try (SqliteDatabase db = SqliteDatabase.openInMemory(FIXED_CLOCK)) {
            SqliteProfileRepository repo = new SqliteProfileRepository(db);

            String hostileName = "日本語 / Português 🚀 'quote' \"dbl\"";
            String maxPersonality = "'; DROP TABLE profiles; --\nLinha 2 🎯\n" + "p".repeat(3960);
            String maxInstruction = "SELECT * FROM secrets;\n\"quotes\"\n" + "i".repeat(3960);

            Profile hostile = new Profile(
                    uuidGen.next(),
                    hostileName,
                    ProfileIcon.TERMINAL,
                    "#4B7BF5",
                    maxPersonality,
                    maxInstruction,
                    0,
                    T0,
                    T0);

            repo.save(hostile);

            assertThat(repo.count()).isEqualTo(1);
            assertThat(repo.findById(hostile.id())).contains(hostile);
            assertThat(repo.findAllOrdered()).containsExactly(hostile);
        }
    }
}
