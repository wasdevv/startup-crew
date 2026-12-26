package dev.wasdevv.crew.web.fake;

import dev.wasdevv.crew.application.NotFoundException;
import dev.wasdevv.crew.application.crew.CrewService;
import dev.wasdevv.crew.application.port.CostLedger.Spending;
import dev.wasdevv.crew.application.port.RunEvent;
import dev.wasdevv.crew.application.port.RunSummary;
import dev.wasdevv.crew.domain.DomainException;
import dev.wasdevv.crew.domain.catalog.AgentCatalog;
import dev.wasdevv.crew.domain.catalog.AgentDefinition;
import dev.wasdevv.crew.domain.cost.Money;
import dev.wasdevv.crew.domain.deliverable.Deliverable;
import dev.wasdevv.crew.domain.run.AgentRun;
import dev.wasdevv.crew.domain.run.RunStatus;
import dev.wasdevv.crew.domain.run.StopReason;
import dev.wasdevv.crew.domain.source.Source;
import dev.wasdevv.crew.domain.venture.Venture;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

public final class FakeCrew implements CrewService {

    private final FakeVentures ventures;
    private final FakeRunEvents events;
    private final AgentCatalog catalog;
    private final List<AgentRun> runs = new ArrayList<>();
    private final Map<UUID, Money> costs = new HashMap<>();
    private final Set<UUID> partial = new HashSet<>();
    private final Set<UUID> reported = new HashSet<>();
    private final Set<UUID> outdated = new HashSet<>();
    private final Map<UUID, Deliverable> deliverables = new HashMap<>();
    private final Map<UUID, List<Source>> sources = new HashMap<>();

    public FakeCrew(FakeVentures ventures, FakeRunEvents events, AgentCatalog catalog) {
        this.ventures = ventures;
        this.events = events;
        this.catalog = catalog;
    }

    @Override
    public synchronized Board board(UUID ventureId, UUID ownerId) {
        Venture venture = ventures.get(ventureId, ownerId);
        Set<String> approved = runs.stream()
                .filter(run -> run.ventureId().equals(ventureId) && run.status() == RunStatus.APPROVED)
                .map(AgentRun::agentId)
                .collect(Collectors.toSet());
        List<Station> stations = catalog.all().stream().map(agent -> {
            Optional<AgentRun> latest = ofAgent(ventureId, agent.id()).findFirst();
            boolean ready = catalog.isReady(agent.id(), approved)
                    && latest.filter(run -> run.status().isActive()).isEmpty();
            List<String> missing = catalog.all().stream()
                    .filter(other -> agent.dependsOn().contains(other.id()) && !approved.contains(other.id()))
                    .map(AgentDefinition::name)
                    .toList();
            return new Station(
                    agent, latest.map(this::summary), ready,
                    latest.filter(run -> outdated.contains(run.id())).isPresent(), missing);
        }).toList();
        List<AgentRun> all = runs.stream().filter(run -> run.ventureId().equals(ventureId)).toList();
        Money spent = all.stream().map(run -> costs.getOrDefault(run.id(), Money.ZERO)).reduce(Money.ZERO, Money::plus);
        return new Board(
                venture, stations, new Spending(
                        spent,
                        all.stream().anyMatch(run -> partial.contains(run.id())),
                        all.stream().anyMatch(run -> reported.contains(run.id()))));
    }

    @Override
    public synchronized RunDetail run(UUID ventureId, UUID runId, UUID ownerId) {
        Venture venture = ventures.get(ventureId, ownerId);
        AgentRun run = find(ventureId, runId);
        return new RunDetail(
                venture, catalog.get(run.agentId()), summary(run), Optional.ofNullable(deliverables.get(runId)),
                sources.getOrDefault(runId, List.of()), events.ofRun(runId),
                ofAgent(ventureId, run.agentId()).map(this::summary).toList(), outdated.contains(runId));
    }

    @Override
    public synchronized AgentRun start(UUID ventureId, String agentId, UUID ownerId) {
        ventures.get(ventureId, ownerId);
        catalog.get(agentId);
        if (ofAgent(ventureId, agentId).anyMatch(run -> run.status().isActive())) {
            throw new DomainException("run.already_active", "O agente já está trabalhando");
        }
        return queue(ventureId, agentId, "");
    }

