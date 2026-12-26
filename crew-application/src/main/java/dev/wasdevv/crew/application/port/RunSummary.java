package dev.wasdevv.crew.application.port;

import dev.wasdevv.crew.domain.cost.Money;
import dev.wasdevv.crew.domain.run.AgentRun;

public record RunSummary(
        AgentRun run,
        Money cost,
        boolean costPartial,
        boolean costIncludesReported,
        long claims,
        long unsupportedClaims) {}
