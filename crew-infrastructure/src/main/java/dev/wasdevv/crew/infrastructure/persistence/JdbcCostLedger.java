package dev.wasdevv.crew.infrastructure.persistence;

import dev.wasdevv.crew.application.port.CostLedger;
import dev.wasdevv.crew.application.port.LlmCall;
import dev.wasdevv.crew.domain.cost.Money;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

public final class JdbcCostLedger implements CostLedger {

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
                        SELECT coalesce(sum(cost_micros), 0)::bigint AS known,
                               count(*) > count(cost_micros) AS partial
                        FROM llm_calls WHERE venture_id = :ventureId
                        """)
                .param("ventureId", ventureId)
                .query((row, number) -> new Spending(new Money(row.getLong("known")), row.getBoolean("partial")))
                .single();
    }
}
