package dev.wasdevv.crew.application.port;

import dev.wasdevv.crew.domain.venture.Venture;
import java.util.Optional;
import java.util.UUID;

public interface VentureRepository {

    void insert(Venture venture);

    void update(Venture venture);

    Optional<Venture> find(UUID id);

    Optional<Venture> findOwned(UUID id, UUID ownerId);

    Optional<Venture> lockOwned(UUID id, UUID ownerId);

    Page<VentureOverview> overview(UUID ownerId, int page, int size);
}