    @Override
    public synchronized List<AgentRun> startReady(UUID ventureId, UUID ownerId) {
        return board(ventureId, ownerId).stations().stream()
                .filter(station -> station.ready() && station.latest().isEmpty())
                .map(station -> start(ventureId, station.agent().id(), ownerId))
                .toList();
    }

    @Override
    public synchronized void approve(UUID ventureId, UUID runId, UUID ownerId) {
        ventures.get(ventureId, ownerId);
        save(find(ventureId, runId).approve());
        events.publish(ventureId, runId, RunEvent.Type.APPROVED, "");
    }

    @Override
    public synchronized AgentRun requestChanges(UUID ventureId, UUID runId, UUID ownerId, String feedback) {
        ventures.get(ventureId, ownerId);
        AgentRun returned = find(ventureId, runId).requestChanges();
        save(returned);
        return queue(ventureId, returned.agentId(), feedback);
    }

    @Override
    public synchronized void cancel(UUID ventureId, UUID runId, UUID ownerId) {
        ventures.get(ventureId, ownerId);
        save(find(ventureId, runId).cancel(Instant.now()));
        events.publish(ventureId, runId, RunEvent.Type.CANCELLED, "");
    }

    public synchronized AgentRun queue(UUID ventureId, String agentId, String feedback) {
        int revision = (int) ofAgent(ventureId, agentId).count() + 1;
        AgentRun run = AgentRun.queue(
                UUID.randomUUID(), ventureId, agentId, revision, Map.of(), feedback,
                catalog.get(agentId).promptVersion(), Instant.now());
        runs.add(run);
        events.publish(ventureId, run.id(), RunEvent.Type.QUEUED, "");
        return run;
    }

    public synchronized AgentRun work(AgentRun run) {
        AgentRun started = run.start(Instant.now().minusSeconds(184));
        save(started);
        events.publish(run.ventureId(), run.id(), RunEvent.Type.STARTED, "");
        return started;
    }

    public synchronized AgentRun submit(AgentRun run, Money cost, Deliverable deliverable, List<Source> read) {
        AgentRun submitted = work(run).submit(Instant.now());
        save(submitted);
        costs.put(run.id(), cost);
        deliverables.put(run.id(), deliverable);
        sources.put(run.id(), read);
        events.publish(run.ventureId(), run.id(), RunEvent.Type.SUBMITTED, "");
        return submitted;
    }

    public synchronized AgentRun approved(AgentRun run, Money cost, Deliverable deliverable, List<Source> read) {
        AgentRun approved = submit(run, cost, deliverable, read).approve();
        save(approved);
        events.publish(run.ventureId(), run.id(), RunEvent.Type.APPROVED, "");
        return approved;
    }

    public synchronized AgentRun fail(AgentRun run, StopReason reason, String detail, Money cost) {
        AgentRun failed = work(run).fail(reason, detail, Instant.now());
        save(failed);
        costs.put(run.id(), cost);
        events.publish(run.ventureId(), run.id(), RunEvent.Type.FAILED, detail);
        return failed;
    }

    public synchronized void markOutdated(UUID runId) {
        outdated.add(runId);
    }

    public synchronized void markPartial(UUID runId) {
        partial.add(runId);
    }

    synchronized void settle(UUID runId, Money value, boolean complete) {
        costs.merge(runId, value, Money::plus);
        reported.add(runId);
        if (complete) {
            partial.remove(runId);
        }
    }

    private Stream<AgentRun> ofAgent(UUID ventureId, String agentId) {
        return runs.stream()
                .filter(run -> run.ventureId().equals(ventureId) && run.agentId().equals(agentId))
                .sorted(Comparator.comparingInt(AgentRun::revision).reversed());
    }

    private AgentRun find(UUID ventureId, UUID runId) {
        return runs.stream()
                .filter(run -> run.id().equals(runId) && run.ventureId().equals(ventureId))
                .findFirst()
                .orElseThrow(() -> new NotFoundException("Execução não encontrada"));
    }

    private void save(AgentRun changed) {
        runs.replaceAll(run -> run.id().equals(changed.id()) ? changed : run);
    }

    private RunSummary summary(AgentRun run) {
        Deliverable deliverable = deliverables.get(run.id());
        return new RunSummary(
                run, costs.getOrDefault(run.id(), Money.ZERO), partial.contains(run.id()), reported.contains(run.id()),
                deliverable == null ? 0 : deliverable.claims().size(),
                deliverable == null ? 0 : deliverable.unsupportedClaims());
    }
}
