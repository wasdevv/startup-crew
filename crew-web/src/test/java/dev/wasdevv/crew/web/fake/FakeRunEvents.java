package dev.wasdevv.crew.web.fake;

import dev.wasdevv.crew.application.port.RunEvent;
import dev.wasdevv.crew.application.port.RunEvents;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

public final class FakeRunEvents implements RunEvents {

    private final List<RunEvent> stored = new CopyOnWriteArrayList<>();
    private final List<Subscription> subscriptions = new CopyOnWriteArrayList<>();
    private volatile Runnable beforeRead = () -> {};

    @Override
    public void publish(UUID ventureId, UUID runId, RunEvent.Type type, String detail) {
        notifyAbout(store(ventureId, runId, type, detail, Instant.now()));
    }

    public synchronized RunEvent store(UUID ventureId, UUID runId, RunEvent.Type type, String detail, Instant at) {
        RunEvent event = new RunEvent(stored.size() + 1, ventureId, runId, type, detail, at);
        stored.add(event);
        return event;
    }

    public void notifyAbout(RunEvent event) {
        subscriptions.stream()
                .filter(subscription -> subscription.ventureId().equals(event.ventureId()))
                .forEach(subscription -> subscription.listener().accept(event));
    }

    public void beforeNextRead(Runnable action) {
        beforeRead = action;
    }

    public int subscribers() {
        return subscriptions.size();
    }

    @Override
    public List<RunEvent> after(UUID ventureId, long sequence, int limit) {
        List<RunEvent> found = stored.stream()
                .filter(event -> event.ventureId().equals(ventureId) && event.sequence() > sequence)
                .limit(limit)
                .toList();
        Runnable action = beforeRead;
        beforeRead = () -> {};
        action.run();
        return found;
    }

    @Override
    public List<RunEvent> ofRun(UUID runId) {
        return stored.stream().filter(event -> event.runId().equals(runId)).toList();
    }

    @Override
    public AutoCloseable subscribe(UUID ventureId, Consumer<RunEvent> listener) {
        Subscription subscription = new Subscription(ventureId, listener);
        subscriptions.add(subscription);
        return () -> subscriptions.removeIf(open -> open == subscription);
    }

    private record Subscription(UUID ventureId, Consumer<RunEvent> listener) {}
}
