package dev.wasdevv.crew.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.wasdevv.crew.application.port.LlmCall;
import dev.wasdevv.crew.application.port.Page;
import dev.wasdevv.crew.application.port.VentureOverview;
import dev.wasdevv.crew.domain.cost.Money;
import dev.wasdevv.crew.domain.cost.TokenUsage;
import dev.wasdevv.crew.domain.venture.Venture;
import dev.wasdevv.crew.infrastructure.testing.TestDatabase;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

@EnabledIfEnvironmentVariable(named = TestDatabase.URL_VARIABLE, matches = ".+")
class JdbcVentureRepositoryIT {

    private static final Instant NOW = Instant.parse("2026-01-10T12:00:00Z");

    private TestDatabase database;
    private JdbcVentureRepository ventures;
    private UUID owner;

    @BeforeEach
    void prepare() {
        database = TestDatabase.clean();
        ventures = new JdbcVentureRepository(database.jdbc());
        owner = database.seedUser();
    }

    @Test
    void storesAndReconfigures() {
        Venture venture = insert(owner, 0);
        assertThat(ventures.find(venture.id())).contains(venture);

        Venture changed = venture.reconfigure(Money.ofCents(900), "Foco em B2B");
        ventures.update(changed);

        assertThat(ventures.findOwned(venture.id(), owner)).contains(changed);
    }

    @Test
    void anotherOwnerNeverReachesTheVenture() {
        Venture venture = insert(owner, 0);
        UUID stranger = database.seedUser();
        insert(stranger, 1);

        assertThat(ventures.findOwned(venture.id(), stranger)).isEmpty();
        assertThat(ventures.lockOwned(venture.id(), stranger)).isEmpty();
        assertThat(ventures.overview(owner, 0, 10).items()).extracting(VentureOverview::venture).containsExactly(venture);
        assertThat(ventures.overview(stranger, 0, 10).total()).isEqualTo(1);
    }

    @Test
    void aSecondLockWaitsForTheFirstTransaction() throws Exception {
        Venture venture = insert(owner, 0);
        SpringTransactions transactions = new SpringTransactions(database.transactionManager());
        try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
            Future<Optional<Venture>> second = transactions.inTransaction(() -> {
                ventures.lockOwned(venture.id(), owner);
                Future<Optional<Venture>> waiting = executor.submit(
                        () -> transactions.inTransaction(() -> ventures.lockOwned(venture.id(), owner)));
                assertThatThrownBy(() -> waiting.get(300, TimeUnit.MILLISECONDS))
                        .isInstanceOf(TimeoutException.class);
                return waiting;
            });
            assertThat(second.get(10, TimeUnit.SECONDS)).contains(venture);
        }
    }

    @Test
    void overviewDoesNotMultiplyCostsByRuns() {
        Venture venture = insert(owner, 0);
        UUID first = database.seedRun(venture.id(), "a", 1, "APPROVED");
        UUID second = database.seedRun(venture.id(), "b", 1, "APPROVED");
        database.seedRun(venture.id(), "c", 1, "QUEUED");
        database.seedRun(venture.id(), "d", 1, "RUNNING");
        database.seedRun(venture.id(), "e", 1, "AWAITING_REVIEW");
        database.seedRun(venture.id(), "f", 1, "FAILED");
        charge(venture, first, Optional.of(new Money(100)));
        charge(venture, first, Optional.of(new Money(20)));
        charge(venture, second, Optional.of(new Money(3)));
        Venture unknown = insert(owner, 1);
        charge(unknown, database.seedRun(unknown.id(), "a", 1, "FAILED"), Optional.empty());
        Venture empty = insert(owner, 2);

        assertThat(ventures.overview(owner, 0, 10).items()).containsExactly(
                new VentureOverview(empty, 0, 0, Money.ZERO, false, false),
                new VentureOverview(unknown, 0, 0, Money.ZERO, true, false),
                new VentureOverview(venture, 2, 3, new Money(123), false, false));
    }

    @Test
    void pagesNewestFirstAndKeepsTheTotalPastTheEnd() {
        List<Venture> stored = IntStream.range(0, 5).mapToObj(index -> insert(owner, index)).toList();

        Page<VentureOverview> first = ventures.overview(owner, 0, 2);
        Page<VentureOverview> last = ventures.overview(owner, 2, 2);
        Page<VentureOverview> beyond = ventures.overview(owner, 9, 2);

        assertThat(first.items()).extracting(VentureOverview::venture).containsExactly(stored.get(4), stored.get(3));
        assertThat(first.hasNext()).isTrue();
        assertThat(last.items()).extracting(VentureOverview::venture).containsExactly(stored.get(0));
        assertThat(last.hasNext()).isFalse();
        assertThat(beyond.items()).isEmpty();
        assertThat(beyond.total()).isEqualTo(5);
        assertThat(ventures.overview(database.seedUser(), 0, 2).total()).isZero();
    }

    @Test
    void theNumberOfQueriesDoesNotGrowWithTheRows() {
        fill(1);
        int withOne = database.queries().count(() -> assertThat(ventures.overview(owner, 0, 100).items()).hasSize(1));
        fill(49);
        int withFifty = database.queries().count(() -> assertThat(ventures.overview(owner, 0, 100).items()).hasSize(50));

        assertThat(withOne).isEqualTo(1).isEqualTo(withFifty);
    }

    private void fill(int amount) {
        for (int index = 0; index < amount; index++) {
            Venture venture = insert(owner, index);
            charge(venture, database.seedRun(venture.id(), "a", 1, "APPROVED"), Optional.of(new Money(1)));
        }
    }

    private Venture insert(UUID ownerId, int second) {
        Venture venture = new Venture(UUID.randomUUID(), ownerId, "Ideia", "Descrição", "Brasil", Money.ofCents(500), "",
                NOW.plusSeconds(second));
        ventures.insert(venture);
        return venture;
    }

    private void charge(Venture venture, UUID run, Optional<Money> cost) {
        new JdbcCostLedger(database.jdbc())
                .record(new LlmCall(venture.id(), run, "model", TokenUsage.NONE, cost, "end_turn", NOW));
    }
}
