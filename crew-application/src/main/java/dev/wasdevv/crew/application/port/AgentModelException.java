package dev.wasdevv.crew.application.port;

import dev.wasdevv.crew.domain.run.StopReason;

public class AgentModelException extends RuntimeException {

    private final StopReason reason;

    public AgentModelException(StopReason reason, String message, Throwable cause) {
        super(message, cause);
        this.reason = reason;
    }

    public AgentModelException(StopReason reason, String message) {
        this(reason, message, null);
    }

    public StopReason reason() {
        return reason;
    }
}
