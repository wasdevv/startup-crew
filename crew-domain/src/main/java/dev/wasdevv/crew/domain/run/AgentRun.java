package dev.wasdevv.crew.domain.run;

import dev.wasdevv.crew.domain.DomainException;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record AgentRun(
        UUID id,
        UUID ventureId,
        String agentId,
        int revision,
        RunStatus status,
        Map<String, UUID> inputs,
        String feedback,
        String promptVersion,
        StopReason stopReason,
        String failureDetail,
        Instant createdAt,
        Instant startedAt,
        Instant finishedAt) {

    public AgentRun {
        inputs = Map.copyOf(inputs);
        feedback = feedback == null ? "" : feedback.strip();
    }

    public static AgentRun queue(
            UUID id,
            UUID ventureId,
            String agentId,
            int revision,
            Map<String, UUID> inputs,
            String feedback,
            String promptVersion,
            Instant now) {
        return new AgentRun(
                id, ventureId, agentId, revision, RunStatus.QUEUED, inputs, feedback, promptVersion, null, null, now,
                null, null);
    }

    public AgentRun start(Instant now) {
        require(RunStatus.QUEUED);
        return with(RunStatus.RUNNING, null, null, now, null);
    }

    public AgentRun submit(Instant now) {
        require(RunStatus.RUNNING);
        return with(RunStatus.AWAITING_REVIEW, null, null, startedAt, now);
    }

    public AgentRun approve() {
        require(RunStatus.AWAITING_REVIEW);
        return with(RunStatus.APPROVED, null, null, startedAt, finishedAt);
    }

    public AgentRun requestChanges() {
        if (status != RunStatus.AWAITING_REVIEW && status != RunStatus.APPROVED) {
            throw invalid();
        }
        return with(RunStatus.CHANGES_REQUESTED, null, null, startedAt, finishedAt);
    }

    public AgentRun fail(StopReason reason, String detail, Instant now) {
        require(RunStatus.RUNNING);
        return with(RunStatus.FAILED, reason, detail, startedAt, now);
    }

    public AgentRun cancel(Instant now) {
        require(RunStatus.QUEUED);
        return with(RunStatus.CANCELLED, null, null, startedAt, now);
    }

    public AgentRun renderedWith(String version) {
        return new AgentRun(
                id, ventureId, agentId, revision, status, inputs, feedback, version, stopReason, failureDetail,
                createdAt, startedAt, finishedAt);
    }

    private void require(RunStatus expected) {
        if (status != expected) {
            throw invalid();
        }
    }

    private DomainException invalid() {
        return new DomainException("run.invalid_transition", "A execução está em " + status + " e não aceita essa ação");
    }

    private AgentRun with(RunStatus next, StopReason reason, String detail, Instant started, Instant finished) {
        return new AgentRun(
                id, ventureId, agentId, revision, next, inputs, feedback, promptVersion, reason, detail, createdAt,
                started, finished);
    }
}
