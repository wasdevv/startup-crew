package dev.wasdevv.crew.application.cost;

import dev.wasdevv.crew.application.NotFoundException;
import dev.wasdevv.crew.application.port.CostLedger;
import dev.wasdevv.crew.application.port.ReportedCost;
import dev.wasdevv.crew.application.port.RunEvent;
import dev.wasdevv.crew.application.port.RunEvents;
import dev.wasdevv.crew.application.port.Transactions;
import dev.wasdevv.crew.application.port.UncostedCall;
import dev.wasdevv.crew.application.port.VentureRepository;
import dev.wasdevv.crew.domain.DomainException;
import dev.wasdevv.crew.domain.cost.Money;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.List;
import java.util.UUID;

public final class DefaultCostService implements CostService {

    static final Money MAXIMUM = Money.ofCents(100_000);
    static final int LIST_LIMIT = 100;

    private final VentureRepository ventures;
    private final CostLedger ledger;
    private final RunEvents events;
    private final Transactions transactions;
    private final Clock clock;

    public DefaultCostService(
            VentureRepository ventures, CostLedger ledger, RunEvents events, Transactions transactions, Clock clock) {
        this.ventures = ventures;
        this.ledger = ledger;
        this.events = events;
        this.transactions = transactions;
        this.clock = clock;
    }

    @Override
    public List<UncostedCall> uncosted(UUID ventureId, UUID ownerId) {
        ventures.findOwned(ventureId, ownerId).orElseThrow(DefaultCostService::ventureNotFound);
        return ledger.uncosted(ventureId, LIST_LIMIT);
    }

    @Override
    public void report(UUID ventureId, UUID ownerId, long callId, Money value) {
        transactions.run(() -> {
            ventures.lockOwned(ventureId, ownerId).orElseThrow(DefaultCostService::ventureNotFound);
            UncostedCall call = ledger.findUncosted(ventureId, callId)
                    .orElseThrow(() -> new NotFoundException("Chamada não encontrada"));
            if (value.compareTo(MAXIMUM) > 0) {
                throw new DomainException("cost.too_high", "O custo de uma chamada não pode passar de US$ 1.000,00");
            }
            if (!ledger.report(ventureId, callId, new ReportedCost(value, ownerId, clock.instant()))) {
                throw new DomainException("cost.already_reported", "O custo desta chamada já foi informado");
            }
            events.publish(ventureId, call.runId(), RunEvent.Type.COST_REPORTED, dollars(value));
        });
    }

    private static String dollars(Money value) {
        BigDecimal amount = BigDecimal.valueOf(value.micros(), 6).stripTrailingZeros();
        return "US$ " + amount.setScale(Math.max(2, amount.scale())).toPlainString().replace('.', ',');
    }

    private static NotFoundException ventureNotFound() {
        return new NotFoundException("Startup não encontrada");
    }
}
