package dev.wasdevv.crew.application.port;

import dev.wasdevv.crew.domain.run.AgentRun;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RunRepository {

    void insert(AgentRun run);

    boolean update(AgentRun run, String expectedStatus);

    Optional<AgentRun> find(UUID id);

    Optional<AgentRun> findInVenture(UUID id, UUID ventureId);

    List<RunSummary> latestByAgent(UUID ventureId);

    List<RunSummary> history(UUID ventureId, String agentId);

    List<AgentRun> approved(UUID ventureId);

    int nextRevision(UUID ventureId, String agentId);

    Optional<AgentRun> claimNext(String workerId, Instant now, Duration lease);

    boolean renewLease(UUID runId, String workerId, Instant now, Duration lease);

    boolean finish(AgentRun run, String workerId);

    boolean interrupt(AgentRun run, Instant now);

    List<AgentRun> expired(Instant now, int limit);
}
