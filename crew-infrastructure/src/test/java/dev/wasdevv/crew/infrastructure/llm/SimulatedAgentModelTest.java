package dev.wasdevv.crew.infrastructure.llm;

import static org.assertj.core.api.Assertions.assertThat;

import dev.wasdevv.crew.application.port.AgentModel.Request;
import dev.wasdevv.crew.application.port.AgentPrompt;
import dev.wasdevv.crew.domain.catalog.AgentTool;
import dev.wasdevv.crew.domain.catalog.Effort;
import dev.wasdevv.crew.domain.cost.Money;
import dev.wasdevv.crew.domain.deliverable.Claim;
import dev.wasdevv.crew.domain.deliverable.ClaimKind;
import dev.wasdevv.crew.domain.deliverable.Decision;
import dev.wasdevv.crew.domain.deliverable.Deliverable;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SimulatedAgentModelTest {

    private final SimulatedAgentModel model = new SimulatedAgentModel(Duration.ZERO);
    private final RecordingSession session = new RecordingSession();

    @ParameterizedTest
    @ValueSource(strings = {"problem-scout", "buyer-calls", "market-size", "rival-check", "go-or-no-go"})
    void marksEveryDeliverableAsSimulatedAndInventsNoFact(String agentId) {
        Deliverable deliverable = model.execute(request(agentId), session);

        assertThat(deliverable.title()).startsWith("[Simulação]");
        assertThat(deliverable.summary()).startsWith("Entrega simulada");
        assertThat(deliverable.claims()).isNotEmpty().noneMatch(claim -> claim.kind() == ClaimKind.FACT);
        assertThat(deliverable.decision()).isEqualTo(agentId.equals("go-or-no-go") ? Decision.NEEDS_EVIDENCE : null);
        assertThat(session.order).containsExactly("before", "after", "before", "after");
        assertThat(session.usages).allSatisfy(usage -> {
            assertThat(usage.model()).isEqualTo("simulated");
            assertThat(usage.cost()).contains(Money.ZERO);
        });
        assertThat(model.execute(request(agentId), session)).isEqualTo(deliverable);
    }

    @Test
    void citesOnlyLiteralExcerptsFromTheKnowledgeBase() {
        String text = "Entrevistamos doze padarias em maio & a maioria perde vendas por falta de estoque.";
        session.knowledge = "<source ref=\"S7\" title=\"Notas\">\n" + text + "\n</source>";

        List<Claim> facts = model.execute(request("problem-scout"), session).claims().stream()
                .filter(claim -> claim.kind() == ClaimKind.FACT)
                .toList();

        assertThat(facts).singleElement().satisfies(fact -> {
            assertThat(fact.citations().getFirst().sourceRef()).isEqualTo("S7");
            assertThat(text).contains(fact.citations().getFirst().quote());
        });
    }

    private static Request request(String agentId) {
        AgentPrompt prompt = new AgentPrompt(agentId + "/1-abcdef12", "system", "task");
        return new Request(prompt, Set.of(AgentTool.SEARCH_KNOWLEDGE), Effort.LOW, 3, agentId.equals("go-or-no-go"));
    }
}
