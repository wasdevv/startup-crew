package dev.wasdevv.crew.application.crew;

import dev.wasdevv.crew.application.NotFoundException;
import dev.wasdevv.crew.application.knowledge.KnowledgeService;
import dev.wasdevv.crew.application.port.AgentCatalogSource;
import dev.wasdevv.crew.application.port.CostLedger;
import dev.wasdevv.crew.application.port.CostLedger.Spending;
import dev.wasdevv.crew.application.port.DeliverableRepository;
import dev.wasdevv.crew.application.port.RunDispatcher;
import dev.wasdevv.crew.application.port.RunEvent;
import dev.wasdevv.crew.application.port.RunEvents;
import dev.wasdevv.crew.application.port.RunRepository;
import dev.wasdevv.crew.application.port.RunSummary;
import dev.wasdevv.crew.application.port.SourceRepository;
import dev.wasdevv.crew.application.port.Transactions;
import dev.wasdevv.crew.application.port.VentureRepository;
import dev.wasdevv.crew.domain.DomainException;
import dev.wasdevv.crew.domain.catalog.AgentCatalog;
import dev.wasdevv.crew.domain.catalog.AgentDefinition;
import dev.wasdevv.crew.domain.deliverable.Deliverable;
import dev.wasdevv.crew.domain.run.AgentRun;
import dev.wasdevv.crew.domain.run.RunStatus;
import dev.wasdevv.crew.domain.venture.Venture;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

public final class DefaultCrewService implements CrewService {

    static final int MAXIMUM_FEEDBACK_LENGTH = 4000;

    private static final Logger LOG = System.getLogger(DefaultCrewService.class.getName());

    private final AgentCatalogSource catalogs;
    private final VentureRepository ventures;
    private final RunRepository runs;
    private final DeliverableRepository deliverables;
    private final SourceRepository sources;
    private final RunEvents events;
    private final CostLedger ledger;
    private final KnowledgeService knowledge;
    private final RunDispatcher dispatcher;
    private final Transactions transactions;
    private final Clock clock;

    public DefaultCrewService(
            AgentCatalogSource catalogs,
            VentureRepository ventures,
            RunRepository runs,
            DeliverableRepository deliverables,
            SourceRepository sources,
            RunEvents events,
            CostLedger ledger,
            KnowledgeService knowledge,
            RunDispatcher dispatcher,
            Transactions transactions,
            Clock clock) {
        this.catalogs = catalogs;
        this.ventures = ventures;
        this.runs = runs;
        this.deliverables = deliverables;
        this.sources = sources;
        this.events = events;
        this.ledger = ledger;
        this.knowledge = knowledge;
        this.dispatcher = dispatcher;
        this.transactions = transactions;
        this.clock = clock;
    }

    @Override
    public Board board(UUID ventureId, UUID ownerId) {
        Venture venture = ventures.findOwned(ventureId, ownerId).orElseThrow(DefaultCrewService::ventureNotFound);
        AgentCatalog catalog = catalogs.catalog();
        Map<String, RunSummary> latest = latestByAgent(ventureId);
        Freshness freshness = new Freshness(runs.approved(ventureId));
        List<Station> stations = catalog.all().stream()
                .map(agent -> station(catalog, agent, Optional.ofNullable(latest.get(agent.id())), freshness))
                .toList();
        return new Board(venture, stations, ledger.ofVenture(ventureId));
    }

    @Override
    public RunDetail run(UUID ventureId, UUID runId, UUID ownerId) {
        Venture venture = ventures.findOwned(ventureId, ownerId).orElseThrow(DefaultCrewService::ventureNotFound);
        AgentRun run = inVenture(ventureId, runId);
        List<RunSummary> history = runs.history(ventureId, run.agentId());
        RunSummary summary = history.stream()
                .filter(candidate -> candidate.run().id().equals(runId))
                .findFirst()
                .orElseThrow(DefaultCrewService::runNotFound);
        return new RunDetail(
                venture,
                catalogs.catalog().get(run.agentId()),
                summary,
                deliverables.find(runId),
                sources.findByRun(runId),
                events.ofRun(runId),
                history,
                new Freshness(runs.approved(ventureId)).isOutdated(run));
    }

    @Override
    public AgentRun start(UUID ventureId, String agentId, UUID ownerId) {
        AgentRun queued = transactions.inTransaction(() -> {
            Venture venture = lock(ventureId, ownerId);
            AgentCatalog catalog = catalogs.catalog();
            AgentDefinition agent = catalog.get(agentId);
            Optional<RunSummary> latest = Optional.ofNullable(latestByAgent(ventureId).get(agentId));
            Freshness freshness = new Freshness(runs.approved(ventureId));
            requireInactive(agent, latest);
            requireDependencies(catalog, agent, freshness);
            requireBudget(venture);
            AgentRun run = enqueue(ventureId, agent, latest, freshness, pendingFeedback(latest));
            publishQueued(run);
            return run;
        });
        dispatcher.runQueued();
        return queued;
    }

