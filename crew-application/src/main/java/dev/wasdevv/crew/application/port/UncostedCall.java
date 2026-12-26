package dev.wasdevv.crew.application.port;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public record UncostedCall(
        long id, UUID runId, String agentId, int revision, String model, Instant at, Optional<ReportedCost> report) {}
