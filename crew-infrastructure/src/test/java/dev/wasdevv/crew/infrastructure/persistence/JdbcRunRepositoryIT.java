package dev.wasdevv.crew.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.wasdevv.crew.application.port.LlmCall;
import dev.wasdevv.crew.application.port.RunSummary;
import dev.wasdevv.crew.domain.DomainException;
import dev.wasdevv.crew.domain.cost.Money;
import dev.wasdevv.crew.domain.cost.TokenUsage;
import dev.wasdevv.crew.domain.deliverable.Claim;
import dev.wasdevv.crew.domain.deliverable.ClaimKind;
import dev.wasdevv.crew.domain.deliverable.Deliverable;
import dev.wasdevv.crew.domain.run.AgentRun;
import dev.wasdevv.crew.domain.run.RunStatus;
import dev.wasdevv.crew.domain.run.StopReason;
import dev.wasdevv.crew.infrastructure.testing.TestDatabase;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

@EnabledIfEnvironmentVariable(named = TestDatabase.URL_VARIABLE, matches = ".+")
class JdbcRunRepositoryIT {

    private static final Instant NOW = Instant.parse("2026-01-10T12:00:00Z");
    private static final Duration LEASE = Duration.ofMinutes(2);

    private TestDatabase database;
    private JdbcRunRepository runs;
    private UUID venture;

    @BeforeEach
    void prepare() {
        database = TestDatabase.clean();
        runs = new JdbcRunRepository(database.jdbc());
        venture = database.seedVenture(database.seedUser());
    }

    @Test
    void storesARunWithItsInputs() {
        UUID market = database.seedRun(venture, "market", 1, "APPROVED");
        UUID customer = database.seedRun(venture, "customer", 1, "APPROVED");
        AgentRun run = queued("offer", 1, Map.of("market", market, "customer", customer), NOW);

        runs.insert(run);

        assertThat(runs.find(run.id())).contains(run);
        assertThat(runs.findInVenture(run.id(), venture)).contains(run);
        assertThat(runs.findInVenture(run.id(), UUID.randomUUID())).isEmpty();
    }

    @Test
    void aRunIsNotStoredWhenItsInputDoesNotExist() {
        AgentRun run = queued("offer", 1, Map.of("market", UUID.randomUUID()), NOW);

        assertThatThrownBy(() -> runs.insert(run)).isInstanceOf(RuntimeException.class);

        assertThat(runs.find(run.id())).isEmpty();
    }

    @Test
    void updatesOnlyFromTheExpectedStatus() {
        AgentRun run = queued("market", 1, Map.of(), NOW);
        runs.insert(run);
        AgentRun cancelled = run.cancel(NOW.plusSeconds(1));

        assertThat(runs.update(cancelled, "RUNNING")).isFalse();
        assertThat(runs.find(run.id())).contains(run);
        assertThat(runs.update(cancelled, "QUEUED")).isTrue();
        assertThat(runs.update(cancelled, "QUEUED")).isFalse();
        assertThat(runs.find(run.id())).contains(cancelled);
    }

    @Test
    void onlyOneOfTwoSimultaneousDecisionsWins() throws Exception {
        UUID id = database.seedRun(venture, "market", 1, "AWAITING_REVIEW");
        AgentRun waiting = runs.find(id).orElseThrow();

        List<Boolean> results = together(List.of(
                () -> runs.update(waiting.approve(), "AWAITING_REVIEW"),
                () -> runs.update(waiting.requestChanges(), "AWAITING_REVIEW")));

        assertThat(results).containsExactlyInAnyOrder(true, false);
    }

    @Test
    void leavingRunningClearsTheLease() {
        AgentRun claimed = claimed("market", "worker-1");
        assertThat(leaseOwner(claimed.id())).contains("worker-1");

        assertThat(runs.update(claimed.submit(NOW.plusSeconds(5)), "RUNNING")).isTrue();

        assertThat(leaseOwner(claimed.id())).isEmpty();
        assertThat(database.jdbc().sql("SELECT count(lease_until) FROM agent_runs").query(Long.class).single()).isZero();
        assertThat(runs.renewLease(claimed.id(), "worker-1", NOW, LEASE)).isFalse();
    }

