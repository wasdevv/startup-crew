package dev.wasdevv.crew.application.cost;

import dev.wasdevv.crew.application.port.UncostedCall;
import dev.wasdevv.crew.domain.cost.Money;
import java.util.List;
import java.util.UUID;

public interface CostService {

    List<UncostedCall> uncosted(UUID ventureId, UUID ownerId);

    void report(UUID ventureId, UUID ownerId, long callId, Money value);
}
