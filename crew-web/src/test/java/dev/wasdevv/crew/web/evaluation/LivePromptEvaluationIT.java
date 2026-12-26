package dev.wasdevv.crew.web.evaluation;

import static org.assertj.core.api.Assertions.assertThat;

import dev.wasdevv.crew.application.port.AgentCatalogSource;
import dev.wasdevv.crew.application.port.AgentModel;
import dev.wasdevv.crew.application.port.PromptRenderer;
import dev.wasdevv.crew.domain.cost.Money;
import dev.wasdevv.crew.web.evaluation.PromptEvaluation.Result;
import dev.wasdevv.crew.web.evaluation.PromptEvaluation.Scenario;
import java.util.List;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;

@EnabledIfEnvironmentVariable(named = "CREW_EVAL_LIVE", matches = "true")
@SpringBootTest(
        classes = LivePromptEvaluationIT.Beans.class,
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "crew.llm.provider=anthropic")
class LivePromptEvaluationIT {

    @Autowired
    private AgentCatalogSource catalog;

    @Autowired
    private PromptRenderer renderer;

    @Autowired
    private AgentModel model;

    @Value("${CREW_EVAL_MAX_CENTS:100}")
    private long maxCents;

    static List<Scenario> scenarios() {
        return EvaluationFiles.read("live", Scenario.class);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("scenarios")
    void theRealModelFollowsThePrompt(Scenario scenario) {
        Result result = new PromptEvaluation(catalog.catalog(), renderer, model, Money.ofCents(maxCents)).run(scenario);

        System.out.printf("%s | %s | %d micros%n%s%n", scenario, result.promptVersion(), result.spent().micros(),
                result.deliverable());
        assertThat(result.violations()).isEmpty();
    }

    @ComponentScan(
            basePackages = "dev.wasdevv.crew.web.config",
            useDefaultFilters = false,
            includeFilters = @ComponentScan.Filter(type = FilterType.REGEX, pattern = ".*\\.(Prompts|Llm)Config"))
    static class Beans {}
}