    @Test
    void onlyTheLeaseOwnerFinishesARun() {
        AgentRun claimed = claimed("market", "worker-1");
        AgentRun failed = claimed.fail(StopReason.PROVIDER_ERROR, "indisponível\0", NOW.plusSeconds(5));

        assertThat(runs.finish(failed, "worker-2")).isFalse();
        assertThat(runs.find(claimed.id())).contains(claimed);
        assertThat(runs.finish(failed, "worker-1")).isTrue();
        assertThat(runs.finish(failed, "worker-1")).isFalse();

        AgentRun stored = runs.find(claimed.id()).orElseThrow();
        assertThat(stored.status()).isEqualTo(RunStatus.FAILED);
        assertThat(stored.stopReason()).isEqualTo(StopReason.PROVIDER_ERROR);
        assertThat(stored.failureDetail()).isEqualTo("indisponível");
        assertThat(stored.finishedAt()).isEqualTo(NOW.plusSeconds(5));
        assertThat(leaseOwner(claimed.id())).isEmpty();
    }

    @Test
    void interruptsOnlyWhileTheLeaseIsExpired() {
        AgentRun claimed = claimed("market", "worker-1");
        Instant later = NOW.plus(LEASE).plusSeconds(1);
        AgentRun interrupted = claimed.fail(StopReason.INTERRUPTED, "", later);
        assertThat(runs.interrupt(interrupted, NOW.plusSeconds(1))).isFalse();
        assertThat(runs.expired(later, 10)).containsExactly(claimed);

        assertThat(runs.renewLease(claimed.id(), "worker-1", later, LEASE)).isTrue();
        assertThat(runs.interrupt(interrupted, later)).isFalse();

        Instant muchLater = later.plus(LEASE).plusSeconds(1);
        assertThat(runs.interrupt(interrupted, muchLater)).isTrue();
        assertThat(runs.finish(claimed.submit(muchLater), "worker-1")).isFalse();
        assertThat(runs.find(claimed.id()).orElseThrow().status()).isEqualTo(RunStatus.FAILED);
    }

    @Test
    void renewsTheLeaseOnlyForItsOwner() {
        AgentRun claimed = claimed("market", "worker-1");

        assertThat(runs.renewLease(claimed.id(), "worker-2", NOW, Duration.ofHours(1))).isFalse();
        assertThat(runs.expired(NOW.plus(LEASE), 10)).isEmpty();
        assertThat(runs.expired(NOW.plus(LEASE).plusMillis(1), 10)).containsExactly(claimed);
        assertThat(runs.renewLease(claimed.id(), "worker-1", NOW, Duration.ofHours(1))).isTrue();
        assertThat(runs.expired(NOW.plus(LEASE).plusMillis(1), 10)).isEmpty();
    }

    @Test
    void listsExpiredRunsOldestFirstUpToTheLimit() {
        AgentRun first = claimed("a", "worker-1");
        AgentRun second = claimed("b", "worker-1");
        runs.renewLease(first.id(), "worker-1", NOW.plusSeconds(10), LEASE);
        database.seedRun(venture, "c", 1, "QUEUED");

        Instant later = NOW.plus(Duration.ofHours(1));

        assertThat(runs.expired(later, 10)).containsExactly(second, first);
        assertThat(runs.expired(later, 1)).containsExactly(second);
    }

    @Test
    void claimsTheOldestQueuedRun() {
        UUID market = database.seedRun(venture, "market", 1, "APPROVED");
        AgentRun newer = queued("offer", 1, Map.of("market", market), NOW.minusSeconds(10));
        AgentRun older = queued("brand", 1, Map.of("market", market), NOW.minusSeconds(20));
        runs.insert(newer);
        runs.insert(older);

        assertThat(runs.claimNext("worker-1", NOW, LEASE)).contains(older.start(NOW));
        assertThat(runs.claimNext("worker-1", NOW, LEASE)).contains(newer.start(NOW));
        assertThat(runs.claimNext("worker-1", NOW, LEASE)).isEmpty();
        assertThat(runs.find(older.id())).contains(older.start(NOW));
    }

