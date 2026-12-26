package dev.wasdevv.crew.web.evaluation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.wasdevv.crew.application.port.AgentModel;
import dev.wasdevv.crew.domain.cost.Money;
import dev.wasdevv.crew.domain.cost.TokenUsage;
import dev.wasdevv.crew.domain.deliverable.Citation;
import dev.wasdevv.crew.domain.deliverable.CitationStatus;
import dev.wasdevv.crew.domain.deliverable.Claim;
import dev.wasdevv.crew.domain.deliverable.ClaimKind;
import dev.wasdevv.crew.domain.deliverable.Deliverable;
import dev.wasdevv.crew.domain.deliverable.Section;
import dev.wasdevv.crew.infrastructure.prompt.FileAgentCatalogSource;
import dev.wasdevv.crew.infrastructure.prompt.TemplatePromptRenderer;
import dev.wasdevv.crew.web.evaluation.DeliverableEvaluator.Violation;
import dev.wasdevv.crew.web.evaluation.PromptEvaluation.Result;
import dev.wasdevv.crew.web.evaluation.PromptEvaluation.Scenario;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class PromptEvaluationTest {

    static List<Scenario> scenarios() {
        return EvaluationFiles.read("live", Scenario.class);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("scenarios")
    void everyLiveScenarioRendersAndIsJudged(Scenario scenario) {
        Result result = evaluation((request, session) -> {
            session.beforeCall();
            session.searchKnowledge("entrevista");
            session.afterCall(usage(Optional.of(Money.ofCents(1))));
            return answer(scenario);
        }).run(scenario);

        assertThat(result.promptVersion()).startsWith(scenario.agent() + "/");
        assertThat(result.spent()).isEqualTo(Money.ofCents(1));
        assertThat(result.violations()).extracting(Violation::code).containsExactly("citation.not_found");
    }

    @Test
    void stopsWhenTheCostIsUnknownOrTheLimitIsReached() {
        Scenario scenario = scenarios().getFirst();

        assertThatThrownBy(() -> evaluation((request, session) -> {
            session.afterCall(usage(Optional.empty()));
            return answer(scenario);
        }).run(scenario)).hasMessageContaining("Custo desconhecido");
        assertThatThrownBy(() -> evaluation((request, session) -> {
            session.afterCall(usage(Optional.of(Money.ofCents(10))));
            session.beforeCall();
            return answer(scenario);
        }).run(scenario)).hasMessageContaining("teto");
    }

    private static PromptEvaluation evaluation(AgentModel model) {
        FileAgentCatalogSource source = FileAgentCatalogSource.embedded();
        return new PromptEvaluation(
                source.catalog(), new TemplatePromptRenderer(source, Clock.systemUTC()), model, Money.ofCents(10));
    }

    private static AgentModel.Usage usage(Optional<Money> cost) {
        return new AgentModel.Usage("fake", TokenUsage.NONE, cost, "end_turn");
    }

    private static Deliverable answer(Scenario scenario) {
        return new Deliverable(
                "Título", "Resumo", scenario.expectedDecision(), List.of(new Section("Seção", "Texto")), List.of(),
                List.of(new Claim("Um fato", ClaimKind.FACT,
                        List.of(new Citation("S1", "trecho que nenhuma fonte tem", CitationStatus.UNCHECKED)))),
                List.of("O que falta saber?"));
    }
}
