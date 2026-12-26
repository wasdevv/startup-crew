package dev.wasdevv.crew.web.config;

import static org.assertj.core.api.Assertions.assertThat;

import dev.wasdevv.crew.application.port.AgentCatalogSource;
import dev.wasdevv.crew.application.port.PromptRenderer;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class PromptsConfigTest {

    private final ApplicationContextRunner context =
            new ApplicationContextRunner().withUserConfiguration(PromptsConfig.class);

    @Test
    void usesTheEmbeddedCrewByDefault() {
        context.run(started -> {
            assertThat(started).hasSingleBean(AgentCatalogSource.class).hasSingleBean(PromptRenderer.class);
            assertThat(started.getBean(AgentCatalogSource.class).catalog().all()).hasSize(5);
        });
    }

    @Test
    void doesNotStartWithAnInvalidDirectory() {
        context.withPropertyValues("crew.prompts.directory=/pasta/que/nao/existe").run(started ->
                assertThat(started).getFailure().rootCause().hasMessageContaining("/pasta/que/nao/existe"));
    }
}
