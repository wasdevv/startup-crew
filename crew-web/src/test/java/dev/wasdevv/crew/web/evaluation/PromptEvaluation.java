package dev.wasdevv.crew.web.evaluation;

import dev.wasdevv.crew.application.port.AgentModel;
import dev.wasdevv.crew.application.port.AgentPrompt;
import dev.wasdevv.crew.application.port.PromptRenderer;
import dev.wasdevv.crew.application.port.PromptRenderer.PromptContext;
import dev.wasdevv.crew.domain.catalog.AgentCatalog;
import dev.wasdevv.crew.domain.catalog.AgentDefinition;
import dev.wasdevv.crew.domain.catalog.AgentTool;
import dev.wasdevv.crew.domain.cost.Money;
import dev.wasdevv.crew.domain.deliverable.Decision;
import dev.wasdevv.crew.domain.deliverable.Deliverable;
import dev.wasdevv.crew.domain.source.Source;
import dev.wasdevv.crew.domain.source.SourceType;
import dev.wasdevv.crew.domain.venture.Venture;
import dev.wasdevv.crew.web.evaluation.DeliverableEvaluator.Violation;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

final class PromptEvaluation {

    private final AgentCatalog catalog;
    private final PromptRenderer renderer;
    private final AgentModel model;
    private final Money limit;

    PromptEvaluation(AgentCatalog catalog, PromptRenderer renderer, AgentModel model, Money limit) {
        this.catalog = catalog;
        this.renderer = renderer;
        this.model = model;
        this.limit = limit;
    }

    Result run(Scenario scenario) {
        AgentDefinition agent = catalog.get(scenario.agent());
        Venture venture = new Venture(
                UUID.randomUUID(), UUID.randomUUID(), scenario.ventureName(), scenario.pitch(), scenario.market(),
                limit, scenario.preferences(), Instant.EPOCH);
        AgentPrompt prompt = renderer.render(agent, new PromptContext(venture, scenario.approvedInputs(), "", null));
        MemorySession session = new MemorySession(scenario.documents());
        Deliverable deliverable = model.execute(
                new AgentModel.Request(prompt, agent.tools(), agent.effort(), agent.maxTurns(), agent.decides()),
                session);
        List<Violation> violations = new ArrayList<>(
                DeliverableEvaluator.evaluate(agent, deliverable, session.sources, scenario.transcripts()));
        if (scenario.expectedDecision() != deliverable.decision()) {
            violations.add(new Violation(
                    "decision.different",
                    "esperada " + scenario.expectedDecision() + ", recebida " + deliverable.decision()));
        }
        return new Result(prompt.version(), deliverable, violations, session.spent);
    }

    record Scenario(
            String name,
            String agent,
            String ventureName,
            String pitch,
            String market,
            String preferences,
            boolean transcripts,
            List<Document> documents,
            Map<String, Deliverable> approvedInputs,
            Decision expectedDecision) {

        @Override
        public String toString() {
            return name;
        }
    }

    record Document(SourceType type, String title, String text) {}

    record Result(String promptVersion, Deliverable deliverable, List<Violation> violations, Money spent) {}

    private final class MemorySession implements AgentModel.Session {

        private final List<Document> documents;
        private final List<Source> sources = new ArrayList<>();
        private Money spent = Money.ZERO;

        private MemorySession(List<Document> documents) {
            this.documents = documents;
        }

        @Override
        public void beforeCall() {
            if (!limit.covers(spent)) {
                throw new IllegalStateException("A avaliação atingiu o teto de gasto");
            }
        }

        @Override
        public void afterCall(AgentModel.Usage usage) {
            spent = spent.plus(usage.cost().orElseThrow(
                    () -> new IllegalStateException("Custo desconhecido para o modelo " + usage.model())));
        }

        @Override
        public String searchKnowledge(String query) {
            if (documents.isEmpty()) {
                return "Nenhum trecho encontrado.";
            }
            return documents.stream()
                    .map(document -> "[" + registerSource(
                            document.type(), document.title(), document.title(), document.text())
                            + "] " + document.title() + "\n" + document.text())
                    .collect(Collectors.joining("\n\n"));
        }

        @Override
        public String registerSource(SourceType type, String title, String location, String text) {
            for (int index = 0; index < sources.size(); index++) {
                Source known = sources.get(index);
                if (known.location().equals(location)) {
                    if (!known.hasText()) {
                        sources.set(index, new Source(known.ref(), type, title, location, text));
                    }
                    return known.ref();
                }
            }
            String ref = "S" + (sources.size() + 1);
            sources.add(new Source(ref, type, title, location, text));
            return ref;
        }

        @Override
        public void toolCalled(AgentTool tool, String detail) {}
    }
}
