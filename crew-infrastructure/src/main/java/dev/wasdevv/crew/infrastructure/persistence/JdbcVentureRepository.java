package dev.wasdevv.crew.infrastructure.persistence;

import dev.wasdevv.crew.application.port.Page;
import dev.wasdevv.crew.application.port.VentureOverview;
import dev.wasdevv.crew.application.port.VentureRepository;
import dev.wasdevv.crew.domain.cost.Money;
import dev.wasdevv.crew.domain.venture.Venture;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.jdbc.core.simple.JdbcClient;

public final class JdbcVentureRepository implements VentureRepository {

    private static final String COLUMNS =
            "id, owner_id, name, pitch, market, budget_micros, extra_instructions, created_at";

    private final JdbcClient jdbc;

    public JdbcVentureRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void insert(Venture venture) {
        jdbc.sql("""
                        INSERT INTO ventures (
                            id, owner_id, name, pitch, market, budget_micros, extra_instructions, created_at)
                        VALUES (:id, :ownerId, :name, :pitch, :market, :budget, :extraInstructions, :createdAt)
                        """)
                .param("id", venture.id())
                .param("ownerId", venture.ownerId())
                .param("name", venture.name())
                .param("pitch", venture.pitch())
                .param("market", venture.market())
                .param("budget", venture.budget().micros())
                .param("extraInstructions", venture.extraInstructions())
                .param("createdAt", SqlValues.timestamp(venture.createdAt()))
                .update();
    }

    @Override
    public void update(Venture venture) {
        jdbc.sql("""
                        UPDATE ventures
                        SET name = :name, pitch = :pitch, market = :market, budget_micros = :budget,
                            extra_instructions = :extraInstructions
                        WHERE id = :id AND owner_id = :ownerId
                        """)
                .param("id", venture.id())
                .param("ownerId", venture.ownerId())
                .param("name", venture.name())
                .param("pitch", venture.pitch())
                .param("market", venture.market())
                .param("budget", venture.budget().micros())
                .param("extraInstructions", venture.extraInstructions())
                .update();
    }

    @Override
    public Optional<Venture> find(UUID id) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM ventures WHERE id = :id")
                .param("id", id)
                .query((row, number) -> venture(row))
                .optional();
    }

    @Override
    public Optional<Venture> findOwned(UUID id, UUID ownerId) {
        return owned(id, ownerId, "");
    }

    @Override
    public Optional<Venture> lockOwned(UUID id, UUID ownerId) {
        return owned(id, ownerId, " FOR NO KEY UPDATE");
    }

    @Override
    public Page<VentureOverview> overview(UUID ownerId, int page, int size) {
        List<VentureOverview> items = new ArrayList<>();
        AtomicLong total = new AtomicLong();
        jdbc.sql("""
                        WITH page AS (
                            SELECT * FROM ventures WHERE owner_id = :ownerId
                            ORDER BY created_at DESC, id LIMIT :size OFFSET :offset
                        ), runs AS (
                            SELECT venture_id,
                                   count(*) FILTER (WHERE status = 'APPROVED') AS approved,
                                   count(*) FILTER (WHERE status IN ('QUEUED', 'RUNNING', 'AWAITING_REVIEW')) AS active
                            FROM agent_runs WHERE venture_id IN (SELECT id FROM page) GROUP BY venture_id
                        ), costs AS (
                            SELECT venture_id, sum(coalesce(cost_micros, reported_cost_micros))::bigint AS known,
                                   count(*) > count(coalesce(cost_micros, reported_cost_micros)) AS partial,
                                   count(reported_cost_micros) > 0 AS includes_reported
                            FROM llm_calls WHERE venture_id IN (SELECT id FROM page) GROUP BY venture_id
                        )
                        SELECT total.ventures AS total, page.*,
                               coalesce(runs.approved, 0) AS approved, coalesce(runs.active, 0) AS active,
                               coalesce(costs.known, 0) AS known, coalesce(costs.partial, false) AS partial,
                               coalesce(costs.includes_reported, false) AS includes_reported
                        FROM (SELECT count(*) AS ventures FROM ventures WHERE owner_id = :ownerId) total
                        LEFT JOIN page ON true
                        LEFT JOIN runs ON runs.venture_id = page.id
                        LEFT JOIN costs ON costs.venture_id = page.id
                        ORDER BY page.created_at DESC, page.id
                        """)
                .param("ownerId", ownerId)
                .param("size", size)
                .param("offset", (long) page * size)
                .query(row -> {
                    total.set(row.getLong("total"));
                    if (row.getObject("id") != null) {
                        items.add(new VentureOverview(
                                venture(row),
                                row.getInt("approved"),
                                row.getInt("active"),
                                new Money(row.getLong("known")),
                                row.getBoolean("partial"),
                                row.getBoolean("includes_reported")));
                    }
                });
        return new Page<>(items, page, size, total.get());
    }

    private Optional<Venture> owned(UUID id, UUID ownerId, String lock) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM ventures WHERE id = :id AND owner_id = :ownerId" + lock)
                .param("id", id)
                .param("ownerId", ownerId)
                .query((row, number) -> venture(row))
                .optional();
    }

    private static Venture venture(ResultSet row) throws SQLException {
        return new Venture(
                SqlValues.uuid(row, "id"),
                SqlValues.uuid(row, "owner_id"),
                row.getString("name"),
                row.getString("pitch"),
                row.getString("market"),
                new Money(row.getLong("budget_micros")),
                row.getString("extra_instructions"),
                SqlValues.instant(row, "created_at"));
    }
}
