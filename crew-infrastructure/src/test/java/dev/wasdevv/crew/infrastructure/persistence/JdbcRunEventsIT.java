package dev.wasdevv.crew.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.wasdevv.crew.application.port.RunEvent;
import dev.wasdevv.crew.application.port.RunEvent.Type;
import dev.wasdevv.crew.infrastructure.testing.TestDatabase;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

@Timeout(60)
@EnabledIfEnvironmentVariable(named = TestDatabase.URL_VARIABLE, matches = ".+")
class JdbcRunEventsIT {

    private TestDatabase database;
    private JdbcRunEvents events;
    private SpringTransactions transactions;
    private UUID owner;
    private UUID venture;
    private UUID run;

    @BeforeEach
    void prepare() {
        database = TestDatabase.clean();
        events = new JdbcRunEvents(database.jdbc(), database.transactionManager());
        transactions = new SpringTransactions(database.transactionManager());
        owner = database.seedUser();
        venture = database.seedVenture(owner);
        run = database.seedRun(venture, "market", 1, "QUEUED");
    }

    @Test
    void readsAfterASequenceWithinTheVenture() {
        UUID otherVenture = database.seedVenture(owner);
        UUID otherRun = database.seedRun(otherVenture, "market", 1, "QUEUED");
        events.publish(venture, run, Type.QUEUED, "um");
        events.publish(otherVenture, otherRun, Type.QUEUED, "outro");
        events.publish(venture, run, Type.STARTED, "do\0is");
        events.publish(venture, run, Type.SUBMITTED, null);

        List<RunEvent> all = events.after(venture, 0, 10);

        assertThat(all).extracting(RunEvent::detail).containsExactly("um", "dois", "");
        assertThat(events.after(venture, all.get(0).sequence(), 1)).containsExactly(all.get(1));
        assertThat(events.ofRun(run)).isEqualTo(all);
        assertThat(database.queries().count(() -> events.after(venture, 0, 10))).isEqualTo(1);
    }

    @Test
    void notifiesOnlyAfterTheCommit() throws Exception {
        List<RunEvent> received = new CopyOnWriteArrayList<>();
        try (AutoCloseable subscription = events.subscribe(venture, received::add)) {
            transactions.run(() -> {
                events.publish(venture, run, Type.QUEUED, "");
                assertThat(received).isEmpty();
            });
            assertThat(received).isEqualTo(events.after(venture, 0, 10)).hasSize(1);

            assertThatThrownBy(() -> transactions.run(() -> {
                events.publish(venture, run, Type.STARTED, "");
                throw new IllegalStateException("desfaz");
            })).hasMessage("desfaz");
            assertThat(received).hasSize(1);
            assertThat(events.after(venture, 0, 10)).hasSize(1);
        }

        events.publish(venture, run, Type.SUBMITTED, "");
        assertThat(received).hasSize(1);
    }

    @Test
    void aFailingSubscriberAffectsNobodyElse() throws Exception {
        List<RunEvent> received = new CopyOnWriteArrayList<>();
        try (AutoCloseable before = events.subscribe(venture, received::add);
                AutoCloseable broken = events.subscribe(venture, event -> {
                    throw new IllegalStateException("assinante quebrado");
                });
                AutoCloseable after = events.subscribe(venture, received::add);
                AutoCloseable elsewhere = events.subscribe(UUID.randomUUID(), received::add)) {
            events.publish(venture, run, Type.QUEUED, "");
        }

        assertThat(received).hasSize(2);
        assertThat(events.after(venture, 0, 10)).hasSize(1);
    }

    @Test
    void aLaterEventWaitsForTheOpenTransactionOfTheSameVenture() throws Exception {
        UUID otherVenture = database.seedVenture(owner);
        UUID otherRun = database.seedRun(otherVenture, "market", 1, "QUEUED");
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            Future<?> later = transactions.inTransaction(() -> {
                events.publish(venture, run, Type.QUEUED, "primeiro");
                Future<?> independent =
                        executor.submit(() -> events.publish(otherVenture, otherRun, Type.QUEUED, "independente"));
                Future<?> waiting = executor.submit(() -> events.publish(venture, run, Type.STARTED, "segundo"));
                assertThat(independent).succeedsWithin(Duration.ofSeconds(10));
                assertThatThrownBy(() -> waiting.get(300, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
                return waiting;
            });
            later.get(10, TimeUnit.SECONDS);
        }
        assertThat(events.after(venture, 0, 10)).extracting(RunEvent::detail).containsExactly("primeiro", "segundo");
    }

    @Test
    void aReaderFollowingTheSequenceNeverMissesAnEvent() throws Exception {
        int writers = 8;
        int perWriter = 25;
        List<Long> seen = new ArrayList<>();
        try (ExecutorService executor = Executors.newFixedThreadPool(writers)) {
            List<Future<?>> pending = new ArrayList<>();
            for (int writer = 0; writer < writers; writer++) {
                pending.add(executor.submit(() -> {
                    for (int index = 0; index < perWriter; index++) {
                        transactions.run(() -> {
                            events.publish(venture, run, Type.TOOL_CALLED, "");
                            database.jdbc().sql("SELECT pg_sleep(random() * 0.003)").query(row -> {});
                        });
                    }
                }));
            }
            long last = 0;
            boolean finished = false;
            while (!finished) {
                finished = pending.stream().allMatch(Future::isDone);
                for (RunEvent event : events.after(venture, last, 500)) {
                    seen.add(event.sequence());
                    last = event.sequence();
                }
            }
            for (Future<?> future : pending) {
                future.get();
            }
        }

        assertThat(seen).hasSize(writers * perWriter).isSorted().doesNotHaveDuplicates();
    }

    @Test
    void publishingDoesNotWaitForAVentureLock() throws Exception {
        JdbcVentureRepository ventures = new JdbcVentureRepository(database.jdbc());
        try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
            transactions.run(() -> {
                assertThat(ventures.lockOwned(venture, owner)).isPresent();
                Future<?> publishing = executor.submit(() -> events.publish(venture, run, Type.TOOL_CALLED, ""));
                assertThat(publishing).succeedsWithin(Duration.ofSeconds(5));
            });
        }
    }
}
