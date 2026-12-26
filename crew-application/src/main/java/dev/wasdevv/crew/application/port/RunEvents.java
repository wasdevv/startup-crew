package dev.wasdevv.crew.application.port;

import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

public interface RunEvents {

    void publish(UUID ventureId, UUID runId, RunEvent.Type type, String detail);

    List<RunEvent> after(UUID ventureId, long sequence, int limit);

    List<RunEvent> ofRun(UUID runId);

    AutoCloseable subscribe(UUID ventureId, Consumer<RunEvent> listener);
}
