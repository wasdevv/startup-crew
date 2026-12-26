package dev.wasdevv.crew.web.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.wasdevv.crew.application.knowledge.KnowledgeService;
import dev.wasdevv.crew.application.port.EmbeddingProvider;
import dev.wasdevv.crew.application.port.Transactions;
import dev.wasdevv.crew.application.port.VentureRepository;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.JdbcTemplate;

class KnowledgeConfigTest {

    private final ApplicationContextRunner contexts = new ApplicationContextRunner()
            .withUserConfiguration(KnowledgeConfig.class)
            .withBean(ObjectMapper.class)
            .withBean(JdbcTemplate.class, () -> mock(JdbcTemplate.class))
            .withBean(VentureRepository.class, () -> mock(VentureRepository.class))
            .withBean(Transactions.class, () -> mock(Transactions.class));

    @Test
    void startsWithoutNetworkByDefault() {
        contexts.run(context -> {
            assertThat(context).hasSingleBean(KnowledgeService.class);
            assertThat(context.getBean(EmbeddingProvider.class).model()).isEqualTo("hashing-v1");
        });
    }

    @Test
    void switchesToOllama() {
        contexts.withPropertyValues("crew.knowledge.embeddings=ollama")
                .run(context -> assertThat(context.getBean(EmbeddingProvider.class).model())
                        .isEqualTo("ollama:nomic-embed-text"));
    }

    @Test
    void refusesAnUnknownProvider() {
        contexts.withPropertyValues("crew.knowledge.embeddings=other").run(context -> assertThat(context).hasFailed());
    }
}