    @Override
    public List<AgentRun> startReady(UUID ventureId, UUID ownerId) {
        List<AgentRun> queued = transactions.inTransaction(() -> {
            Venture venture = lock(ventureId, ownerId);
            AgentCatalog catalog = catalogs.catalog();
            Map<String, RunSummary> latest = latestByAgent(ventureId);
            Freshness freshness = new Freshness(runs.approved(ventureId));
            List<AgentDefinition> startable = catalog.all().stream()
                    .filter(agent -> freshness.approved(agent.id()) == null)
                    .filter(agent -> !isActive(Optional.ofNullable(latest.get(agent.id()))))
                    .filter(agent -> catalog.isReady(agent.id(), freshness.approvedAgents()))
                    .toList();
            if (startable.isEmpty()) {
                return List.<AgentRun>of();
            }
            requireBudget(venture);
            List<AgentRun> started = startable.stream()
                    .map(agent -> {
                        Optional<RunSummary> last = Optional.ofNullable(latest.get(agent.id()));
                        return enqueue(ventureId, agent, last, freshness, pendingFeedback(last));
                    })
                    .toList();
            started.forEach(this::publishQueued);
            return started;
        });
        if (!queued.isEmpty()) {
            dispatcher.runQueued();
        }
        return queued;
    }

    @Override
    public void approve(UUID ventureId, UUID runId, UUID ownerId) {
        ventures.findOwned(ventureId, ownerId).orElseThrow(DefaultCrewService::ventureNotFound);
        AgentRun run = inVenture(ventureId, runId);
        if (run.status() == RunStatus.APPROVED) {
            return;
        }
        run.approve();
        Deliverable deliverable = deliverables
                .find(runId)
                .orElseThrow(() -> new IllegalStateException("Execução em revisão sem entrega: " + runId));
        index(run, deliverable);
        Optional<DomainException> rejection = transactions.inTransaction(() -> {
            lock(ventureId, ownerId);
            return confirmApproval(ventureId, runId);
        });
        if (rejection.isPresent()) {
            throw rejection.get();
        }
    }

    @Override
    public AgentRun requestChanges(UUID ventureId, UUID runId, UUID ownerId, String feedback) {
        String comment = feedback == null ? "" : feedback.strip();
        if (comment.isEmpty()) {
            throw new DomainException("run.feedback_required", "Escreva o que precisa mudar");
        }
        if (comment.length() > MAXIMUM_FEEDBACK_LENGTH) {
            throw new DomainException(
                    "run.feedback_too_long", "O comentário passa de " + MAXIMUM_FEEDBACK_LENGTH + " caracteres");
        }
        AgentRun queued = transactions.inTransaction(() -> {
            Venture venture = lock(ventureId, ownerId);
            AgentRun current = inVenture(ventureId, runId);
            AgentRun returned = current.requestChanges();
            AgentCatalog catalog = catalogs.catalog();
            AgentDefinition agent = catalog.get(current.agentId());
            Optional<RunSummary> latest = Optional.ofNullable(latestByAgent(ventureId).get(agent.id()));
            Freshness freshness = new Freshness(runs.approved(ventureId));
            requireInactive(agent, latest.filter(last -> !last.run().id().equals(runId)));
            requireDependencies(catalog, agent, freshness);
            requireBudget(venture);
            change(returned, current.status());
            knowledge.removeDeliverable(runId);
            AgentRun next = enqueue(ventureId, agent, latest, freshness, comment);
            events.publish(ventureId, runId, RunEvent.Type.CHANGES_REQUESTED, comment);
            publishQueued(next);
            return next;
        });
        dispatcher.runQueued();
        return queued;
    }

    @Override
    public void cancel(UUID ventureId, UUID runId, UUID ownerId) {
        transactions.run(() -> {
            lock(ventureId, ownerId);
            AgentRun current = inVenture(ventureId, runId);
            change(current.cancel(clock.instant()), current.status());
            events.publish(ventureId, runId, RunEvent.Type.CANCELLED, "Cancelada antes de começar");
        });
    }

    private void index(AgentRun run, Deliverable deliverable) {
        String agentName = catalogs.catalog().get(run.agentId()).name();
        try {
            knowledge.indexDeliverable(run.ventureId(), run.id(), agentName, deliverable);
        } catch (RuntimeException failure) {
            LOG.log(Level.ERROR, "Falha ao indexar a entrega da execução " + run.id(), failure);
            throw new DomainException(
                    "approval.index_failed",
                    "Não foi possível guardar a entrega na base de conhecimento. "
                            + "Ela continua aguardando revisão. Tente aprovar de novo");
        }
    }

