package dev.wasdevv.crew.infrastructure.persistence;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.json.JsonMapper;
import dev.wasdevv.crew.application.port.RunRepository;
import dev.wasdevv.crew.application.port.RunSummary;
import dev.wasdevv.crew.domain.DomainException;
import dev.wasdevv.crew.domain.cost.Money;
import dev.wasdevv.crew.domain.run.AgentRun;
import dev.wasdevv.crew.domain.run.RunStatus;
import dev.wasdevv.crew.domain.run.StopReason;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.postgresql.util.PSQLException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.core.simple.JdbcClient.StatementSpec;

public final class JdbcRunRepository implements RunRepository {

    private static final TypeReference<Map<String, UUID>> INPUTS = new TypeReference<>() {};

    private static final String COLUMNS = """
            r.id, r.venture_id, r.agent_id, r.revision, r.status, r.feedback, r.prompt_version, r.stop_reason,
            r.failure_detail, r.created_at, r.started_at, r.finished_at,
            (SELECT jsonb_object_agg(i.agent_id, i.input_run_id) FROM run_inputs i WHERE i.run_id = r.id) AS inputs
            """;

    private static final String SUMMARY = "SELECT " + COLUMNS + """
            , coalesce(cost.known, 0) AS known, cost.partial, cost.includes_reported,
            coalesce(d.claims, 0) AS claims, coalesce(d.unsupported_claims, 0) AS unsupported_claims
            FROM agent_runs r
            LEFT JOIN deliverables d ON d.run_id = r.id
            CROSS JOIN LATERAL (
                SELECT sum(coalesce(c.cost_micros, c.reported_cost_micros))::bigint AS known,
                       count(*) > count(coalesce(c.cost_micros, c.reported_cost_micros)) AS partial,
                       count(c.reported_cost_micros) > 0 AS includes_reported
                FROM llm_calls c WHERE c.run_id = r.id
            ) cost
            """;

    private final JdbcClient jdbc;
    private final JsonMapper json = JsonMapper.builder().build();

    public JdbcRunRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void insert(AgentRun run) {
        List<Map.Entry<String, UUID>> inputs = List.copyOf(run.inputs().entrySet());
        translatingConflicts(() -> jdbc.sql("""
                        WITH created AS (
                            INSERT INTO agent_runs (
                                id, venture_id, agent_id, revision, status, feedback, prompt_version, stop_reason,
                                failure_detail, created_at, started_at, finished_at)
                            VALUES (
                                :id, :ventureId, :agentId, :revision, :status, :feedback, :promptVersion, :stopReason,
                                :failureDetail, :createdAt, :startedAt, :finishedAt)
                            RETURNING id
                        )
                        INSERT INTO run_inputs (run_id, agent_id, input_run_id)
                        SELECT created.id, input.agent_id, input.run_id
                        FROM created, unnest(CAST(:inputAgents AS text[]), CAST(:inputRuns AS uuid[]))
                            AS input (agent_id, run_id)
                        """)
                .param("id", run.id())
                .param("ventureId", run.ventureId())
                .param("agentId", run.agentId())
                .param("revision", run.revision())
                .param("status", run.status().name())
                .param("feedback", SqlValues.text(run.feedback()))
                .param("promptVersion", run.promptVersion())
                .param("stopReason", name(run.stopReason()))
                .param("failureDetail", SqlValues.text(run.failureDetail()))
                .param("createdAt", SqlValues.timestamp(run.createdAt()))
                .param("startedAt", SqlValues.timestamp(run.startedAt()))
                .param("finishedAt", SqlValues.timestamp(run.finishedAt()))
                .param("inputAgents", inputs.stream().map(Map.Entry::getKey).toArray(String[]::new))
                .param("inputRuns", SqlValues.uuids(inputs.stream().map(Map.Entry::getValue).toList()))
                .update());
    }

    @Override
    public boolean update(AgentRun run, String expectedStatus) {
        return write(run, "status = :expected", Map.of("expected", expectedStatus));
    }

