package dev.wasdevv.crew.infrastructure.worker;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import dev.wasdevv.crew.application.crew.RunExecutor;
import dev.wasdevv.crew.application.port.RunRepository;
import dev.wasdevv.crew.application.port.RunSummary;
import dev.wasdevv.crew.domain.run.AgentRun;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class RunWorkerTest {

    private static final Duration LONG = Duration.ofMinutes(5);

    private final FakeQueue queue = new FakeQueue();
    private final FakeExecutor executor = new FakeExecutor();
    private RunWorker worker;

    @AfterEach
    void stopWorker() {
        executor.release.countDown();
        if (worker != null) {
            worker.stop();
        }
    }

    @Test
    void wakesUpImmediatelyWhenARunIsQueued() {
        start(2, LONG, LONG, LONG);
        await().until(() -> queue.claims.get() > 0);
        AgentRun run = queue.add();
        worker.runQueued();
        await().atMost(Duration.ofSeconds(5)).until(() -> executor.started.contains(run.id()));
    }

    @Test
    void findsRunsByPollingWithoutASignal() {
        start(2, Duration.ofMillis(20), LONG, LONG);
        AgentRun run = queue.add();
        await().atMost(Duration.ofSeconds(5)).until(() -> executor.started.contains(run.id()));
    }

    @Test
    void neverExceedsTheConcurrencyLimitAndDrainsTheQueue() {
        for (int i = 0; i < 5; i++) {
            queue.add();
        }
        start(2, LONG, LONG, LONG);
        await().until(() -> executor.started.size() == 2);
        await().during(Duration.ofMillis(150)).until(() -> executor.started.size() == 2);
        executor.release.countDown();
        await().atMost(Duration.ofSeconds(5)).until(() -> executor.finished.size() == 5);
        assertThat(executor.peak).hasValue(2);
    }

    @Test
    void survivesDatabaseErrorsWithBackoff() {
        queue.failures.set(3);
        AgentRun run = queue.add();
        start(1, Duration.ofMillis(20), LONG, LONG);
        await().atMost(Duration.ofSeconds(5)).until(() -> executor.started.contains(run.id()));
        assertThat(queue.failures.get()).isLessThanOrEqualTo(0);
    }

    @Test
    void survivesAnExecutorThatThrows() {
        executor.failure = new IllegalStateException("banco fora do ar");
        queue.add();
        queue.add();
        start(1, LONG, LONG, LONG);
        await().atMost(Duration.ofSeconds(5)).until(() -> executor.started.size() == 2);
    }

    @Test
    void renewsTheLeaseWhileTheRunWorks() {
        AgentRun run = queue.add();
        start(1, LONG, Duration.ofMillis(60), LONG);
        await().atMost(Duration.ofSeconds(5))
                .until(() -> queue.renewals.getOrDefault(run.id(), new AtomicInteger()).get() >= 3);
        assertThat(executor.interrupted).isEmpty();
    }

    @Test
    void interruptsTheRunWhenTheLeaseIsLost() {
        queue.leaseLost = true;
        AgentRun run = queue.add();
        start(1, LONG, Duration.ofMillis(60), LONG);
        await().atMost(Duration.ofSeconds(5)).until(() -> executor.interrupted.contains(run.id()));
    }

    @Test
    void recoversExpiredRunsAtStartupAndPeriodically() {
        start(1, LONG, LONG, Duration.ofMillis(30));
        await().atMost(Duration.ofSeconds(5)).until(() -> executor.recoveries.get() >= 3);
    }

    @Test
    void stopWaitsForTheActiveRunAndClaimsNothingElse() {
        AgentRun active = queue.add();
        start(1, LONG, LONG, LONG);
        await().until(() -> executor.started.contains(active.id()));
        AgentRun waiting = queue.add();
        Thread stopping = Thread.ofVirtual().start(worker::stop);
        await().until(() -> !worker.isRunning());
        assertThat(stopping.isAlive()).isTrue();
        executor.release.countDown();
        await().atMost(Duration.ofSeconds(5)).until(() -> !stopping.isAlive());
        assertThat(executor.finished).containsExactly(active.id());
        assertThat(executor.interrupted).isEmpty();
        assertThat(executor.started).doesNotContain(waiting.id());
    }

    @Test
    void stopInterruptsRunsThatOutliveTheGrace() {
        AgentRun run = queue.add();
        start(new WorkerSettings(1, LONG, LONG, LONG, Duration.ofMillis(50), LONG));
        await().until(() -> executor.started.contains(run.id()));
        worker.stop();
        assertThat(executor.interrupted).containsExactly(run.id());
    }

    @Test
    void rejectsInvalidSettings() {
        assertThatThrownBy(() -> new WorkerSettings(0, LONG, LONG, LONG, LONG, LONG))
                .hasMessageContaining("concurrency");
        assertThatThrownBy(() -> new WorkerSettings(1, LONG, Duration.ZERO, LONG, LONG, LONG))
                .hasMessageContaining("lease");
    }

    private void start(int concurrency, Duration poll, Duration lease, Duration recovery) {
        start(new WorkerSettings(concurrency, poll, lease, recovery, Duration.ofSeconds(5), poll));
    }

    private void start(WorkerSettings settings) {
        worker = new RunWorker(queue, executor, settings, Clock.systemUTC());
        worker.start();
    }

    private static final class FakeExecutor implements RunExecutor {

        private final Set<UUID> started = ConcurrentHashMap.newKeySet();
        private final Set<UUID> finished = ConcurrentHashMap.newKeySet();
        private final Set<UUID> interrupted = ConcurrentHashMap.newKeySet();
        private final AtomicInteger running = new AtomicInteger();
        private final AtomicInteger peak = new AtomicInteger();
        private final AtomicInteger recoveries = new AtomicInteger();
        private final CountDownLatch release = new CountDownLatch(1);
        private volatile RuntimeException failure;

        @Override
        public void execute(AgentRun claimed, String workerId) {
            peak.accumulateAndGet(running.incrementAndGet(), Math::max);
            started.add(claimed.id());
            try {
                if (failure != null) {
                    throw failure;
                }
                release.await();
                finished.add(claimed.id());
            } catch (InterruptedException stop) {
                interrupted.add(claimed.id());
            } finally {
                running.decrementAndGet();
            }
        }

        @Override
        public int recoverExpired() {
            recoveries.incrementAndGet();
            throw new IllegalStateException("banco fora do ar");
        }
    }

    private static final class FakeQueue implements RunRepository {

        private final Queue<AgentRun> queued = new ConcurrentLinkedQueue<>();
        private final Map<UUID, AtomicInteger> renewals = new ConcurrentHashMap<>();
        private final AtomicInteger claims = new AtomicInteger();
        private final AtomicInteger failures = new AtomicInteger();
        private volatile boolean leaseLost;

        AgentRun add() {
            AgentRun run = AgentRun.queue(
                    UUID.randomUUID(), UUID.randomUUID(), "scout", 1, Map.of(), "", "1", Instant.now());
            queued.add(run);
            return run;
        }

        @Override
        public Optional<AgentRun> claimNext(String workerId, Instant now, Duration lease) {
            claims.incrementAndGet();
            if (failures.getAndDecrement() > 0) {
                throw new IllegalStateException("banco fora do ar");
            }
            return Optional.ofNullable(queued.poll()).map(run -> run.start(now));
        }

        @Override
        public boolean renewLease(UUID runId, String workerId, Instant now, Duration lease) {
            renewals.computeIfAbsent(runId, id -> new AtomicInteger()).incrementAndGet();
            return !leaseLost;
        }

        @Override
        public void insert(AgentRun run) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean update(AgentRun run, String expectedStatus) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<AgentRun> find(UUID id) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<AgentRun> findInVenture(UUID id, UUID ventureId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<RunSummary> latestByAgent(UUID ventureId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<RunSummary> history(UUID ventureId, String agentId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<AgentRun> approved(UUID ventureId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public int nextRevision(UUID ventureId, String agentId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean finish(AgentRun run, String workerId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean interrupt(AgentRun run, Instant now) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<AgentRun> expired(Instant now, int limit) {
            throw new UnsupportedOperationException();
        }
    }
}
