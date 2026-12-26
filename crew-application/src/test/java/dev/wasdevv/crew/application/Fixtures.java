package dev.wasdevv.crew.application;

import dev.wasdevv.crew.domain.catalog.AgentCatalog;
import dev.wasdevv.crew.domain.catalog.AgentDefinition;
import dev.wasdevv.crew.domain.catalog.Effort;
import dev.wasdevv.crew.domain.cost.Money;
import dev.wasdevv.crew.domain.deliverable.Citation;
import dev.wasdevv.crew.domain.deliverable.CitationStatus;
import dev.wasdevv.crew.domain.deliverable.Claim;
import dev.wasdevv.crew.domain.deliverable.ClaimKind;
import dev.wasdevv.crew.domain.deliverable.Deliverable;
import dev.wasdevv.crew.domain.venture.Venture;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public final class Fixtures {

    public static final Instant NOW = Instant.parse("2026-12-26T12:00:00Z");
    public static final UUID OWNER = UUID.randomUUID();

    private Fixtures() {}

    public static AgentCatalog catalog() {
        return new AgentCatalog(List.of(
                agent("scout", 1, Set.of()),
                agent("market", 2, Set.of("scout")),
                agent("rivals", 3, Set.of("scout")),
                agent("verdict", 4, Set.of("market", "rivals"))));
    }

    public static Venture venture(long budgetCents) {
        return new Venture(
                UUID.randomUUID(), OWNER, "Loja", "Vender ração", "", Money.ofCents(budgetCents), "", NOW);
    }

    public static Deliverable deliverable(String title, Citation... citations) {
        return new Deliverable(
                title,
                "Resumo",
                null,
                List.of(),
                List.of(),
                List.of(new Claim("Afirmação", ClaimKind.FACT, List.of(citations))),
                List.of());
    }

    public static Citation citation(String ref, String quote) {
        return new Citation(ref, quote, CitationStatus.UNCHECKED);
    }

    private static AgentDefinition agent(String id, int position, Set<String> dependsOn) {
        return new AgentDefinition(
                id, "Pesquisa", position, "Agente " + id, "Missão", dependsOn, Set.of(), id + "/1", Effort.LOW, 5,
                false);
    }
}
