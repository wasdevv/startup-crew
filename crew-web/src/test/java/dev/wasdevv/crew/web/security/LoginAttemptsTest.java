package dev.wasdevv.crew.web.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class LoginAttemptsTest {

    private final MovingClock clock = new MovingClock();
    private final LoginAttempts attempts = new LoginAttempts(3, 5, Duration.ofMinutes(15), 50, clock);

    @Test
    void countsPerAccountAndReleasesAfterTheWindow() {
        assertThat(attempts.tryAcquire("a", "x@x")).isTrue();
        assertThat(attempts.tryAcquire("a", "X@x ")).isTrue();
        assertThat(attempts.tryAcquire("a", "x@x")).isTrue();
        assertThat(attempts.tryAcquire("a", "x@x")).isFalse();
        assertThat(attempts.tryAcquire("b", "x@x")).isTrue();

        clock.now = clock.now.plus(Duration.ofMinutes(15));

        assertThat(attempts.tryAcquire("a", "x@x")).isTrue();
    }

    @Test
    void oneAddressCannotTryManyAccounts() {
        for (int account = 0; account < 5; account++) {
            assertThat(attempts.tryAcquire("a", account + "@x")).isTrue();
        }
        assertThat(attempts.tryAcquire("a", "outra@x")).isFalse();
    }

    @Test
    void successClearsTheAccount() {
        attempts.tryAcquire("a", "x@x");
        attempts.tryAcquire("a", "x@x");
        attempts.succeeded("a", "x@x");

        assertThat(attempts.tryAcquire("a", "x@x")).isTrue();
        assertThat(attempts.tryAcquire("a", "x@x")).isTrue();
    }

    @Test
    void memoryIsBounded() {
        for (int address = 0; address < 1_000; address++) {
            attempts.tryAcquire("address-" + address, "x@x");
        }
        assertThat(attempts.tracked()).isLessThanOrEqualTo(100);
    }

    private static final class MovingClock extends Clock {

        private Instant now = Instant.parse("2026-12-01T00:00:00Z");

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
