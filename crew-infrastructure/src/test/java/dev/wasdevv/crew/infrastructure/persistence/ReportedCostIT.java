package dev.wasdevv.crew.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.wasdevv.crew.application.cost.CostService;
import dev.wasdevv.crew.application.cost.DefaultCostService;
import dev.wasdevv.crew.application.port.CostLedger.Spending;
import dev.wasdevv.crew.application.port.LlmCall;
import dev.wasdevv.crew.application.port.ReportedCost;
import dev.wasdevv.crew.application.port.RunSummary;
import dev.wasdevv.crew.application.port.UncostedCall;
import dev.wasdevv.crew.application.port.VentureOverview;
import dev.wasdevv.crew.domain.DomainException;
import dev.wasdevv.crew.domain.cost.Money;
import dev.wasdevv.crew.domain.cost.TokenUsage;
import dev.wasdevv.crew.infrastructure.testing.TestDatabase;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.dao.DataIntegrityViolationException;

@EnabledIfEnvironmentVariable(named = TestDatabase.URL_VARIABLE, matches = ".+")
class ReportedCostIT {

    private static final Instant NOW = Instant.parse("2026-12-26T12:00:00Z");

    private TestDatabase database;
    private JdbcCostLedger ledger;
    private CostService costs;
    private UUID owner;
    private UUID venture;
    private UUID run;

    @BeforeEach
    void prepare() {
        database = TestDatabase.clean();
        ledger = new JdbcCostLedger(database.jdbc());
        costs = new DefaultCostService(
                new JdbcVentureRepository(database.jdbc()),
                ledger,
                new JdbcRunEvents(database.jdbc(), database.transactionManager()),
                new SpringTransactions(database.transactionManager()),
                Clock.fixed(NOW, ZoneOffset.UTC));
        owner = database.seedUser();
        venture = database.seedVenture(owner);
        run = database.seedRun(venture, "market", 2, "FAILED");
    }

    @Test
    void reportedValueCountsEverywhereAndKeepsTheMeasuredCostUnknown() {
        ledger.record(call(Optional.of(new Money(70))));
        ledger.record(call(Optional.empty()));
        long call = pending().getFirst().id();

        costs.report(venture, owner, call, new Money(30));

        assertThat(ledger.ofVenture(venture)).isEqualTo(new Spending(new Money(100), false, true));
        RunSummary summary = new JdbcRunRepository(database.jdbc()).latestByAgent(venture).getFirst();
        assertThat(summary.cost()).isEqualTo(new Money(100));
        assertThat(summary.costPartial()).isFalse();
        assertThat(summary.costIncludesReported()).isTrue();
        VentureOverview overview =
                new JdbcVentureRepository(database.jdbc()).overview(owner, 0, 10).items().getFirst();
        assertThat(overview.spent()).isEqualTo(new Money(100));
        assertThat(overview.spentPartial()).isFalse();
        assertThat(overview.spentIncludesReported()).isTrue();
        assertThat(database.jdbc().sql("SELECT cost_micros IS NULL FROM llm_calls WHERE id = :id")
                .param("id", call).query(Boolean.class).single()).isTrue();
    }

    @Test
    void listsPendingFirstWithAgentAndRevision() {
        ledger.record(call(Optional.empty()));
        ledger.record(call(Optional.empty()));
        ledger.record(call(Optional.of(new Money(1))));
        long newest = pending().getFirst().id();
        costs.report(venture, owner, newest, Money.ZERO);

        List<UncostedCall> calls = costs.uncosted(venture, owner);

        assertThat(calls).hasSize(2);
        assertThat(calls.getFirst()).isEqualTo(
                new UncostedCall(newest - 1, run, "market", 2, "modelo", NOW, Optional.empty()));
        assertThat(calls.getLast().report()).contains(new ReportedCost(Money.ZERO, owner, NOW));
    }

