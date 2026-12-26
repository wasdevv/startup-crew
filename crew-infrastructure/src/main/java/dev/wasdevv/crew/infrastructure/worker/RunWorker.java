package dev.wasdevv.crew.infrastructure.worker;

import dev.wasdevv.crew.application.crew.RunExecutor;
import dev.wasdevv.crew.application.port.RunDispatcher;
import dev.wasdevv.crew.application.port.RunRepository;
import dev.wasdevv.crew.domain.run.AgentRun;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class RunWorker implements RunDispatcher {

    private static final Logger LOG = LoggerFactory.getLogger(RunWorker.class);
    private static final Duration INTERRUPTION_GRACE = Duration.ofSeconds(5);

    private final RunRepository runs;
    private final RunExecutor executor;
    private final WorkerSettings settings;
    private final Clock clock;
    private final String workerId = "worker-" + UUID.randomUUID();
    private final Semaphore slots;
    private final Semaphore wake = new Semaphore(0);
    private final Map<UUID, Thread> active = new ConcurrentHashMap<>();
    private final AtomicBoolean started = new AtomicBoolean();
    private final CountDownLatch stopping = new CountDownLatch(1);
    private final CountDownLatch drained = new CountDownLatch(1);
    private volatile Thread dispatcher;

    public RunWorker(RunRepository runs, RunExecutor executor, WorkerSettings settings, Clock clock) {
        this.runs = runs;
        this.executor = executor;
        this.settings = settings;
        this.clock = clock;
        this.slots = new Semaphore(settings.concurrency());
    }

    public void start() {
        if (!started.compareAndSet(false, true)) {
            throw new IllegalStateException("O worker já foi iniciado");
        }
        dispatcher = Thread.ofVirtual().name("crew-dispatcher").start(this::dispatch);
        Thread.ofVirtual().name("crew-heartbeat").start(this::beat);
    }

    public void stop() {
        if (!isRunning()) {
            return;
        }
        stopping.countDown();
        wake.release();
        slots.release();
        try {
            dispatcher.join();
            if (!awaitIdle(settings.shutdownGrace())) {
                LOG.warn("Interrompendo {} execuções no desligamento", active.size());
                active.values().forEach(Thread::interrupt);
                awaitIdle(INTERRUPTION_GRACE);
            }
        } catch (InterruptedException interrupted) {
            active.values().forEach(Thread::interrupt);
            Thread.currentThread().interrupt();
        } finally {
            drained.countDown();
        }
    }

    public boolean isRunning() {
        return started.get() && !isStopping();
    }

    @Override
    public void runQueued() {
        wake.release();
    }

    private void dispatch() {
        Duration backoff = settings.pollInterval();
        while (!isStopping()) {
            try {
                slots.acquire();
                if (isStopping()) {
                    return;
                }
                wake.drainPermits();
                boolean claimed = claim();
                backoff = settings.pollInterval();
                if (!claimed) {
                    wake.tryAcquire(settings.pollInterval().toMillis(), TimeUnit.MILLISECONDS);
                }
            } catch (InterruptedException interrupted) {
                return;
            } catch (Exception failure) {
                LOG.error("Falha ao buscar execuções. Nova tentativa em {} ms", backoff.toMillis(), failure);
                if (pause(stopping, backoff)) {
                    return;
                }
                Duration doubled = backoff.multipliedBy(2);
                backoff = doubled.compareTo(settings.maxBackoff()) < 0 ? doubled : settings.maxBackoff();
            }
        }
    }

    private boolean claim() {
        Optional<AgentRun> claimed = Optional.empty();
        try {
            claimed = runs.claimNext(workerId, clock.instant(), settings.lease());
        } finally {
            if (claimed.isEmpty()) {
                slots.release();
            }
        }
        claimed.ifPresent(this::launch);
        return claimed.isPresent();
    }

    private void launch(AgentRun run) {
        Thread thread = Thread.ofVirtual().name("crew-run-" + run.id()).unstarted(() -> {
            try {
                executor.execute(run, workerId);
            } catch (Throwable failure) {
                LOG.error("Execução {} terminou sem registrar o resultado", run.id(), failure);
            } finally {
                active.remove(run.id());
                slots.release();
            }
        });
        active.put(run.id(), thread);
        thread.start();
    }

    private void beat() {
        long recoveryNanos = settings.recoveryInterval().toNanos();
        long nextRecovery = System.nanoTime();
        do {
            active.forEach(this::renew);
            if (System.nanoTime() - nextRecovery >= 0) {
                recover();
                nextRecovery = System.nanoTime() + recoveryNanos;
            }
        } while (!pause(drained, settings.heartbeat()));
    }

    private void renew(UUID runId, Thread thread) {
        try {
            if (!runs.renewLease(runId, workerId, clock.instant(), settings.lease()) && active.containsKey(runId)) {
                LOG.warn("Lease da execução {} perdido", runId);
                thread.interrupt();
            }
        } catch (Exception failure) {
            LOG.error("Falha ao renovar o lease da execução {}", runId, failure);
        }
    }

    private void recover() {
        try {
            int recovered = executor.recoverExpired();
            if (recovered > 0) {
                LOG.warn("{} execuções vencidas foram encerradas", recovered);
            }
        } catch (Exception failure) {
            LOG.error("Falha ao encerrar execuções vencidas", failure);
        }
    }

    private boolean awaitIdle(Duration limit) throws InterruptedException {
        long deadline = System.nanoTime() + limit.toNanos();
        for (Thread thread : List.copyOf(active.values())) {
            long remaining = Math.max(1, deadline - System.nanoTime());
            if (!thread.join(Duration.ofNanos(remaining))) {
                return false;
            }
        }
        return true;
    }

    private boolean isStopping() {
        return stopping.getCount() == 0;
    }

    private static boolean pause(CountDownLatch signal, Duration limit) {
        try {
            return signal.await(limit.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException interrupted) {
            return true;
        }
    }
}
