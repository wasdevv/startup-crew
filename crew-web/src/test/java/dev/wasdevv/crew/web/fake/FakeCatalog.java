package dev.wasdevv.crew.web.fake;

import dev.wasdevv.crew.application.port.AgentCatalogSource;
import dev.wasdevv.crew.domain.catalog.AgentCatalog;
import dev.wasdevv.crew.domain.catalog.AgentDefinition;
import dev.wasdevv.crew.domain.catalog.AgentTool;
import dev.wasdevv.crew.domain.catalog.Effort;
import java.util.List;
import java.util.Set;

public final class FakeCatalog implements AgentCatalogSource {

    private final AgentCatalog catalog = new AgentCatalog(List.of(
            agent("problem-scout", 1, "Pesquisa", "Investigador do problema",
                    "Confirma se o problema existe, quem sofre com ele e como resolve hoje.", Set.of(), false),
            agent("buyer-calls", 2, "Clientes", "Conversas com compradores",
                    "Monta o roteiro de entrevistas e resume o que os compradores disseram.",
                    Set.of("problem-scout"), false),
            agent("market-size", 3, "Mercado", "Tamanho do mercado",
                    "Estima quantas empresas compram e quanto pagam.", Set.of("problem-scout"), false),
            agent("rival-check", 4, "Mercado", "Análise de concorrentes",
                    "Compara as opções que o cliente já tem, com preço e pontos fracos.",
                    Set.of("problem-scout"), false),
            agent("go-or-no-go", 5, "Decisão", "Seguir ou parar",
                    "Lê todas as entregas aprovadas e recomenda seguir ou parar.",
                    Set.of("problem-scout", "buyer-calls", "market-size", "rival-check"), true)));

    @Override
    public AgentCatalog catalog() {
        return catalog;
    }

    private static AgentDefinition agent(
            String id, int position, String department, String name, String mission, Set<String> dependsOn,
            boolean decides) {
        return new AgentDefinition(
                id, department, position, name, mission, dependsOn,
                decides ? Set.of(AgentTool.SEARCH_KNOWLEDGE) : Set.of(AgentTool.values()),
                id + "/1-3f9a2c1b", decides ? Effort.HIGH : Effort.MEDIUM, 12, decides);
    }
}
