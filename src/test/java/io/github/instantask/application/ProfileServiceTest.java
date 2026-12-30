package io.github.instantask.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.instantask.domain.model.AppLocale;
import io.github.instantask.domain.model.AppSettings;
import io.github.instantask.domain.model.Profile;
import io.github.instantask.domain.model.ProfileDraft;
import io.github.instantask.domain.model.ProfileIcon;
import io.github.instantask.domain.service.UuidV7Generator;
import io.github.instantask.infrastructure.persistence.SqliteDatabase;
import io.github.instantask.infrastructure.persistence.SqliteProfileRepository;
import io.github.instantask.infrastructure.persistence.SqliteSettingsRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class ProfileServiceTest {

    private static final Instant T0 = Instant.parse("2026-06-01T10:00:00Z");
    private static final Clock FIXED_CLOCK = Clock.fixed(T0, ZoneOffset.UTC);

    private static List<ProfileDraft> sampleDefaultDrafts() {
        return List.of(
                new ProfileDraft("English Tutor", ProfileIcon.BOOK, "#4B7BF5", "Patient tutor", "Explain English"),
                new ProfileDraft("Explain Code", ProfileIcon.CODE, "#3FB978", "Senior dev", "Explain this code"),
                new ProfileDraft("Translator", ProfileIcon.LANGUAGES, "#2AA198", "", "Translate cleanly")
        );
    }

    @Test
    void seedsDefaultProfilesOnlyOnceAndDoesNotRecreateAfterAllProfilesDeleted() {
        try (SqliteDatabase db = SqliteDatabase.openInMemory(FIXED_CLOCK)) {
            SqliteProfileRepository profileRepo = new SqliteProfileRepository(db);
            SqliteSettingsRepository settingsRepo = new SqliteSettingsRepository(db);
            ProfileService service = new ProfileService(
                    profileRepo, settingsRepo, new UuidV7Generator(FIXED_CLOCK), FIXED_CLOCK);

            AtomicInteger supplierCalls = new AtomicInteger();

            service.seedDefaultsIfFirstRun(AppLocale.EN, () -> {
                supplierCalls.incrementAndGet();
                return sampleDefaultDrafts();
            });

            List<Profile> seeded = service.listProfiles();
            assertThat(supplierCalls.get()).isEqualTo(1);
            assertThat(seeded).hasSize(3);
            assertThat(seeded).extracting(Profile::name)
                    .containsExactly("English Tutor", "Explain Code", "Translator");
            assertThat(seeded).extracting(Profile::sortOrder)
                    .containsExactly(0, 1, 2);
            assertThat(service.getActiveProfile(AppLocale.EN)).contains(seeded.getFirst());

            // Calling seed again must be a no-op
            service.seedDefaultsIfFirstRun(AppLocale.EN, () -> {
                supplierCalls.incrementAndGet();
                return sampleDefaultDrafts();
            });
            assertThat(supplierCalls.get()).isEqualTo(1);
            assertThat(service.listProfiles()).hasSize(3);

            // Delete ALL profiles (including the last one) and simulate restart seed call
            for (Profile profile : seeded) {
                service.deleteProfile(profile.id(), AppLocale.EN);
            }
            assertThat(service.listProfiles()).isEmpty();
            assertThat(service.getActiveProfile(AppLocale.EN)).isEmpty();

            service.seedDefaultsIfFirstRun(AppLocale.EN, () -> {
                supplierCalls.incrementAndGet();
                return sampleDefaultDrafts();
            });
            assertThat(supplierCalls.get()).isEqualTo(1);
            assertThat(service.listProfiles()).isEmpty();
        }
    }

    @Test
    void supportsCrudReorderingAndAutoSelectsFirstCreatedProfileWhenNoneActive() {
        AtomicReference<Instant> currentInstant = new AtomicReference<>(T0);
        Clock mutableClock = new Clock() {
            @Override
            public ZoneId getZone() {
                return ZoneOffset.UTC;
            }

            @Override
            public Clock withZone(ZoneId zone) {
                return this;
            }

            @Override
            public Instant instant() {
                return currentInstant.get();
            }
        };

        try (SqliteDatabase db = SqliteDatabase.openInMemory(mutableClock)) {
            SqliteProfileRepository profileRepo = new SqliteProfileRepository(db);
            SqliteSettingsRepository settingsRepo = new SqliteSettingsRepository(db);
            ProfileService service = new ProfileService(
                    profileRepo, settingsRepo, new UuidV7Generator(mutableClock), mutableClock);

            Profile first = service.createProfile(
                    new ProfileDraft("First", ProfileIcon.CODE, "#3FB978", "", "Inst 1"), AppLocale.EN);
            Profile second = service.createProfile(
                    new ProfileDraft("Second", ProfileIcon.TERMINAL, "#4B7BF5", "Sys 2", "Inst 2"), AppLocale.EN);

            assertThat(first.sortOrder()).isZero();
            assertThat(second.sortOrder()).isEqualTo(1);
            // First created becomes active automatically; creating second keeps first active
            assertThat(service.getActiveProfile(AppLocale.EN)).contains(first);

            // Switch active profile
            service.setActiveProfile(second.id(), AppLocale.EN);
            assertThat(service.getActiveProfile(AppLocale.EN)).contains(second);

            // Unknown active profile rejected
            UUID unknownId = new UuidV7Generator(mutableClock).next();
            assertThatThrownBy(() -> service.setActiveProfile(unknownId, AppLocale.EN))
                    .isInstanceOf(IllegalArgumentException.class);

            // Advance clock before update to verify createdAt is preserved and updatedAt advances
            Instant t1 = T0.plusSeconds(60);
            currentInstant.set(t1);
            Profile updated = service.updateProfile(
                    first.id(),
                    new ProfileDraft("First Renamed", ProfileIcon.EYE, "#D99B38", "New Sys", "New Inst"));
            assertThat(updated.id()).isEqualTo(first.id());
            assertThat(updated.sortOrder()).isEqualTo(first.sortOrder());
            assertThat(updated.createdAt()).isEqualTo(T0);
            assertThat(updated.updatedAt()).isEqualTo(t1);
            assertThat(updated.name()).isEqualTo("First Renamed");
            assertThat(updated.icon()).isEqualTo(ProfileIcon.EYE);
            assertThat(updated.color()).isEqualTo("#D99B38");
            assertThat(updated.personality()).isEqualTo("New Sys");
            assertThat(updated.instruction()).isEqualTo("New Inst");

            // Reload from SQLite to confirm persistence of all updated fields
            assertThat(service.findById(first.id())).contains(updated);

            assertThatThrownBy(() -> service.updateProfile(
                    unknownId, new ProfileDraft("X", ProfileIcon.BOOK, "#4B7BF5", "", "Y")))
                    .isInstanceOf(IllegalArgumentException.class);

            // Reorder valid and invalid (wrong size, unknown id, duplicate ids, null element)
            service.reorderProfiles(List.of(second.id(), first.id()));
            assertThat(service.listProfiles())
                    .extracting(Profile::id)
                    .containsExactly(second.id(), first.id());

            assertThatThrownBy(() -> service.reorderProfiles(List.of(second.id())))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> service.reorderProfiles(List.of(second.id(), unknownId)))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> service.reorderProfiles(List.of(second.id(), second.id())))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> service.reorderProfiles(Arrays.asList(second.id(), null)))
                    .isInstanceOf(NullPointerException.class);

            // Failed reorders must leave persisted order unchanged
            assertThat(service.listProfiles())
                    .extracting(Profile::id)
                    .containsExactly(second.id(), first.id());
        }
    }

    @Test
    void recoversFromDanglingActiveProfileIdAndSkipsSeedWhenProfilesAlreadyExist() {
        try (SqliteDatabase db = SqliteDatabase.openInMemory(FIXED_CLOCK)) {
            SqliteProfileRepository profileRepo = new SqliteProfileRepository(db);
            SqliteSettingsRepository settingsRepo = new SqliteSettingsRepository(db);
            UuidV7Generator uuidGen = new UuidV7Generator(FIXED_CLOCK);
            ProfileService service = new ProfileService(profileRepo, settingsRepo, uuidGen, FIXED_CLOCK);

            // Point settings to a dangling profile UUID that does not exist in DB
            UUID danglingId = uuidGen.next();
            settingsRepo.save(AppSettings.defaults(AppLocale.EN).withActiveProfileId(danglingId));
            assertThat(service.getActiveProfile(AppLocale.EN)).isEmpty();

            // Creating a profile must auto-select it when activeProfileId is dangling
            Profile created = service.createProfile(
                    new ProfileDraft("Recovered", ProfileIcon.CODE, "#3FB978", "", "Inst"), AppLocale.EN);
            assertThat(service.getActiveProfile(AppLocale.EN)).contains(created);

            // If profiles already exist before seed flag is written, seed must skip supplier and mark initialized
            AtomicInteger supplierCalls = new AtomicInteger();
            service.seedDefaultsIfFirstRun(AppLocale.EN, () -> {
                supplierCalls.incrementAndGet();
                return sampleDefaultDrafts();
            });
            assertThat(supplierCalls.get()).isZero();
            assertThat(service.listProfiles()).containsExactly(created);
            assertThat(settingsRepo.findRaw(ProfileService.SEED_INITIALIZED_KEY)).contains("true");
        }
    }

    @Test
    void followsRf01ActiveProfileReselectionRuleOnDelete() {
        try (SqliteDatabase db = SqliteDatabase.openInMemory(FIXED_CLOCK)) {
            SqliteProfileRepository profileRepo = new SqliteProfileRepository(db);
            SqliteSettingsRepository settingsRepo = new SqliteSettingsRepository(db);
            ProfileService service = new ProfileService(
                    profileRepo, settingsRepo, new UuidV7Generator(FIXED_CLOCK), FIXED_CLOCK);

            Profile a = service.createProfile(new ProfileDraft("A", ProfileIcon.BOOK, "#4B7BF5", "", "IA"), AppLocale.EN);
            Profile b = service.createProfile(new ProfileDraft("B", ProfileIcon.CODE, "#3FB978", "", "IB"), AppLocale.EN);
            Profile c = service.createProfile(new ProfileDraft("C", ProfileIcon.LANGUAGES, "#2AA198", "", "IC"), AppLocale.EN);
            Profile d = service.createProfile(new ProfileDraft("D", ProfileIcon.TERMINAL, "#D99B38", "", "ID"), AppLocale.EN);

            // List: [A, B, C, D], active: A (index 0)
            // Case 1: Delete non-active profile C -> active stays A, list becomes [A, B, D]
            Optional<UUID> activeAfterNonActiveDelete = service.deleteProfile(c.id(), AppLocale.EN);
            assertThat(activeAfterNonActiveDelete).contains(a.id());
            assertThat(service.listProfiles())
                    .extracting(Profile::id, Profile::sortOrder)
                    .containsExactly(
                            org.assertj.core.groups.Tuple.tuple(a.id(), 0),
                            org.assertj.core.groups.Tuple.tuple(b.id(), 1),
                            org.assertj.core.groups.Tuple.tuple(d.id(), 2));

            // Case 2: Delete active at index 0 (A) -> selects B (which took index 0), list becomes [B, D]
            Optional<UUID> activeAfterFirstDelete = service.deleteProfile(a.id(), AppLocale.EN);
            assertThat(activeAfterFirstDelete).contains(b.id());
            assertThat(service.getActiveProfile(AppLocale.EN)).map(Profile::id).contains(b.id());

            // Add E so list is [B, D, E] and select D (middle, index 1)
            Profile e = service.createProfile(new ProfileDraft("E", ProfileIcon.GLOBE, "#8E7CC3", "", "IE"), AppLocale.EN);
            service.setActiveProfile(d.id(), AppLocale.EN);

            // Case 3: Delete active in middle (D at index 1) -> selects E (which took index 1), list becomes [B, E]
            Optional<UUID> activeAfterMiddleDelete = service.deleteProfile(d.id(), AppLocale.EN);
            assertThat(activeAfterMiddleDelete).contains(e.id());
            assertThat(service.getActiveProfile(AppLocale.EN)).map(Profile::id).contains(e.id());

            // Case 4: Delete active at end (E at index 1 of [B, E]) -> selects previous B (index 0), list becomes [B]
            Optional<UUID> activeAfterLastDelete = service.deleteProfile(e.id(), AppLocale.EN);
            assertThat(activeAfterLastDelete).contains(b.id());
            assertThat(service.getActiveProfile(AppLocale.EN)).map(Profile::id).contains(b.id());

            // Case 5: Delete unknown ID -> no-op, active stays B
            UUID unknownId = new UuidV7Generator(FIXED_CLOCK).next();
            assertThat(service.deleteProfile(unknownId, AppLocale.EN)).contains(b.id());

            // Case 6: Delete only remaining profile (B) -> active becomes empty (null)
            Optional<UUID> activeAfterFinalDelete = service.deleteProfile(b.id(), AppLocale.EN);
            assertThat(activeAfterFinalDelete).isEmpty();
            assertThat(service.getActiveProfile(AppLocale.EN)).isEmpty();
            assertThat(service.listProfiles()).isEmpty();
        }
    }
}
