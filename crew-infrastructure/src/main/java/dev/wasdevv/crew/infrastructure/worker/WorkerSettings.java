package dev.wasdevv.crew.infrastructure.worker;

import java.time.Duration;

public record WorkerSettings(
        int concurrency,
        Duration pollInterval,
        Duration lease,
        Duration recoveryInterval,
        Duration shutdownGrace,
        Duration maxBackoff) {

    public WorkerSettings {
        if (concurrency < 1) {
            throw new IllegalArgumentException("crew.worker.concurrency precisa ser ao menos 1");
        }
        requirePositive("poll-interval", pollInterval);
        requirePositive("lease", lease);
        requirePositive("recovery-interval", recoveryInterval);
        requirePositive("max-backoff", maxBackoff);
        if (shutdownGrace.isNegative()) {
            throw new IllegalArgumentException("crew.worker.shutdown-grace não pode ser negativo");
        }
    }

    Duration heartbeat() {
        Duration third = lease.dividedBy(3);
        return third.compareTo(recoveryInterval) < 0 ? third : recoveryInterval;
    }

    private static void requirePositive(String name, Duration value) {
        if (value.toMillis() < 1) {
            throw new IllegalArgumentException("crew.worker." + name + " precisa ser maior que zero");
        }
    }
}
