package dev.wasdevv.crew.web.config;

import dev.wasdevv.crew.infrastructure.worker.WorkerSettings;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("crew.worker")
public record WorkerProperties(
        @DefaultValue("true") boolean enabled,
        @DefaultValue("4") int concurrency,
        @DefaultValue("2s") Duration pollInterval,
        @DefaultValue("2m") Duration lease,
        @DefaultValue("30s") Duration recoveryInterval,
        @DefaultValue("25s") Duration shutdownGrace,
        @DefaultValue("30s") Duration maxBackoff) {

    WorkerSettings settings() {
        return new WorkerSettings(concurrency, pollInterval, lease, recoveryInterval, shutdownGrace, maxBackoff);
    }
}
