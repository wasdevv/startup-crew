package dev.wasdevv.crew.application.port;

import dev.wasdevv.crew.domain.source.Source;
import java.util.List;
import java.util.UUID;

public interface SourceRepository {

    void saveAll(UUID runId, List<Source> sources);

    List<Source> findByRun(UUID runId);
}
