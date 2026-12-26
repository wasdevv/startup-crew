package dev.wasdevv.crew.domain.run;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.wasdevv.crew.domain.DomainException;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AgentRunTest {

    private static final Instant NOW = Instant.parse("2026-12-26T12:00:00Z");

    @Test
    void followsTheReviewPath() {
        AgentRun approved = queued().start(NOW).submit(NOW.plusSeconds(5)).approve();

        assertThat(approved.status()).isEqualTo(RunStatus.APPROVED);
        assertThat(approved.finishedAt()).isEqualTo(NOW.plusSeconds(5));
        assertThat(approved.requestChanges().status()).isEqualTo(RunStatus.CHANGES_REQUESTED);
    }

    @Test
    void rejectsSkippingSteps() {
        assertThatThrownBy(() -> queued().approve()).isInstanceOf(DomainException.class);
        assertThatThrownBy(() -> queued().submit(NOW)).isInstanceOf(DomainException.class);
        assertThatThrownBy(() -> queued().start(NOW).cancel(NOW)).isInstanceOf(DomainException.class);
    }

    @Test
    void keepsWhyItFailed() {
        AgentRun failed = queued().start(NOW).fail(StopReason.COST_UNKNOWN, "modelo sem preço", NOW);

        assertThat(failed.stopReason()).isEqualTo(StopReason.COST_UNKNOWN);
        assertThat(failed.failureDetail()).isEqualTo("modelo sem preço");
        assertThat(failed.status().isActive()).isFalse();
    }

    private static AgentRun queued() {
        return AgentRun.queue(UUID.randomUUID(), UUID.randomUUID(), "problem-scout", 1, Map.of(), null, "1", NOW);
    }
}
