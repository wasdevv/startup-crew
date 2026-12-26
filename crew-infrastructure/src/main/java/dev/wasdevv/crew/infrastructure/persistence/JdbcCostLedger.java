package dev.wasdevv.crew.infrastructure.persistence;

import dev.wasdevv.crew.application.port.CostLedger;
import dev.wasdevv.crew.application.port.LlmCall;
import dev.wasdevv.crew.application.port.ReportedCost;
import dev.wasdevv.crew.application.port.UncostedCall;
import dev.wasdevv.crew.domain.cost.Money;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

public final class JdbcCostLedger implements CostLedger {

    private static final String UNCOSTED = """
            SELECT c.id, c.run_id, r.agent_id, r.revision, c.model, c.created_at,
                   c.reported_cost_micros, c.reported_by, c.reported_at
            FROM llm_calls c
            JOIN agent_runs r ON r.id = c.run_id
            WHERE c.venture_id = :ventureId AND c.cost_micros IS NULL
            """;

    private final JdbcClient jdbc;

    public JdbcCostLedger(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void record(LlmCall call) {
        jdbc.sql("""
                        INSERT INTO llm_calls (
                            venture_id, run_id, model, input_tokens, output_tokens, cache_read_tokens,
                            cache_write_tokens, web_searches, cost_micros, stop_reason, created_at)
                        VALUES (
                            :ventureId, :runId, :model, :input, :output, :cacheRead,
                            :cacheWrite, :webSearches, :cost, :stopReason, :at)
                        """)
                .param("ventureId", call.ventureId())
                .param("runId", call.runId())
                .param("model", call.model())
                .param("input", call.usage().input())
                .param("output", call.usage().output())
                .param("cacheRead", call.usage().cacheRead())
                .param("cacheWrite", call.usage().cacheWrite())
                .param("webSearches", call.usage().webSearches())
                .param("cost", call.cost().map(Money::micros).orElse(null))
                .param("stopReason", call.stopReason())
                .param("at", SqlValues.timestamp(call.at()))
                .update();
    }

    @Override
    public Spending ofVenture(UUID ventureId) {
        return jdbc.sql("""
                        SELECT coalesce(sum(coalesce(cost_micros, reported_cost_micros)), 0)::bigint AS known,
                               count(*) > count(coalesce(cost_micros, reported_cost_micros)) AS partial,
                               count(reported_cost_micros) > 0 AS includes_reported
                        FROM llm_calls WHERE venture_id = :ventureId
                        """)
                .param("ventureId", ventureId)
                .query((row, number) -> new Spending(
                        new Money(row.getLong("known")),
                        row.getBoolean("partial"),
                        row.getBoolean("includes_reported")))
                .single();
    }

    @Override
    public List<UncostedCall> uncosted(UUID ventureId, int limit) {
        return jdbc.sql(UNCOSTED + " ORDER BY c.reported_at DESC NULLS FIRST, c.id DESC LIMIT :limit")
                .param("ventureId", ventureId)
                .param("limit", limit)
                .query((row, number) -> uncosted(row))
                .list();
    }

    @Override
    public Optional<UncostedCall> findUncosted(UUID ventureId, long callId) {
        return jdbc.sql(UNCOSTED + " AND c.id = :callId")
                .param("ventureId", ventureId)
                .param("callId", callId)
                .query((row, number) -> uncosted(row))
                .optional();
    }

    @Override
    public boolean report(UUID ventureId, long callId, ReportedCost cost) {
        return jdbc.sql("""
                        UPDATE llm_calls
                        SET reported_cost_micros = :value, reported_by = :by, reported_at = :at
                        WHERE id = :callId AND venture_id = :ventureId
                          AND cost_micros IS NULL AND reported_cost_micros IS NULL
                        """)
                .param("value", cost.value().micros())
                .param("by", cost.reportedBy())
                .param("at", SqlValues.timestamp(cost.at()))
                .param("callId", callId)
                .param("ventureId", ventureId)
                .update() == 1;
    }

    private static UncostedCall uncosted(ResultSet row) throws SQLException {
        Instant reportedAt = SqlValues.instant(row, "reported_at");
        Optional<ReportedCost> report = reportedAt == null
                ? Optional.empty()
                : Optional.of(new ReportedCost(
                        new Money(row.getLong("reported_cost_micros")), SqlValues.uuid(row, "reported_by"), reportedAt));
        return new UncostedCall(
                row.getLong("id"),
                SqlValues.uuid(row, "run_id"),
                row.getString("agent_id"),
                row.getInt("revision"),
                row.getString("model"),
                SqlValues.instant(row, "created_at"),
                report);
    }
}