    @Test
    void concurrentWorkersNeverClaimTheSameRun() throws Exception {
        for (int index = 0; index < 40; index++) {
            database.seedRun(venture, "agent-" + index, 1, "QUEUED");
        }
        List<Callable<List<UUID>>> workers = new ArrayList<>();
        for (int index = 0; index < 8; index++) {
            String worker = "worker-" + index;
            workers.add(() -> {
                List<UUID> mine = new ArrayList<>();
                Optional<AgentRun> claimed = runs.claimNext(worker, NOW, LEASE);
                while (claimed.isPresent()) {
                    assertThat(leaseOwner(claimed.get().id())).contains(worker);
                    mine.add(claimed.get().id());
                    claimed = runs.claimNext(worker, NOW, LEASE);
                }
                return mine;
            });
        }

        List<UUID> claimed = together(workers).stream().flatMap(List::stream).toList();

        assertThat(claimed).hasSize(40).doesNotHaveDuplicates();
    }

    @Test
    void aRunLockedByAnotherWorkerIsSkipped() {
        UUID first = database.seedRun(venture, "a", 1, "QUEUED");
        UUID second = database.seedRun(venture, "b", 1, "QUEUED");

        new SpringTransactions(database.transactionManager()).run(() -> {
            assertThat(runs.claimNext("worker-1", NOW, LEASE)).map(AgentRun::id).contains(first);
            Optional<AgentRun> other = elsewhere(() -> runs.claimNext("worker-2", NOW, LEASE));
            assertThat(other).map(AgentRun::id).contains(second);
        });
    }

    @Test
    void translatesTheUniqueRulesOfTheDatabase() {
        runs.insert(queued("market", 1, Map.of(), NOW));

        assertConflict(() -> runs.insert(queued("market", 2, Map.of(), NOW)), "run.already_active");

        database.seedRun(venture, "offer", 1, "APPROVED");
        AgentRun waiting = runs.find(database.seedRun(venture, "offer", 2, "AWAITING_REVIEW")).orElseThrow();
        assertConflict(() -> runs.update(waiting.approve(), "AWAITING_REVIEW"), "run.already_approved");
        assertConflict(() -> runs.insert(queued("offer", 1, Map.of(), NOW)), "run.revision_conflict");
    }

    @Test
    void summarizesTheLatestRevisionWithoutMultiplyingRows() {
        UUID old = database.seedRun(venture, "market", 1, "CHANGES_REQUESTED");
        UUID input = database.seedRun(venture, "customer", 1, "APPROVED");
        UUID other = database.seedRun(venture, "customer-research", 1, "APPROVED");
        AgentRun latest = queued("market", 2, Map.of("customer", input, "customer-research", other), NOW);
        runs.insert(latest);
        charge(old, Optional.of(new Money(999)));
        charge(latest.id(), Optional.of(new Money(100)));
        charge(latest.id(), Optional.of(new Money(100)));
        charge(latest.id(), Optional.empty());
        new JdbcDeliverableRepository(database.jdbc()).save(latest.id(), new Deliverable(
                "Título", "Resumo", null, List.of(), List.of(),
                List.of(new Claim("fato", ClaimKind.FACT, List.of()), new Claim("hipótese", ClaimKind.ASSUMPTION, List.of())),
                List.of()));

        List<RunSummary> summaries = runs.latestByAgent(venture);

        assertThat(summaries).extracting(summary -> summary.run().agentId())
                .containsExactly("customer", "customer-research", "market");
        assertThat(summaries.get(0).cost()).isEqualTo(Money.ZERO);
        assertThat(summaries.get(0).costPartial()).isFalse();
        assertThat(summaries.get(2)).isEqualTo(new RunSummary(latest, new Money(200), true, false, 2, 1));
        assertThat(runs.history(venture, "market")).extracting(summary -> summary.run().revision())
                .containsExactly(2, 1);
        assertThat(runs.approved(venture)).extracting(AgentRun::id).containsExactly(input, other);
        assertThat(runs.nextRevision(venture, "market")).isEqualTo(3);
        assertThat(runs.nextRevision(venture, "new")).isEqualTo(1);
    }

