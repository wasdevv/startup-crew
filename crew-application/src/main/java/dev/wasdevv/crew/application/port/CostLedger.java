package dev.wasdevv.crew.application.port;

import dev.wasdevv.crew.domain.cost.Money;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface CostLedger {

    void record(LlmCall call);

    Spending ofVenture(UUID ventureId);

    List<UncostedCall> uncosted(UUID ventureId, int limit);

    Optional<UncostedCall> findUncosted(UUID ventureId, long callId);

    boolean report(UUID ventureId, long callId, ReportedCost cost);

    record Spending(Money known, boolean partial, boolean includesReported) {}
}