    @Test
    void simultaneousReportsKeepOnlyOneValue() throws Exception {
        for (int round = 0; round < 15; round++) {
            ledger.record(call(Optional.empty()));
            long call = pending().getFirst().id();
            CyclicBarrier barrier = new CyclicBarrier(4);
            List<Callable<Boolean>> attempts = IntStream.rangeClosed(1, 4)
                    .mapToObj(value -> (Callable<Boolean>) () -> {
                        barrier.await();
                        try {
                            costs.report(venture, owner, call, new Money(value));
                            return true;
                        } catch (DomainException refused) {
                            assertThat(refused.code()).isEqualTo("cost.already_reported");
                            return false;
                        }
                    })
                    .toList();
            int accepted = 0;
            try (ExecutorService pool = Executors.newFixedThreadPool(4)) {
                for (Future<Boolean> attempt : pool.invokeAll(attempts)) {
                    accepted += attempt.get() ? 1 : 0;
                }
            }
            assertThat(accepted).isEqualTo(1);
        }
        assertThat(database.jdbc().sql("SELECT count(*) FROM run_events WHERE type = 'COST_REPORTED'")
                .query(Long.class).single()).isEqualTo(15);
    }

    @Test
    void theWriteItselfIsConditionalAndBoundToTheVenture() {
        ledger.record(call(Optional.empty()));
        ledger.record(call(Optional.of(new Money(5))));
        long unknown = pending().getFirst().id();
        ReportedCost first = new ReportedCost(new Money(1), owner, NOW);
        UUID other = database.seedVenture(owner);

        assertThat(ledger.report(other, unknown, first)).isFalse();
        assertThat(ledger.report(venture, unknown + 1, first)).isFalse();
        assertThat(ledger.report(venture, unknown, first)).isTrue();
        assertThat(ledger.report(venture, unknown, new ReportedCost(new Money(2), owner, NOW))).isFalse();
        assertThat(ledger.findUncosted(other, unknown)).isEmpty();
        assertThat(ledger.findUncosted(venture, unknown).orElseThrow().report()).contains(first);
    }

    @Test
    void theDatabaseRefusesAReportWithoutAuthorOrOverAMeasuredCost() {
        ledger.record(call(Optional.empty()));
        ledger.record(call(Optional.of(new Money(5))));

        assertRefused("UPDATE llm_calls SET reported_cost_micros = 0 WHERE cost_micros IS NULL");
        assertRefused("UPDATE llm_calls SET reported_cost_micros = -1, reported_at = now(), "
                + "reported_by = (SELECT id FROM users LIMIT 1) WHERE cost_micros IS NULL");
        assertRefused("UPDATE llm_calls SET reported_cost_micros = 1, reported_at = now(), "
                + "reported_by = (SELECT id FROM users LIMIT 1) WHERE cost_micros IS NOT NULL");
    }

    @Test
    void deletingTheAccountStillWorks() {
        ledger.record(call(Optional.empty()));
        costs.report(venture, owner, pending().getFirst().id(), Money.ZERO);

        assertThat(database.jdbc().sql("DELETE FROM users WHERE id = :id").param("id", owner).update()).isEqualTo(1);
        assertThat(database.jdbc().sql("SELECT count(*) FROM llm_calls").query(Long.class).single()).isZero();
    }

    @Test
    void listingUsesTheSameNumberOfQueriesForAnyNumberOfCalls() {
        ledger.record(call(Optional.empty()));
        long few = database.queries().count(() -> costs.uncosted(venture, owner));
        for (int revision = 3; revision < 33; revision++) {
            run = database.seedRun(venture, "market", revision, "FAILED");
            ledger.record(call(Optional.empty()));
        }

        long many = database.queries().count(() -> assertThat(costs.uncosted(venture, owner)).hasSize(31));

        assertThat(many).isEqualTo(few).isEqualTo(2);
    }

    private void assertRefused(String sql) {
        assertThatThrownBy(() -> database.jdbc().sql(sql).update())
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    private List<UncostedCall> pending() {
        return ledger.uncosted(venture, 100).stream().filter(call -> call.report().isEmpty()).toList();
    }

    private LlmCall call(Optional<Money> cost) {
        return new LlmCall(venture, run, "modelo", TokenUsage.NONE, cost, "interrupted", NOW);
    }
}
