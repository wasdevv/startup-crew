package dev.wasdevv.crew.application.port;

import dev.wasdevv.crew.domain.cost.Money;
import dev.wasdevv.crew.domain.cost.TokenUsage;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public record LlmCall(
        UUID ventureId, UUID runId, String model, TokenUsage usage, Optional<Money> cost, String stopReason, Instant at) {}
