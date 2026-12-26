package dev.wasdevv.crew.application.crew;

import dev.wasdevv.crew.application.knowledge.KnowledgeService;
import dev.wasdevv.crew.application.port.AgentCatalogSource;
import dev.wasdevv.crew.application.port.AgentModel;
import dev.wasdevv.crew.application.port.AgentModelException;
import dev.wasdevv.crew.application.port.AgentPrompt;
import dev.wasdevv.crew.application.port.CostLedger;
import dev.wasdevv.crew.application.port.DeliverableRepository;
import dev.wasdevv.crew.application.port.PromptRenderer;
import dev.wasdevv.crew.application.port.PromptRenderer.PromptContext;
import dev.wasdevv.crew.application.port.RunEvent;
import dev.wasdevv.crew.application.port.RunEvents;
import dev.wasdevv.crew.application.port.RunRepository;
import dev.wasdevv.crew.application.port.RunSummary;
import dev.wasdevv.crew.application.port.SourceRepository;
import dev.wasdevv.crew.application.port.Transactions;
import dev.wasdevv.crew.application.port.VentureRepository;
import dev.wasdevv.crew.domain.catalog.AgentDefinition;
import dev.wasdevv.crew.domain.deliverable.CitationChecker;
import dev.wasdevv.crew.domain.deliverable.CitationStatus;
import dev.wasdevv.crew.domain.deliverable.Deliverable;
import dev.wasdevv.crew.domain.run.AgentRun;
import dev.wasdevv.crew.domain.run.RunStatus;
import dev.wasdevv.crew.domain.run.StopReason;
import dev.wasdevv.crew.domain.source.Source;
import dev.wasdevv.crew.domain.venture.Venture;
import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class DefaultRunExecutor implements RunExecutor {

    private static final Logger LOG = System.getLogger(DefaultRunExecutor.class.getName());
    private static final int RECOVERY_BATCH = 100;

    private final AgentCatalogSource catalogs;
    private final VentureRepository ventures;
    private final RunRepository runs;
    private final DeliverableRepository deliverables;
    private final SourceRepository sources;
    private final RunEvents events;
    private final CostLedger ledger;
    private final KnowledgeService knowledge;
    private final PromptRenderer prompts;
    private final AgentModel model;
    private final Transactions transactions;
    private final Clock clock;
    private final Duration lease;
    private final CitationChecker citations = new CitationChecker();

    public DefaultRunExecutor(
            AgentCatalogSource catalogs,
            VentureRepository ventures,
            RunRepository runs,
            DeliverableRepository deliverables,
            SourceRepository sources,
            RunEvents events,
            CostLedger ledger,
            KnowledgeService knowledge,
            PromptRenderer prompts,
            AgentModel model,
            Transactions transactions,
            Clock clock,
            Duration lease) {
        this.catalogs = catalogs;
        this.ventures = ventures;
        this.runs = runs;
        this.deliverables = deliverables;
        this.sources = sources;
        this.events = events;
        this.ledger = ledger;
        this.knowledge = knowledge;
        this.prompts = prompts;
        this.model = model;
        this.transactions = transactions;
        this.clock = clock;
        this.lease = lease;
    }

    @Override
    public void execute(AgentRun claimed, String workerId) {
        AgentRun run = claimed;
        try {
            publish(run, RunEvent.Type.STARTED, "Revisão " + run.revision() + " começou");
            AgentDefinition agent = catalogs.catalog().get(run.agentId());
            AgentPrompt prompt = prompts.render(agent, context(run));
            run = run.renderedWith(prompt.version());
            RunSession session = new RunSession(
                    run, workerId, lease, runs, ventures, ledger, events, knowledge, transactions, clock);
            Deliverable answer = model.execute(
                    new AgentModel.Request(prompt, agent.tools(), agent.effort(), agent.maxTurns(), agent.decides()),
                    session);
            submit(run, workerId, answer, session.sources());
        } catch (LeaseLostException lost) {
            LOG.log(Level.WARNING, "Execução " + run.id() + " abandonada por " + workerId + ": lease perdido");
        } catch (Throwable failure) {
            fail(run, workerId, failure);
        }
    }

    @Override
    public int recoverExpired() {
        Instant now = clock.instant();
        int recovered = 0;
        for (AgentRun run : runs.expired(now, RECOVERY_BATCH)) {
            AgentRun failed = run.fail(StopReason.INTERRUPTED, detail(StopReason.INTERRUPTED), now);
            boolean changed = transactions.inTransaction(() -> {
                if (!runs.interrupt(failed, now)) {
                    return false;
                }
                events.publish(run.ventureId(), run.id(), RunEvent.Type.FAILED, failed.failureDetail());
                return true;
            });
            if (changed) {
                recovered++;
            }
        }
        return recovered;
    }

    private PromptContext context(AgentRun run) {
        Venture venture = ventures.find(run.ventureId()).orElseThrow(LeaseLostException::new);
        Map<UUID, Deliverable> found = deliverables.findAll(run.inputs().values());
        Map<String, Deliverable> inputs = new HashMap<>();
        run.inputs().forEach((agentId, inputRunId) -> {
            Deliverable deliverable = found.get(inputRunId);
            if (deliverable == null) {
                throw new IllegalStateException("Entrega de entrada ausente: " + inputRunId);
            }
            inputs.put(agentId, deliverable);
        });
        return new PromptContext(venture, inputs, run.feedback(), previous(run));
    }

    private Deliverable previous(AgentRun run) {
        if (run.feedback().isEmpty()) {
            return null;
        }
        return runs.history(run.ventureId(), run.agentId()).stream()
                .map(RunSummary::run)
                .filter(other -> other.revision() < run.revision())
                .filter(other -> other.status() == RunStatus.CHANGES_REQUESTED)
                .max(Comparator.comparingInt(AgentRun::revision))
                .flatMap(other -> deliverables.find(other.id()))
                .orElse(null);
    }

    private void submit(AgentRun run, String workerId, Deliverable answer, List<Source> registered) {
        Deliverable checked = citations.check(answer, registered);
        AgentRun submitted = run.submit(clock.instant());
        Interruption.shield(() -> transactions.run(() -> {
            if (!runs.finish(submitted, workerId)) {
                throw new LeaseLostException();
            }
            deliverables.save(run.id(), checked);
            sources.saveAll(run.id(), registered);
            events.publish(run.ventureId(), run.id(), RunEvent.Type.CITATIONS_CHECKED, citationSummary(checked));
            events.publish(run.ventureId(), run.id(), RunEvent.Type.SUBMITTED, "Entrega pronta para revisão");
        }));
    }

    private void fail(AgentRun run, String workerId, Throwable failure) {
        StopReason reason = reasonOf(failure);
        Level level = reason == StopReason.INTERNAL_ERROR ? Level.ERROR : Level.WARNING;
        LOG.log(level, "Execução " + run.id() + " parou com " + reason, failure);
        AgentRun failed = run.fail(reason, detail(reason), clock.instant());
        Interruption.shield(() -> transactions.run(() -> {
            if (runs.finish(failed, workerId)) {
                events.publish(run.ventureId(), run.id(), RunEvent.Type.FAILED, failed.failureDetail());
            }
        }));
    }

    private void publish(AgentRun run, RunEvent.Type type, String detail) {
        transactions.run(() -> events.publish(run.ventureId(), run.id(), type, detail));
    }

    private static StopReason reasonOf(Throwable failure) {
        if (Interruption.caused(failure)) {
            return StopReason.INTERRUPTED;
        }
        return failure instanceof AgentModelException known ? known.reason() : StopReason.INTERNAL_ERROR;
    }

    private static String citationSummary(Deliverable deliverable) {
        long total = deliverable.claims().stream()
                .mapToLong(claim -> claim.citations().size())
                .sum();
        long verified = deliverable.claims().stream()
                .flatMap(claim -> claim.citations().stream())
                .filter(citation -> citation.status() == CitationStatus.VERIFIED)
                .count();
        return "Citações conferidas: " + verified + " de " + total + ". Afirmações não comprovadas: "
                + deliverable.unsupportedClaims();
    }

    private static String detail(StopReason reason) {
        return switch (reason) {
            case BUDGET_EXHAUSTED -> "O teto de gasto foi atingido. Aumente o teto para continuar";
            case COST_UNKNOWN -> "Há uma chamada com custo desconhecido. Informe o valor cobrado para continuar";
            case TURN_LIMIT -> "O agente usou todas as rodadas sem concluir a entrega";
            case REFUSED -> "O modelo se recusou a responder a este pedido";
            case INVALID_OUTPUT -> "O modelo devolveu uma entrega fora do formato esperado";
            case PROVIDER_ERROR -> "O provedor do modelo falhou ou está indisponível";
            case INTERRUPTED -> "A execução foi interrompida. Ela não recomeça sozinha porque repetir gera novo gasto";
            case INTERNAL_ERROR -> "Erro interno. O detalhe está no log do servidor";
        };
    }
}
