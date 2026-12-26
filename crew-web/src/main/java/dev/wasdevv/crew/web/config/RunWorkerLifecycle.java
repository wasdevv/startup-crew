package dev.wasdevv.crew.web.config;

import dev.wasdevv.crew.infrastructure.worker.RunWorker;
import org.springframework.context.SmartLifecycle;

final class RunWorkerLifecycle implements SmartLifecycle {

    private final RunWorker worker;
    private final boolean enabled;

    RunWorkerLifecycle(RunWorker worker, boolean enabled) {
        this.worker = worker;
        this.enabled = enabled;
    }

    @Override
    public void start() {
        worker.start();
    }

    @Override
    public void stop() {
        worker.stop();
    }

    @Override
    public boolean isRunning() {
        return worker.isRunning();
    }

    @Override
    public boolean isAutoStartup() {
        return enabled;
    }
}
