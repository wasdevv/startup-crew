package dev.wasdevv.crew.infrastructure.persistence;

import dev.wasdevv.crew.application.port.RunEvent;
import dev.wasdevv.crew.application.port.RunEvents;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

public final class JdbcRunEvents implements RunEvents {

    private static final Logger LOG = LoggerFactory.getLogger(JdbcRunEvents.class);
    private static final String COLUMNS = "sequence, venture_id, run_id, type, detail, created_at";

    private final JdbcClient jdbc;
    private final TransactionTemplate transaction;
    private final Map<UUID, Map<Object, Consumer<RunEvent>>> listeners = new ConcurrentHashMap<>();

    public JdbcRunEvents(JdbcClient jdbc, PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    @Override
    public void publish(UUID ventureId, UUID runId, RunEvent.Type type, String detail) {
        transaction.executeWithoutResult(status -> {
            waitForEarlierEvents(ventureId);
            RunEvent event = insert(ventureId, runId, type, detail);
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    deliver(event);
                }
            });
        });
    }

    @Override
    public List<RunEvent> after(UUID ventureId, long sequence, int limit) {
        return jdbc.sql("SELECT " + COLUMNS + """
                         FROM run_events WHERE venture_id = :ventureId AND sequence > :sequence
                        ORDER BY sequence LIMIT :limit
                        """)
                .param("ventureId", ventureId)
                .param("sequence", sequence)
                .param("limit", limit)
                .query((row, number) -> event(row))
                .list();
    }

    @Override
    public List<RunEvent> ofRun(UUID runId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM run_events WHERE run_id = :runId ORDER BY sequence")
                .param("runId", runId)
                .query((row, number) -> event(row))
                .list();
    }

    @Override
    public AutoCloseable subscribe(UUID ventureId, Consumer<RunEvent> listener) {
        Object subscription = new Object();
        listeners.compute(ventureId, (id, current) -> {
            Map<Object, Consumer<RunEvent>> subscribed = current == null ? new ConcurrentHashMap<>() : current;
            subscribed.put(subscription, listener);
            return subscribed;
        });
        return () -> listeners.computeIfPresent(ventureId, (id, current) -> {
            current.remove(subscription);
            return current.isEmpty() ? null : current;
        });
    }

    private void waitForEarlierEvents(UUID ventureId) {
        jdbc.sql("SELECT pg_advisory_xact_lock(hashtextextended(:key, 0))")
                .param("key", "run_events:" + ventureId)
                .query(row -> {});
    }

    private RunEvent insert(UUID ventureId, UUID runId, RunEvent.Type type, String detail) {
        return jdbc.sql("""
                        INSERT INTO run_events (venture_id, run_id, type, detail, created_at)
                        VALUES (:ventureId, :runId, :type, :detail, clock_timestamp())
                        RETURNING
                        """ + COLUMNS)
                .param("ventureId", ventureId)
                .param("runId", runId)
                .param("type", type.name())
                .param("detail", detail == null ? "" : SqlValues.text(detail))
                .query((row, number) -> event(row))
                .single();
    }

    private void deliver(RunEvent event) {
        listeners.getOrDefault(event.ventureId(), Map.of()).values().forEach(listener -> {
            try {
                listener.accept(event);
            } catch (RuntimeException failure) {
                LOG.warn("Assinante falhou ao receber o evento {}", event.sequence(), failure);
            }
        });
    }

    private static RunEvent event(ResultSet row) throws SQLException {
        return new RunEvent(
                row.getLong("sequence"),
                SqlValues.uuid(row, "venture_id"),
                SqlValues.uuid(row, "run_id"),
                RunEvent.Type.valueOf(row.getString("type")),
                row.getString("detail"),
                SqlValues.instant(row, "created_at"));
    }
}
