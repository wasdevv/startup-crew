package dev.wasdevv.crew.domain.run;

public enum RunStatus {
    QUEUED,
    RUNNING,
    AWAITING_REVIEW,
    APPROVED,
    CHANGES_REQUESTED,
    FAILED,
    CANCELLED;

    public boolean isActive() {
        return this == QUEUED || this == RUNNING || this == AWAITING_REVIEW;
    }
}
