package io.github.instantask.application;

import io.github.instantask.domain.model.AppLocale;
import io.github.instantask.domain.model.AppSettings;
import io.github.instantask.domain.model.Profile;
import io.github.instantask.domain.model.ProfileDraft;
import io.github.instantask.domain.port.ProfileRepository;
import io.github.instantask.domain.port.SettingsRepository;
import io.github.instantask.domain.service.UuidV7Generator;
import java.time.Clock;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

public final class ProfileService {

    public static final String SEED_INITIALIZED_KEY = "seed.profiles.initialized";

    private final ProfileRepository profileRepository;
    private final SettingsRepository settingsRepository;
    private final UuidV7Generator uuidGenerator;
    private final Clock clock;

    public ProfileService(
            ProfileRepository profileRepository,
            SettingsRepository settingsRepository,
            UuidV7Generator uuidGenerator,
            Clock clock) {
        this.profileRepository = Objects.requireNonNull(profileRepository, "profileRepository must not be null");
        this.settingsRepository = Objects.requireNonNull(settingsRepository, "settingsRepository must not be null");
        this.uuidGenerator = Objects.requireNonNull(uuidGenerator, "uuidGenerator must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    public void seedDefaultsIfFirstRun(
            AppLocale initialLocale,
            Supplier<List<ProfileDraft>> defaultDraftsSupplier) {
        Objects.requireNonNull(initialLocale, "initialLocale must not be null");
        Objects.requireNonNull(defaultDraftsSupplier, "defaultDraftsSupplier must not be null");

        if ("true".equalsIgnoreCase(settingsRepository.findRaw(SEED_INITIALIZED_KEY).orElse(""))) {
            return;
        }

        if (profileRepository.count() == 0) {
            List<ProfileDraft> drafts = Objects.requireNonNull(
                    defaultDraftsSupplier.get(), "defaultDraftsSupplier returned null");
            Instant now = clock.instant();
            UUID firstProfileId = null;

            for (int i = 0; i < drafts.size(); i++) {
                ProfileDraft draft = Objects.requireNonNull(drafts.get(i), "default draft must not be null");
                Profile profile = new Profile(
                        uuidGenerator.next(),
                        draft.name(),
                        draft.icon(),
                        draft.color(),
                        draft.personality(),
                        draft.instruction(),
                        i,
                        now,
                        now);
                profileRepository.save(profile);
                if (firstProfileId == null) {
                    firstProfileId = profile.id();
                }
            }

            if (firstProfileId != null) {
                AppSettings settings = settingsRepository.load(initialLocale);
                settingsRepository.save(settings.withActiveProfileId(firstProfileId));
            }
        }

        settingsRepository.putRaw(SEED_INITIALIZED_KEY, "true");
    }

    public List<Profile> listProfiles() {
        return profileRepository.findAllOrdered();
    }

    public Optional<Profile> findById(UUID id) {
        Objects.requireNonNull(id, "id must not be null");
        return profileRepository.findById(id);
    }

    public Optional<Profile> getActiveProfile(AppLocale fallbackLocale) {
        Objects.requireNonNull(fallbackLocale, "fallbackLocale must not be null");
        AppSettings settings = settingsRepository.load(fallbackLocale);
        return settings.activeProfileIdOptional().flatMap(profileRepository::findById);
    }

    public void setActiveProfile(UUID profileId, AppLocale fallbackLocale) {
        Objects.requireNonNull(profileId, "profileId must not be null");
        Objects.requireNonNull(fallbackLocale, "fallbackLocale must not be null");

        if (profileRepository.findById(profileId).isEmpty()) {
            throw new IllegalArgumentException("Profile not found: " + profileId);
        }
        AppSettings settings = settingsRepository.load(fallbackLocale);
        settingsRepository.save(settings.withActiveProfileId(profileId));
    }

    public Profile createProfile(ProfileDraft draft, AppLocale fallbackLocale) {
        Objects.requireNonNull(draft, "draft must not be null");
        Objects.requireNonNull(fallbackLocale, "fallbackLocale must not be null");

        int nextSortOrder = profileRepository.count();
        Instant now = clock.instant();
        Profile created = new Profile(
                uuidGenerator.next(),
                draft.name(),
                draft.icon(),
                draft.color(),
                draft.personality(),
                draft.instruction(),
                nextSortOrder,
                now,
                now);
        profileRepository.save(created);

        AppSettings settings = settingsRepository.load(fallbackLocale);
        boolean hasValidActive = settings.activeProfileIdOptional()
                .flatMap(profileRepository::findById)
                .isPresent();
        if (!hasValidActive) {
            settingsRepository.save(settings.withActiveProfileId(created.id()));
        }

        return created;
    }

    public Profile updateProfile(UUID id, ProfileDraft draft) {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(draft, "draft must not be null");

        Profile existing = profileRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Profile not found: " + id));
        Profile updated = existing.withDraft(draft, clock.instant());
        return profileRepository.save(updated);
    }

    public void reorderProfiles(List<UUID> orderedIds) {
        Objects.requireNonNull(orderedIds, "orderedIds must not be null");

        List<Profile> existing = profileRepository.findAllOrdered();
        if (orderedIds.size() != existing.size()) {
            throw new IllegalArgumentException(
                    "orderedIds must contain all " + existing.size() + " profiles, got " + orderedIds.size());
        }

        Set<UUID> existingIds = new HashSet<>(existing.size());
        for (Profile profile : existing) {
            existingIds.add(profile.id());
        }
        Set<UUID> requestedIds = new HashSet<>(orderedIds.size());
        for (UUID id : orderedIds) {
            Objects.requireNonNull(id, "orderedIds must not contain null");
            if (!requestedIds.add(id)) {
                throw new IllegalArgumentException("orderedIds contains duplicate id: " + id);
            }
            if (!existingIds.contains(id)) {
                throw new IllegalArgumentException("orderedIds contains unknown profile id: " + id);
            }
        }

        profileRepository.updateSortOrders(orderedIds);
    }

    public Optional<UUID> deleteProfile(UUID id, AppLocale fallbackLocale) {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(fallbackLocale, "fallbackLocale must not be null");

        List<Profile> ordered = profileRepository.findAllOrdered();
        int removedIndex = -1;
        for (int i = 0; i < ordered.size(); i++) {
            if (ordered.get(i).id().equals(id)) {
                removedIndex = i;
                break;
            }
        }

        AppSettings currentSettings = settingsRepository.load(fallbackLocale);
        if (removedIndex < 0) {
            return currentSettings.activeProfileIdOptional();
        }

        profileRepository.deleteById(id);

        List<Profile> remaining = ordered.stream()
                .filter(p -> !p.id().equals(id))
                .toList();

        if (!remaining.isEmpty()) {
            profileRepository.updateSortOrders(remaining.stream().map(Profile::id).toList());
        }

        if (id.equals(currentSettings.activeProfileId())) {
            UUID nextActiveId;
            if (remaining.isEmpty()) {
                nextActiveId = null;
            } else if (removedIndex < remaining.size()) {
                nextActiveId = remaining.get(removedIndex).id();
            } else {
                nextActiveId = remaining.get(remaining.size() - 1).id();
            }
            settingsRepository.save(currentSettings.withActiveProfileId(nextActiveId));
            return Optional.ofNullable(nextActiveId);
        }

        return currentSettings.activeProfileIdOptional();
    }
}
