package dev.wasdevv.crew.application.port;

import dev.wasdevv.crew.domain.deliverable.Deliverable;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public interface DeliverableRepository {

    void save(UUID runId, Deliverable deliverable);

    Optional<Deliverable> find(UUID runId);

    Map<UUID, Deliverable> findAll(Collection<UUID> runIds);
}
