package dev.wasdevv.crew.application.crew;

import dev.wasdevv.crew.domain.run.AgentRun;

public interface RunExecutor {

    void execute(AgentRun claimed, String workerId);

    int recoverExpired();
}
