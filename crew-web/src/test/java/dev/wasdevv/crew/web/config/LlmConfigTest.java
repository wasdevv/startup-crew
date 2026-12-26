package dev.wasdevv.crew.web.config;

import static org.assertj.core.api.Assertions.assertThat;

import dev.wasdevv.crew.application.port.AgentModel;
import dev.wasdevv.crew.infrastructure.llm.AnthropicAgentModel;
import dev.wasdevv.crew.infrastructure.llm.SimulatedAgentModel;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class LlmConfigTest {

    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withUserConfiguration(LlmConfig.class)
            .withPropertyValues("ANTHROPIC_API_KEY=");

    @Test
    void simulatesByDefault() {
        context.run(started -> assertThat(started.getBean(AgentModel.class)).isInstanceOf(SimulatedAgentModel.class));
    }

    @Test
    void refusesToStartTheRealProviderWithoutAKey() {
        context.withPropertyValues("crew.llm.provider=anthropic")
                .run(started -> assertThat(started).getFailure().rootCause()
                        .hasMessageContaining("ANTHROPIC_API_KEY"));
    }

    @Test
    void startsTheRealProviderWithAKeyAndDoesNotPrintIt() {
        context.withPropertyValues("crew.llm.provider=anthropic", "crew.llm.api-key=chave-de-teste").run(started -> {
            assertThat(started.getBean(AgentModel.class)).isInstanceOf(AnthropicAgentModel.class);
            assertThat(started.getBean(LlmProperties.class).toString()).doesNotContain("chave-de-teste");
        });
    }

    @Test
    void refusesAnUnknownProvider() {
        context.withPropertyValues("crew.llm.provider=outro").run(started -> assertThat(started).hasFailed());
    }
}