    private Optional<DomainException> confirmApproval(UUID ventureId, UUID runId) {
        AgentRun current = inVenture(ventureId, runId);
        if (current.status() == RunStatus.APPROVED) {
            return Optional.empty();
        }
        AgentRun approved;
        try {
            approved = current.approve();
        } catch (DomainException rejected) {
            knowledge.removeDeliverable(runId);
            return Optional.of(rejected);
        }
        Optional<AgentRun> previous =
                Optional.ofNullable(new Freshness(runs.approved(ventureId)).approved(current.agentId()));
        previous.ifPresent(replaced -> {
            change(replaced.requestChanges(), replaced.status());
            knowledge.removeDeliverable(replaced.id());
        });
        change(approved, current.status());
        previous.ifPresent(replaced -> events.publish(
                ventureId,
                replaced.id(),
                RunEvent.Type.CHANGES_REQUESTED,
                "Substituída pela revisão " + current.revision()));
        events.publish(ventureId, runId, RunEvent.Type.APPROVED, "Revisão " + current.revision() + " aprovada");
        return Optional.empty();
    }

    private static Station station(
            AgentCatalog catalog, AgentDefinition agent, Optional<RunSummary> latest, Freshness freshness) {
        boolean active = isActive(latest);
        AgentRun relevant = active ? latest.orElseThrow().run() : freshness.approved(agent.id());
        return new Station(
                agent,
                latest,
                !active && catalog.isReady(agent.id(), freshness.approvedAgents()),
                relevant != null && freshness.isOutdated(relevant),
                missing(catalog, agent, freshness));
    }

    private static void requireInactive(AgentDefinition agent, Optional<RunSummary> latest) {
        if (isActive(latest)) {
            throw new DomainException(
                    "run.already_active", agent.name() + " já tem uma execução em andamento ou aguardando revisão");
        }
    }

    private static void requireDependencies(AgentCatalog catalog, AgentDefinition agent, Freshness freshness) {
        List<String> missing = missing(catalog, agent, freshness);
        if (!missing.isEmpty()) {
            throw new DomainException(
                    "run.dependencies_missing", "Aprove antes a entrega de: " + String.join(", ", missing));
        }
    }

    private void requireBudget(Venture venture) {
        Spending spending = ledger.ofVenture(venture.id());
        if (spending.partial()) {
            throw new DomainException(
                    "budget.cost_unknown",
                    "Há chamadas com custo desconhecido nesta startup. Informe o valor cobrado para continuar");
        }
        if (!venture.budget().covers(spending.known())) {
            throw new DomainException(
                    "budget.exhausted", "O teto de gasto foi atingido. Aumente o teto para continuar");
        }
    }

    private AgentRun enqueue(
            UUID ventureId,
            AgentDefinition agent,
            Optional<RunSummary> latest,
            Freshness freshness,
            String feedback) {
        AgentRun run = AgentRun.queue(
                UUID.randomUUID(),
                ventureId,
                agent.id(),
                latest.map(last -> last.run().revision() + 1).orElse(1),
                freshness.inputsFor(agent.dependsOn()),
                feedback,
                agent.promptVersion(),
                clock.instant());
        runs.insert(run);
        return run;
    }

    private void publishQueued(AgentRun run) {
        events.publish(
                run.ventureId(), run.id(), RunEvent.Type.QUEUED, "Revisão " + run.revision() + " entrou na fila");
    }

    private void change(AgentRun next, RunStatus expected) {
        if (!runs.update(next, expected.name())) {
            throw new DomainException("run.invalid_transition", "A execução mudou de estado. Recarregue a página");
        }
    }

    private static String pendingFeedback(Optional<RunSummary> latest) {
        return latest.map(RunSummary::run)
                .filter(run -> run.status() == RunStatus.FAILED || run.status() == RunStatus.CANCELLED)
                .map(AgentRun::feedback)
                .orElse("");
    }

    private static boolean isActive(Optional<RunSummary> latest) {
        return latest.filter(summary -> summary.run().status().isActive()).isPresent();
    }

    private static List<String> missing(AgentCatalog catalog, AgentDefinition agent, Freshness freshness) {
        return catalog.all().stream()
                .filter(candidate -> agent.dependsOn().contains(candidate.id()))
                .filter(candidate -> freshness.approved(candidate.id()) == null)
                .map(AgentDefinition::name)
                .toList();
    }

    private Map<String, RunSummary> latestByAgent(UUID ventureId) {
        return runs.latestByAgent(ventureId).stream()
                .collect(Collectors.toMap(summary -> summary.run().agentId(), Function.identity()));
    }

    private Venture lock(UUID ventureId, UUID ownerId) {
        return ventures.lockOwned(ventureId, ownerId).orElseThrow(DefaultCrewService::ventureNotFound);
    }

    private AgentRun inVenture(UUID ventureId, UUID runId) {
        return runs.findInVenture(runId, ventureId).orElseThrow(DefaultCrewService::runNotFound);
    }

    private static NotFoundException ventureNotFound() {
        return new NotFoundException("Startup não encontrada");
    }

    private static NotFoundException runNotFound() {
        return new NotFoundException("Execução não encontrada");
    }
}
