package dev.wasdevv.crew.web.fake;

import dev.wasdevv.crew.application.NotFoundException;
import dev.wasdevv.crew.application.cost.CostService;
import dev.wasdevv.crew.application.port.ReportedCost;
import dev.wasdevv.crew.application.port.UncostedCall;
import dev.wasdevv.crew.domain.DomainException;
import dev.wasdevv.crew.domain.cost.Money;
import dev.wasdevv.crew.domain.run.AgentRun;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public final class FakeCosts implements CostService {

    private final FakeVentures ventures;
    private final FakeCrew crew;
    private final Map<Long, UncostedCall> calls = new LinkedHashMap<>();
    private final Map<Long, UUID> owners = new HashMap<>();

    public FakeCosts(FakeVentures ventures, FakeCrew crew) {
        this.ventures = ventures;
        this.crew = crew;
    }

    public synchronized long addUnknown(AgentRun run) {
        long id = calls.size() + 1L;
        calls.put(id, new UncostedCall(
                id, run.id(), run.agentId(), run.revision(), "claude-opus-5-6", Instant.now(), Optional.empty()));
        owners.put(id, run.ventureId());
        crew.markPartial(run.id());
        return id;
    }

    @Override
    public synchronized List<UncostedCall> uncosted(UUID ventureId, UUID ownerId) {
        ventures.get(ventureId, ownerId);
        return calls.values().stream()
                .filter(call -> owners.get(call.id()).equals(ventureId))
                .toList();
    }

    @Override
    public synchronized void report(UUID ventureId, UUID ownerId, long callId, Money value) {
        UncostedCall call = uncosted(ventureId, ownerId).stream()
                .filter(candidate -> candidate.id() == callId)
                .findFirst()
                .orElseThrow(() -> new NotFoundException("Chamada não encontrada"));
        if (call.report().isPresent()) {
            throw new DomainException("cost.already_reported", "O custo desta chamada já foi informado");
        }
        calls.put(callId, new UncostedCall(
                call.id(), call.runId(), call.agentId(), call.revision(), call.model(), call.at(),
                Optional.of(new ReportedCost(value, ownerId, Instant.now()))));
        boolean complete = calls.values().stream()
                .noneMatch(other -> other.runId().equals(call.runId()) && other.report().isEmpty());
        crew.settle(call.runId(), value, complete);
    }
}
