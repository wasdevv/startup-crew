package dev.wasdevv.crew.web.view;

import dev.wasdevv.crew.domain.run.RunStatus;

final class States {

    private States() {}

    static String of(RunStatus status) {
        return switch (status) {
            case QUEUED -> "queued";
            case RUNNING -> "running";
            case AWAITING_REVIEW -> "review";
            case APPROVED -> "approved";
            case CHANGES_REQUESTED -> "changes";
            case FAILED -> "failed";
            case CANCELLED -> "cancelled";
        };
    }
}
