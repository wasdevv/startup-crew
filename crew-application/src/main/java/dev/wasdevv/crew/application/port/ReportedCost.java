package dev.wasdevv.crew.application.port;

import dev.wasdevv.crew.domain.cost.Money;
import java.time.Instant;
import java.util.UUID;

public record ReportedCost(Money value, UUID reportedBy, Instant at) {}