    @Override
    public Optional<AgentRun> find(UUID id) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM agent_runs r WHERE r.id = :id")
                .param("id", id)
                .query((row, number) -> run(row))
                .optional();
    }

    @Override
    public Optional<AgentRun> findInVenture(UUID id, UUID ventureId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM agent_runs r WHERE r.id = :id AND r.venture_id = :ventureId")
                .param("id", id)
                .param("ventureId", ventureId)
                .query((row, number) -> run(row))
                .optional();
    }

    @Override
    public List<RunSummary> latestByAgent(UUID ventureId) {
        return jdbc.sql(SUMMARY + """
                        WHERE r.id IN (
                            SELECT DISTINCT ON (agent_id) id FROM agent_runs
                            WHERE venture_id = :ventureId ORDER BY agent_id, revision DESC)
                        ORDER BY r.agent_id
                        """)
                .param("ventureId", ventureId)
                .query((row, number) -> summary(row))
                .list();
    }

    @Override
    public List<RunSummary> history(UUID ventureId, String agentId) {
        return jdbc.sql(SUMMARY + """
                        WHERE r.venture_id = :ventureId AND r.agent_id = :agentId
                        ORDER BY r.revision DESC
                        """)
                .param("ventureId", ventureId)
                .param("agentId", agentId)
                .query((row, number) -> summary(row))
                .list();
    }

    @Override
    public List<AgentRun> approved(UUID ventureId) {
        return jdbc.sql("SELECT " + COLUMNS + """
                        FROM agent_runs r WHERE r.venture_id = :ventureId AND r.status = 'APPROVED'
                        ORDER BY r.agent_id
                        """)
                .param("ventureId", ventureId)
                .query((row, number) -> run(row))
                .list();
    }

    @Override
    public int nextRevision(UUID ventureId, String agentId) {
        return jdbc.sql("""
                        SELECT coalesce(max(revision), 0) + 1 FROM agent_runs
                        WHERE venture_id = :ventureId AND agent_id = :agentId
                        """)
                .param("ventureId", ventureId)
                .param("agentId", agentId)
                .query(Integer.class)
                .single();
    }

    @Override
    public Optional<AgentRun> claimNext(String workerId, Instant now, Duration lease) {
        return jdbc.sql("""
                        WITH next AS MATERIALIZED (
                            SELECT id FROM agent_runs WHERE status = 'QUEUED'
                            ORDER BY created_at, id LIMIT 1 FOR UPDATE SKIP LOCKED
                        )
                        UPDATE agent_runs r
                        SET status = 'RUNNING', started_at = :now, lease_owner = :workerId, lease_until = :until
                        FROM next WHERE r.id = next.id
                        RETURNING
                        """ + COLUMNS)
                .param("now", SqlValues.timestamp(now))
                .param("workerId", workerId)
                .param("until", SqlValues.timestamp(now.plus(lease)))
                .query((row, number) -> run(row))
                .optional();
    }

    @Override
    public boolean renewLease(UUID runId, String workerId, Instant now, Duration lease) {
        return jdbc.sql("""
                        UPDATE agent_runs SET lease_until = :until
                        WHERE id = :id AND status = 'RUNNING' AND lease_owner = :workerId
                        """)
                .param("until", SqlValues.timestamp(now.plus(lease)))
                .param("id", runId)
                .param("workerId", workerId)
                .update() == 1;
    }

    @Override
    public boolean finish(AgentRun run, String workerId) {
        return write(run, "status = 'RUNNING' AND lease_owner = :workerId", Map.of("workerId", workerId));
    }

    @Override
    public boolean interrupt(AgentRun run, Instant now) {
        return write(run, "status = 'RUNNING' AND lease_until < :now", Map.of("now", SqlValues.timestamp(now)));
    }

    @Override
    public List<AgentRun> expired(Instant now, int limit) {
        return jdbc.sql("SELECT " + COLUMNS + """
                        FROM agent_runs r WHERE r.status = 'RUNNING' AND r.lease_until < :now
                        ORDER BY r.lease_until, r.id LIMIT :limit
                        """)
                .param("now", SqlValues.timestamp(now))
                .param("limit", limit)
                .query((row, number) -> run(row))
                .list();
    }

    private boolean write(AgentRun run, String condition, Map<String, Object> conditionValues) {
        StatementSpec statement = jdbc.sql("""
                        UPDATE agent_runs
                        SET status = :status, prompt_version = :promptVersion, stop_reason = :stopReason,
                            failure_detail = :failureDetail, started_at = :startedAt, finished_at = :finishedAt,
                            lease_owner = CASE WHEN :status = 'RUNNING' THEN lease_owner END,
                            lease_until = CASE WHEN :status = 'RUNNING' THEN lease_until END
                        WHERE id = :id AND
                        """ + condition)
                .param("id", run.id())
                .param("status", run.status().name())
                .param("promptVersion", run.promptVersion())
                .param("stopReason", name(run.stopReason()))
                .param("failureDetail", SqlValues.text(run.failureDetail()))
                .param("startedAt", SqlValues.timestamp(run.startedAt()))
                .param("finishedAt", SqlValues.timestamp(run.finishedAt()))
                .params(conditionValues);
        return translatingConflicts(statement::update) == 1;
    }

    private static int translatingConflicts(Supplier<Integer> write) {
        try {
            return write.get();
        } catch (DuplicateKeyException conflict) {
            throw switch (constraint(conflict)) {
                case "agent_runs_one_active" -> new DomainException(
                        "run.already_active", "Este agente já tem uma execução em andamento ou aguardando revisão");
                case "agent_runs_one_approved" -> new DomainException(
                        "run.already_approved", "Este agente já tem uma entrega aprovada");
                case "agent_runs_venture_id_agent_id_revision_key" -> new DomainException(
                        "run.revision_conflict", "Outra execução deste agente acabou de ser criada");
                default -> conflict;
            };
        }
    }

    private static String constraint(DuplicateKeyException conflict) {
        return conflict.getMostSpecificCause() instanceof PSQLException cause
                        && cause.getServerErrorMessage() != null
                        && cause.getServerErrorMessage().getConstraint() != null
                ? cause.getServerErrorMessage().getConstraint()
                : "";
    }

    private static String name(StopReason reason) {
        return reason == null ? null : reason.name();
    }

    private RunSummary summary(ResultSet row) throws SQLException {
        return new RunSummary(
                run(row),
                new Money(row.getLong("known")),
                row.getBoolean("partial"),
                row.getBoolean("includes_reported"),
                row.getLong("claims"),
                row.getLong("unsupported_claims"));
    }

    private AgentRun run(ResultSet row) throws SQLException {
        String stopReason = row.getString("stop_reason");
        return new AgentRun(
                SqlValues.uuid(row, "id"),
                SqlValues.uuid(row, "venture_id"),
                row.getString("agent_id"),
                row.getInt("revision"),
                RunStatus.valueOf(row.getString("status")),
                inputs(row.getString("inputs")),
                row.getString("feedback"),
                row.getString("prompt_version"),
                stopReason == null ? null : StopReason.valueOf(stopReason),
                row.getString("failure_detail"),
                SqlValues.instant(row, "created_at"),
                SqlValues.instant(row, "started_at"),
                SqlValues.instant(row, "finished_at"));
    }

    private Map<String, UUID> inputs(String content) {
        try {
            return content == null ? Map.of() : json.readValue(content, INPUTS);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Não foi possível ler as entradas da execução", failure);
        }
    }
}
