package dev.wasdevv.crew.infrastructure.prompt;

import dev.wasdevv.crew.application.port.AgentPrompt;
import dev.wasdevv.crew.application.port.PromptRenderer;
import dev.wasdevv.crew.domain.DomainException;
import dev.wasdevv.crew.domain.catalog.AgentDefinition;
import dev.wasdevv.crew.domain.deliverable.Deliverable;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

public final class TemplatePromptRenderer implements PromptRenderer {

    static final String VENTURE = "venture";
    static final String PREFERENCES = "preferences";
    static final String INPUTS = "inputs";
    static final String REVIEW = "review";
    static final String TODAY = "today";
    static final Set<String> VARIABLES = Set.of(VENTURE, PREFERENCES, INPUTS, REVIEW, TODAY);

    private final FileAgentCatalogSource source;
    private final Clock clock;

    public TemplatePromptRenderer(FileAgentCatalogSource source, Clock clock) {
        this.source = source;
        this.clock = clock;
    }

    @Override
    public AgentPrompt render(AgentDefinition agent, PromptContext context) {
        AgentTemplates templates = source.templates(agent.id());
        String task = templates.task().render(Map.of(
                VENTURE, PromptData.block("venture", PromptData.describe(context.venture())),
                PREFERENCES, preferences(context.venture().extraInstructions()),
                INPUTS, inputs(source.catalog().get(agent.id()), context.approvedInputs()),
                REVIEW, review(context.feedback(), context.previous()),
                TODAY, LocalDate.now(clock).toString()));
        return new AgentPrompt(templates.version(), templates.system(), task);
    }

    private static String preferences(String instructions) {
        return instructions.isEmpty()
                ? "O fundador não registrou preferências."
                : PromptData.block("founder_preferences", instructions);
    }

    private String inputs(AgentDefinition agent, Map<String, Deliverable> approved) {
        if (agent.dependsOn().isEmpty()) {
            return "Este trabalho não depende de entregas anteriores.";
        }
        return source.catalog().all().stream()
                .map(AgentDefinition::id)
                .filter(agent.dependsOn()::contains)
                .map(id -> PromptData.approved(id, required(agent.id(), id, approved)))
                .collect(Collectors.joining("\n\n"));
    }

    private static Deliverable required(String agentId, String dependency, Map<String, Deliverable> approved) {
        Deliverable deliverable = approved.get(dependency);
        if (deliverable == null) {
            throw new DomainException(
                    "prompt.missing_input", agentId + " precisa da entrega aprovada de " + dependency);
        }
        return deliverable;
    }

    private static String review(String feedback, Deliverable previous) {
        boolean commented = feedback != null && !feedback.isBlank();
        if (!commented && previous == null) {
            return "Esta é a primeira versão: ainda não há comentário de revisão.";
        }
        String comment = commented
                ? PromptData.block("review_comment", feedback.strip())
                : "A versão anterior foi devolvida sem comentário.";
        String version = previous == null
                ? "A versão anterior não está disponível."
                : PromptData.block("previous_version", PromptData.describe(previous));
        return comment + "\n\n" + version;
    }
}
