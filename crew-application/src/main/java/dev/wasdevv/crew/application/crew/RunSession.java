package dev.wasdevv.crew.application.crew;

import dev.wasdevv.crew.application.knowledge.KnowledgeService;
import dev.wasdevv.crew.application.port.AgentModel;
import dev.wasdevv.crew.application.port.AgentModelException;
import dev.wasdevv.crew.application.port.CostLedger;
import dev.wasdevv.crew.application.port.CostLedger.Spending;
import dev.wasdevv.crew.application.port.KnowledgeRepository.ChunkHit;
import dev.wasdevv.crew.application.port.LlmCall;
import dev.wasdevv.crew.application.port.RunEvent;
import dev.wasdevv.crew.application.port.RunEvents;
import dev.wasdevv.crew.application.port.RunRepository;
import dev.wasdevv.crew.application.port.Transactions;
import dev.wasdevv.crew.application.port.VentureRepository;
import dev.wasdevv.crew.domain.catalog.AgentTool;
import dev.wasdevv.crew.domain.knowledge.DocumentOrigin;
import dev.wasdevv.crew.domain.run.AgentRun;
import dev.wasdevv.crew.domain.run.StopReason;
import dev.wasdevv.crew.domain.source.Source;
import dev.wasdevv.crew.domain.source.SourceType;
import dev.wasdevv.crew.domain.venture.Venture;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

final class RunSession implements AgentModel.Session {

    private static final int MAXIMUM_DETAIL_LENGTH = 300;
    private static final Pattern SOURCE_TAG = Pattern.compile("<(?=\\s*/?\\s*source\\b)", Pattern.CASE_INSENSITIVE);

    private final AgentRun run;
    private final String workerId;
    private final Duration lease;
    private final RunRepository runs;
    private final VentureRepository ventures;
    private final CostLedger ledger;
    private final RunEvents events;
    private final KnowledgeService knowledge;
    private final Transactions transactions;
    private final Clock clock;
    private final SourceRegistry sources = new SourceRegistry();

    RunSession(
            AgentRun run,
            String workerId,
            Duration lease,
            RunRepository runs,
            VentureRepository ventures,
            CostLedger ledger,
            RunEvents events,
            KnowledgeService knowledge,
            Transactions transactions,
            Clock clock) {
        this.run = run;
        this.workerId = workerId;
        this.lease = lease;
        this.runs = runs;
        this.ventures = ventures;
        this.ledger = ledger;
        this.events = events;
        this.knowledge = knowledge;
        this.transactions = transactions;
        this.clock = clock;
    }

    List<Source> sources() {
        return sources.all();
    }

    @Override
    public void beforeCall() {
        if (Thread.currentThread().isInterrupted()) {
            throw new AgentModelException(StopReason.INTERRUPTED, "Execução interrompida antes da chamada");
        }
        if (!runs.renewLease(run.id(), workerId, clock.instant(), lease)) {
            throw new LeaseLostException();
        }
        Venture venture = ventures.find(run.ventureId()).orElseThrow(LeaseLostException::new);
        Spending spending = ledger.ofVenture(run.ventureId());
        if (spending.partial()) {
            throw new AgentModelException(StopReason.COST_UNKNOWN, "Custo desconhecido na startup");
        }
        if (!venture.budget().covers(spending.known())) {
            throw new AgentModelException(StopReason.BUDGET_EXHAUSTED, "Teto de gasto atingido");
        }
    }

    @Override
    public void afterCall(AgentModel.Usage usage) {
        Interruption.shield(() -> {
            ledger.record(new LlmCall(
                    run.ventureId(),
                    run.id(),
                    usage.model(),
                    usage.tokens(),
                    usage.cost(),
                    usage.stopReason(),
                    clock.instant()));
            publish(
                    RunEvent.Type.MODEL_ANSWERED,
                    usage.cost().isPresent() ? "Resposta do modelo" : "Resposta do modelo com custo desconhecido");
        });
    }

    @Override
    public String searchKnowledge(String query) {
        List<ChunkHit> hits = knowledge.search(run.ventureId(), query);
        if (hits.isEmpty()) {
            return "Nenhum trecho encontrado na base de conhecimento.";
        }
        return hits.stream().map(this::register).collect(Collectors.joining("\n"));
    }

    @Override
    public String registerSource(SourceType type, String title, String location, String text) {
        String key = location == null || location.isBlank()
                ? "unlocated:" + type + ":" + title + ":" + text
                : "location:" + location.strip();
        return sources.register(key, type, title, location, text).ref();
    }

    @Override
    public void toolCalled(AgentTool tool, String detail) {
        String text = detail == null ? "" : detail.replaceAll("[\\s\\x00]+", " ").strip();
        String action = switch (tool) {
            case SEARCH_KNOWLEDGE -> "Busca na base: ";
            case WEB_SEARCH -> "Busca na web: ";
            case WEB_FETCH -> "Leitura de página: ";
        };
        publish(RunEvent.Type.TOOL_CALLED, action + shorten(text));
    }

    private String register(ChunkHit hit) {
        SourceType type =
                hit.document().origin() == DocumentOrigin.DELIVERABLE ? SourceType.DELIVERABLE : SourceType.DOCUMENT;
        Source source = sources.register(
                "chunk:" + hit.document().id() + ":" + hit.chunk().position(),
                type,
                hit.document().name(),
                hit.chunk().location(),
                hit.chunk().text());
        return "<source ref=\"" + source.ref() + "\" title=\"" + attribute(source.title()) + "\" location=\""
                + attribute(source.location()) + "\">\n"
                + SOURCE_TAG.matcher(source.text()).replaceAll("<\u200B")
                + "\n</source>";
    }

    private void publish(RunEvent.Type type, String detail) {
        transactions.run(() -> events.publish(run.ventureId(), run.id(), type, detail));
    }

    private static String attribute(String value) {
        return value.replaceAll("\\s+", " ").replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;");
    }

    private static String shorten(String text) {
        if (text.length() <= MAXIMUM_DETAIL_LENGTH) {
            return text;
        }
        int end = Character.isHighSurrogate(text.charAt(MAXIMUM_DETAIL_LENGTH - 1))
                ? MAXIMUM_DETAIL_LENGTH - 1
                : MAXIMUM_DETAIL_LENGTH;
        return text.substring(0, end) + "…";
    }
}
