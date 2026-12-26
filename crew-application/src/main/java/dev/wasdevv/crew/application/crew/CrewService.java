package dev.wasdevv.crew.application.crew;

import dev.wasdevv.crew.application.port.CostLedger.Spending;
import dev.wasdevv.crew.application.port.RunEvent;
import dev.wasdevv.crew.application.port.RunSummary;
import dev.wasdevv.crew.domain.catalog.AgentDefinition;
import dev.wasdevv.crew.domain.deliverable.Deliverable;
import dev.wasdevv.crew.domain.run.AgentRun;
import dev.wasdevv.crew.domain.source.Source;
import dev.wasdevv.crew.domain.venture.Venture;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CrewService {

    Board board(UUID ventureId, UUID ownerId);

    RunDetail run(UUID ventureId, UUID runId, UUID ownerId);

    AgentRun start(UUID ventureId, String agentId, UUID ownerId);

    List<AgentRun> startReady(UUID ventureId, UUID ownerId);

    void approve(UUID ventureId, UUID runId, UUID ownerId);

    AgentRun requestChanges(UUID ventureId, UUID runId, UUID ownerId, String feedback);

    void cancel(UUID ventureId, UUID runId, UUID ownerId);

    record Board(Venture venture, List<Station> stations, Spending spending) {}

    record Station(
            AgentDefinition agent, Optional<RunSummary> latest, boolean ready, boolean outdated, List<String> waitingFor) {}

    record RunDetail(
            Venture venture,
            AgentDefinition agent,
            RunSummary summary,
            Optional<Deliverable> deliverable,
            List<Source> sources,
            List<RunEvent> events,
            List<RunSummary> history,
            boolean outdated) {}
}
