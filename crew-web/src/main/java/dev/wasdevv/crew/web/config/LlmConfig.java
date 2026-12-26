package dev.wasdevv.crew.web.config;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.core.Timeout;
import dev.wasdevv.crew.application.port.AgentModel;
import dev.wasdevv.crew.infrastructure.llm.AnthropicAgentModel;
import dev.wasdevv.crew.infrastructure.llm.AnthropicSettings;
import dev.wasdevv.crew.infrastructure.llm.ModelPricing;
import dev.wasdevv.crew.infrastructure.llm.SimulatedAgentModel;
import java.time.Duration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(LlmProperties.class)
public class LlmConfig {

    private static final Duration LONGEST_SILENCE = Duration.ofMinutes(2);

    @Bean
    @ConditionalOnProperty(name = "crew.llm.provider", havingValue = "simulated", matchIfMissing = true)
    AgentModel simulatedAgentModel(LlmProperties properties) {
        return new SimulatedAgentModel(properties.simulatedPause());
    }

    @Bean(destroyMethod = "close")
    @ConditionalOnProperty(name = "crew.llm.provider", havingValue = "anthropic")
    AnthropicClient anthropicClient(LlmProperties properties, Environment environment) {
        AnthropicOkHttpClient.Builder client = AnthropicOkHttpClient.builder()
                .apiKey(apiKey(properties, environment))
                .maxRetries(0)
                .timeout(Timeout.builder()
                        .read(LONGEST_SILENCE)
                        .request(properties.timeout())
                        .build());
        if (!properties.baseUrl().isBlank()) {
            client.baseUrl(properties.baseUrl());
        }
        return client.build();
    }

    @Bean
    @ConditionalOnProperty(name = "crew.llm.provider", havingValue = "anthropic")
    AgentModel anthropicAgentModel(AnthropicClient client, LlmProperties properties) {
        AnthropicSettings settings = new AnthropicSettings(
                properties.model(),
                properties.fallbackModels(),
                properties.maxTokens(),
                properties.webSearchMaxUses(),
                properties.webFetchMaxUses(),
                properties.webFetchMaxContentTokens(),
                properties.maxAttempts(),
                properties.retryDelay());
        return new AnthropicAgentModel(client, settings, ModelPricing.load());
    }

    private static String apiKey(LlmProperties properties, Environment environment) {
        String key = properties.apiKey().isBlank()
                ? environment.getProperty("ANTHROPIC_API_KEY", "")
                : properties.apiKey();
        if (key.isBlank()) {
            throw new IllegalStateException(
                    "crew.llm.provider=anthropic exige uma chave: defina ANTHROPIC_API_KEY ou crew.llm.api-key, "
                            + "ou use crew.llm.provider=simulated");
        }
        return key.strip();
    }
}