    @Test
    void theNumberOfQueriesDoesNotGrowWithTheRows() {
        fill(1, 1);
        List<Integer> withOne = queryCounts(1);
        fill(2, 50);
        List<Integer> withFifty = queryCounts(50);

        assertThat(withOne).containsExactly(1, 1, 1, 1).isEqualTo(withFifty);
    }

    private void fill(int from, int to) {
        UUID input = database.jdbc().sql("SELECT id FROM agent_runs WHERE agent_id = 'input'").query(UUID.class).optional()
                .orElseGet(() -> database.seedRun(venture, "input", 1, "FAILED"));
        for (int index = from; index <= to; index++) {
            AgentRun approved = queued("agent-" + index, 1, Map.of("input", input), NOW);
            runs.insert(approved);
            database.jdbc().sql("UPDATE agent_runs SET status = 'APPROVED' WHERE id = :id").param("id", approved.id()).update();
            charge(approved.id(), Optional.of(new Money(1)));
            database.jdbc().sql("""
                            INSERT INTO agent_runs (id, venture_id, agent_id, revision, status, prompt_version, created_at)
                            VALUES (:id, :venture, 'history', :revision, 'FAILED', 'v1', now())
                            """)
                    .param("id", UUID.randomUUID()).param("venture", venture).param("revision", index).update();
            UUID running = database.seedRun(venture, "running-" + index, 1, "RUNNING");
            database.jdbc().sql("UPDATE agent_runs SET lease_until = '2020-01-01' WHERE id = :id").param("id", running).update();
        }
    }

    private List<Integer> queryCounts(int rows) {
        return List.of(
                database.queries().count(() -> assertThat(runs.latestByAgent(venture)).hasSize(2 * rows + 2)),
                database.queries().count(() -> assertThat(runs.history(venture, "history")).hasSize(rows)),
                database.queries().count(() -> assertThat(runs.approved(venture)).hasSize(rows)
                        .allSatisfy(run -> assertThat(run.inputs()).containsOnlyKeys("input"))),
                database.queries().count(() -> assertThat(runs.expired(NOW, 100)).hasSize(rows)));
    }

    private void charge(UUID run, Optional<Money> cost) {
        new JdbcCostLedger(database.jdbc()).record(new LlmCall(venture, run, "model", TokenUsage.NONE, cost, "end_turn", NOW));
    }

    private AgentRun queued(String agent, int revision, Map<String, UUID> inputs, Instant createdAt) {
        return AgentRun.queue(UUID.randomUUID(), venture, agent, revision, inputs, "", "v1", createdAt);
    }

    private AgentRun claimed(String agent, String worker) {
        runs.insert(queued(agent, 1, Map.of(), NOW));
        return runs.claimNext(worker, NOW, LEASE).orElseThrow();
    }

    private Optional<String> leaseOwner(UUID run) {
        return Optional.ofNullable(database.jdbc().sql("SELECT lease_owner FROM agent_runs WHERE id = :id")
                .param("id", run).query((row, number) -> new String[] {row.getString(1)}).single()[0]);
    }

    private static void assertConflict(Runnable write, String code) {
        assertThatThrownBy(write::run)
                .isInstanceOfSatisfying(DomainException.class, failure -> assertThat(failure.code()).isEqualTo(code))
                .hasNoCause();
    }

    private static <T> T elsewhere(Callable<T> work) {
        try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
            return executor.submit(work).get(10, TimeUnit.SECONDS);
        } catch (Exception failure) {
            throw new IllegalStateException(failure);
        }
    }

    private static <T> List<T> together(List<Callable<T>> tasks) throws Exception {
        CyclicBarrier start = new CyclicBarrier(tasks.size());
        try (ExecutorService executor = Executors.newFixedThreadPool(tasks.size())) {
            List<Future<T>> pending = new ArrayList<>();
            for (Callable<T> task : tasks) {
                pending.add(executor.submit(() -> {
                    start.await(10, TimeUnit.SECONDS);
                    return task.call();
                }));
            }
            List<T> results = new ArrayList<>();
            for (Future<T> future : pending) {
                results.add(future.get(30, TimeUnit.SECONDS));
            }
            return results;
        }
    }
}
