package dev.wasdevv.crew.application.venture;

import dev.wasdevv.crew.application.NotFoundException;
import dev.wasdevv.crew.application.port.Page;
import dev.wasdevv.crew.application.port.Transactions;
import dev.wasdevv.crew.application.port.VentureOverview;
import dev.wasdevv.crew.application.port.VentureRepository;
import dev.wasdevv.crew.domain.DomainException;
import dev.wasdevv.crew.domain.cost.Money;
import dev.wasdevv.crew.domain.venture.Venture;
import java.time.Clock;
import java.util.UUID;

public final class DefaultVentureService implements VentureService {

    static final long MAXIMUM_BUDGET_CENTS = 1_000_000;
    static final int PAGE_SIZE = 20;

    private final VentureRepository ventures;
    private final Transactions transactions;
    private final Clock clock;

    public DefaultVentureService(VentureRepository ventures, Transactions transactions, Clock clock) {
        this.ventures = ventures;
        this.transactions = transactions;
        this.clock = clock;
    }

    @Override
    public Venture create(NewVenture command) {
        Venture venture = new Venture(
                UUID.randomUUID(),
                command.ownerId(),
                command.name(),
                command.pitch(),
                command.market(),
                budget(command.budgetCents()),
                command.extraInstructions(),
                clock.instant());
        transactions.run(() -> ventures.insert(venture));
        return venture;
    }

    @Override
    public Venture get(UUID ventureId, UUID ownerId) {
        return ventures.findOwned(ventureId, ownerId).orElseThrow(DefaultVentureService::notFound);
    }

    @Override
    public Page<VentureOverview> list(UUID ownerId, int page) {
        return ventures.overview(ownerId, Math.max(0, page), PAGE_SIZE);
    }

    @Override
    public Venture reconfigure(UUID ventureId, UUID ownerId, long budgetCents, String extraInstructions) {
        Money budget = budget(budgetCents);
        return transactions.inTransaction(() -> {
            Venture changed = ventures.lockOwned(ventureId, ownerId)
                    .orElseThrow(DefaultVentureService::notFound)
                    .reconfigure(budget, extraInstructions);
            ventures.update(changed);
            return changed;
        });
    }

    private static Money budget(long cents) {
        if (cents < 1 || cents > MAXIMUM_BUDGET_CENTS) {
            throw new DomainException(
                    "budget.invalid", "O teto de gasto precisa ficar entre US$ 0,01 e US$ 10.000,00");
        }
        return Money.ofCents(cents);
    }

    private static NotFoundException notFound() {
        return new NotFoundException("Startup não encontrada");
    }
}
