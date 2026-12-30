package io.github.instantask.domain.port;

import io.github.instantask.domain.model.Profile;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ProfileRepository {

    List<Profile> findAllOrdered();

    Optional<Profile> findById(UUID id);

    Profile save(Profile profile);

    boolean deleteById(UUID id);

    void updateSortOrders(List<UUID> orderedIds);

    int count();
}
