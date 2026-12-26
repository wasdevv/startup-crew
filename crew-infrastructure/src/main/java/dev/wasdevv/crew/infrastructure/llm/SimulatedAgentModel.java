package dev.wasdevv.crew.infrastructure.llm;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.json.JsonMapper;
import dev.wasdevv.crew.application.port.AgentModel;
import dev.wasdevv.crew.application.port.AgentModelException;
import dev.wasdevv.crew.domain.catalog.AgentTool;
import dev.wasdevv.crew.domain.cost.Money;
import dev.wasdevv.crew.domain.cost.TokenUsage;
import dev.wasdevv.crew.domain.deliverable.Citation;
import dev.wasdevv.crew.domain.deliverable.CitationStatus;
import dev.wasdevv.crew.domain.deliverable.Claim;
import dev.wasdevv.crew.domain.deliverable.ClaimKind;
import dev.wasdevv.crew.domain.deliverable.Decision;
import dev.wasdevv.crew.domain.deliverable.Deliverable;
import dev.wasdevv.crew.domain.deliverable.Metric;
import dev.wasdevv.crew.domain.deliverable.Section;
import dev.wasdevv.crew.domain.run.StopReason;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;

public final class SimulatedAgentModel implements AgentModel {

    private static final String RESOURCE = "/llm/simulated-deliverables.json";
    private static final String MODEL = "simulated";
    private static final String TITLE_MARK = "[Simulação] ";
    private static final String SUMMARY_MARK = "Entrega simulada, gerada sem modelo de linguagem. ";
    private static final Pattern EXCERPT =
            Pattern.compile("<source\\s[^>]*?\\bref=\"(S\\d+)\"[^>]*>(.*?)</source>", Pattern.DOTALL);
    private static final Pattern QUOTABLE = Pattern.compile("[^\\s<>&][^\\n<>&]{18,158}[^\\s<>&](?![^\\s.,;:!?])");
    private static final int MOST_FACTS = 3;

    private final Duration pause;
    private final Map<String, Script> scripts;

    public SimulatedAgentModel(Duration pause) {
        this.pause = pause;
        this.scripts = readScripts();
    }

    @Override
    public Deliverable execute(Request request, Session session) {
        Script script = scriptFor(request.prompt().version());
        List<Claim> claims = new ArrayList<>();
        if (request.tools().contains(AgentTool.SEARCH_KNOWLEDGE)) {
            call(session, "tool_use");
            session.toolCalled(AgentTool.SEARCH_KNOWLEDGE, script.query());
            claims.addAll(facts(session.searchKnowledge(script.query())));
        }
        call(session, "end_turn");
        script.assumptions().forEach(text -> claims.add(new Claim(text, ClaimKind.ASSUMPTION, List.of())));
        script.unknowns().forEach(text -> claims.add(new Claim(text, ClaimKind.UNKNOWN, List.of())));
        return new Deliverable(
                TITLE_MARK + script.title(),
                SUMMARY_MARK + script.summary(),
                request.decides() ? Decision.NEEDS_EVIDENCE : null,
                script.sections(),
                script.metrics(),
                claims,
                script.openQuestions());
    }

    private Script scriptFor(String promptVersion) {
        String agentId = promptVersion.split("/", 2)[0];
        Script script = scripts.get(agentId);
        if (script == null) {
            throw new AgentModelException(
                    StopReason.INTERNAL_ERROR, "O modo de demonstração não tem entrega para o agente " + agentId);
        }
        return script;
    }

    private void call(Session session, String stopReason) {
        session.beforeCall();
        waitABit();
        session.afterCall(new Usage(MODEL, TokenUsage.NONE, Optional.of(Money.ZERO), stopReason));
    }

    private void waitABit() {
        try {
            Thread.sleep(pause);
        } catch (InterruptedException interruption) {
            Thread.currentThread().interrupt();
            throw new AgentModelException(StopReason.INTERRUPTED, "A simulação foi interrompida");
        }
    }

    private static List<Claim> facts(String found) {
        return EXCERPT.matcher(found == null ? "" : found)
                .results()
                .flatMap(excerpt -> fact(excerpt).stream())
                .limit(MOST_FACTS)
                .toList();
    }

    private static Optional<Claim> fact(MatchResult excerpt) {
        return QUOTABLE.matcher(excerpt.group(2)).results().findFirst().map(MatchResult::group).map(quote -> new Claim(
                "O material da base de conhecimento registra: “" + quote + "”",
                ClaimKind.FACT,
                List.of(new Citation(excerpt.group(1), quote, CitationStatus.UNCHECKED))));
    }

    private static Map<String, Script> readScripts() {
        try (InputStream input = SimulatedAgentModel.class.getResourceAsStream(RESOURCE)) {
            return JsonMapper.builder().build().readValue(input, new TypeReference<Map<String, Script>>() {});
        } catch (IOException failure) {
            throw new UncheckedIOException("Não foi possível ler as entregas simuladas", failure);
        }
    }

    private record Script(
            String title,
            String query,
            String summary,
            List<Section> sections,
            List<Metric> metrics,
            List<String> assumptions,
            List<String> unknowns,
            List<String> openQuestions) {}
}
