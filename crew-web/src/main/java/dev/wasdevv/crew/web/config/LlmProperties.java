package dev.wasdevv.crew.web.config;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("crew.llm")
public record LlmProperties(
        @DefaultValue("simulated") Provider provider,
        @DefaultValue("") String apiKey,
        @DefaultValue("") String baseUrl,
        @DefaultValue("claude-opus-5-6") String model,
        @DefaultValue("claude-opus-5-5") List<String> fallbackModels,
        @DefaultValue("64000") long maxTokens,
        @DefaultValue("8") long webSearchMaxUses,
        @DefaultValue("8") long webFetchMaxUses,
        @DefaultValue("20000") long webFetchMaxContentTokens,
        @DefaultValue("3") int maxAttempts,
        @DefaultValue("1s") Duration retryDelay,
        @DefaultValue("15m") Duration timeout,
        @DefaultValue("1s") Duration simulatedPause) {

    public enum Provider {
        SIMULATED,
        ANTHROPIC
    }

    @Override
    public String toString() {
        return "LlmProperties[provider=" + provider + ", model=" + model + "]";
    }
}
