package dev.wasdevv.crew.infrastructure.llm;

import java.time.Duration;
import java.util.List;

public record AnthropicSettings(
        String model,
        List<String> fallbackModels,
        long maxTokens,
        long webSearchMaxUses,
        long webFetchMaxUses,
        long webFetchMaxContentTokens,
        int maxAttempts,
        Duration retryDelay) {

    public AnthropicSettings {
        fallbackModels = fallbackModels.stream()
                .filter(fallback -> !fallback.isBlank() && !fallback.equals(model))
                .distinct()
                .toList();
    }
}
