package dev.wasdevv.crew.infrastructure.llm;

import com.anthropic.models.beta.messages.BetaCacheCreation;
import com.anthropic.models.beta.messages.BetaMessage;
import com.anthropic.models.beta.messages.BetaServerToolUsage;
import com.anthropic.models.beta.messages.BetaUsage;
import dev.wasdevv.crew.application.port.AgentModel.Usage;
import dev.wasdevv.crew.domain.cost.Money;
import dev.wasdevv.crew.domain.cost.TokenUsage;
import dev.wasdevv.crew.infrastructure.llm.ModelPricing.Consumption;
import java.util.List;
import java.util.Optional;

final class UsageReader {

    private final ModelPricing pricing;
    private final String requestedModel;

    UsageReader(ModelPricing pricing, String requestedModel) {
        this.pricing = pricing;
        this.requestedModel = requestedModel;
    }

    Usage complete(BetaMessage message, String stopReason) {
        List<BetaUsage.Iteration> iterations = message.usage().iterations().orElse(List.of());
        long searches = webSearches(message);
        if (!iterations.stream().allMatch(entry -> entry.isMessage() || entry.isFallbackMessage())) {
            TokenUsage known = tokens(List.of(topLevel(message)), searches);
            return new Usage(message.model().asString(), known, Optional.empty(), stopReason);
        }
        List<Consumption> consumptions = iterations.isEmpty()
                ? List.of(topLevel(message))
                : iterations.stream().map(this::iteration).toList();
        Optional<Money> cost = pricing.cost(consumptions, searches);
        return new Usage(message.model().asString(), tokens(consumptions, searches), cost, stopReason);
    }

    Usage interrupted(BetaMessage opened) {
        TokenUsage known = tokens(List.of(topLevel(opened)), webSearches(opened));
        return new Usage(opened.model().asString(), known, Optional.empty(), "stream_interrupted");
    }

    Usage unanswered() {
        return new Usage(requestedModel, TokenUsage.NONE, Optional.empty(), "no_response");
    }

    private static Consumption topLevel(BetaMessage message) {
        BetaUsage usage = message.usage();
        return consumption(
                message.model().asString(),
                usage.inputTokens(),
                usage.outputTokens(),
                usage.cacheReadInputTokens().orElse(0L),
                usage.cacheCreationInputTokens().orElse(0L),
                usage.cacheCreation());
    }

    private Consumption iteration(BetaUsage.Iteration entry) {
        return consumption(
                entry.model().map(model -> model.asString()).orElse(requestedModel),
                entry.inputTokens(),
                entry.outputTokens(),
                entry.cacheReadInputTokens(),
                entry.cacheCreationInputTokens(),
                entry.cacheCreation());
    }

    private static Consumption consumption(
            String model, long input, long output, long cacheRead, long cacheWrite, Optional<BetaCacheCreation> detail) {
        long oneHour = detail.map(BetaCacheCreation::ephemeral1hInputTokens).orElse(0L);
        return new Consumption(model, input, output, cacheRead, Math.max(0, cacheWrite - oneHour), oneHour);
    }

    private static long webSearches(BetaMessage message) {
        return message.usage().serverToolUse().map(BetaServerToolUsage::webSearchRequests).orElse(0L);
    }

    private static TokenUsage tokens(List<Consumption> consumptions, long searches) {
        return consumptions.stream()
                .map(item -> new TokenUsage(
                        item.input(),
                        item.output(),
                        item.cacheRead(),
                        item.cacheWriteFiveMinutes() + item.cacheWriteOneHour(),
                        0))
                .reduce(new TokenUsage(0, 0, 0, 0, searches), TokenUsage::plus);
    }
}
