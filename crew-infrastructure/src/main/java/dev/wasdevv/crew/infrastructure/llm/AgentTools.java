package dev.wasdevv.crew.infrastructure.llm;

import com.anthropic.core.JsonValue;
import com.anthropic.models.beta.messages.BetaTool;
import com.anthropic.models.beta.messages.BetaToolUnion;
import com.anthropic.models.beta.messages.BetaWebFetchTool20260318;
import com.anthropic.models.beta.messages.BetaWebSearchTool20260318;
import dev.wasdevv.crew.domain.catalog.AgentTool;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

final class AgentTools {

    static final String SEARCH_KNOWLEDGE = "search_knowledge";

    private final AnthropicSettings settings;

    AgentTools(AnthropicSettings settings) {
        this.settings = settings;
    }

    List<BetaToolUnion> definitions(Set<AgentTool> tools) {
        return tools.stream().sorted().map(this::definition).toList();
    }

    private BetaToolUnion definition(AgentTool tool) {
        return switch (tool) {
            case SEARCH_KNOWLEDGE -> BetaToolUnion.ofBetaTool(searchKnowledge());
            case WEB_SEARCH -> BetaToolUnion.ofWebSearchTool20260318(BetaWebSearchTool20260318.builder()
                    .addAllowedCaller(BetaWebSearchTool20260318.AllowedCaller.DIRECT)
                    .maxUses(settings.webSearchMaxUses())
                    .build());
            case WEB_FETCH -> BetaToolUnion.ofWebFetchTool20260318(BetaWebFetchTool20260318.builder()
                    .addAllowedCaller(BetaWebFetchTool20260318.AllowedCaller.DIRECT)
                    .maxUses(settings.webFetchMaxUses())
                    .maxContentTokens(settings.webFetchMaxContentTokens())
                    .build());
        };
    }

    private static BetaTool searchKnowledge() {
        Map<String, String> query = new TreeMap<>(Map.of(
                "type", "string", "description", "O que procurar, em linguagem natural."));
        return BetaTool.builder()
                .name(SEARCH_KNOWLEDGE)
                .description("Procura trechos nos documentos enviados pelo fundador e nas entregas aprovadas. "
                        + "Use antes de afirmar algo sobre a ideia, os clientes ou o mercado. "
                        + "Cada trecho vem com uma referência, como S1, para usar em sourceRef.")
                .strict(true)
                .inputSchema(BetaTool.InputSchema.builder()
                        .properties(BetaTool.InputSchema.Properties.builder()
                                .putAdditionalProperty("query", JsonValue.from(query))
                                .build())
                        .addRequired("query")
                        .putAdditionalProperty("additionalProperties", JsonValue.from(false))
                        .build())
                .build();
    }
}
