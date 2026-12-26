package dev.wasdevv.crew.application.port;

import dev.wasdevv.crew.domain.cost.Money;
import dev.wasdevv.crew.domain.venture.Venture;

public record VentureOverview(
        Venture venture,
        int approvedAgents,
        int activeRuns,
        Money spent,
        boolean spentPartial,
        boolean spentIncludesReported) {}
