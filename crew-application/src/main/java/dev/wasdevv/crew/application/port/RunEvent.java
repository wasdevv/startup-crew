package dev.wasdevv.crew.application.port;

import java.time.Instant;
import java.util.UUID;

public record RunEvent(long sequence, UUID ventureId, UUID runId, Type type, String detail, Instant at) {

    public enum Type {
        QUEUED,
        STARTED,
        TOOL_CALLED,
        MODEL_ANSWERED,
        CITATIONS_CHECKED,
        SUBMITTED,
        APPROVED,
        CHANGES_REQUESTED,
        FAILED,
        CANCELLED,
        COST_REPORTED
    }
}
