package dev.wasdevv.crew.application.port;

import dev.wasdevv.crew.domain.cost.Money;
import java.util.UUID;

public interface CostLedger {

    void record(LlmCall call);

    Spending ofVenture(UUID ventureId);

    record Spending(Money known, boolean partial) {}
}
