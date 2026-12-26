package dev.wasdevv.crew.web.live;

import dev.wasdevv.crew.application.port.RunEvent;
import dev.wasdevv.crew.application.port.RunEvents;
import java.io.IOException;
import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationListener;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

public final class EventStreams implements AutoCloseable, ApplicationListener<ContextClosedEvent> {

    private static final Logger LOG = LoggerFactory.getLogger(EventStreams.class);
    private static final int BATCH = 200;
    private static final long RETRY_MILLIS = 3000;
    private static final long UNKNOWN = Long.MAX_VALUE;

    private final RunEvents events;
    private final Limits limits;
    private final Set<Stream> open = new LinkedHashSet<>();
    private boolean closed;

    public EventStreams(RunEvents events, Limits limits) {
        this.events = events;
        this.limits = limits;
    }

    public SseEmitter open(UUID ventureId, UUID userId, OptionalLong lastSeen) {
        SseEmitter emitter = new SseEmitter(0L);
        Stream stream = new Stream(ventureId, userId, lastSeen, emitter);
        reserve(stream);
        emitter.onCompletion(stream::stop);
        emitter.onTimeout(stream::stop);
        emitter.onError(failure -> stream.stop());
        Thread.ofVirtual().name("crew-stream-" + ventureId).start(stream);
        return emitter;
    }

    public synchronized int connections() {
        return open.size();
    }

    @Override
    public void onApplicationEvent(ContextClosedEvent event) {
        close();
    }

    @Override
    public synchronized void close() {
        closed = true;
        open.forEach(Stream::stop);
    }

    private synchronized void reserve(Stream stream) {
        if (closed || open.size() >= limits.maxConnections()) {
            throw new StreamLimitException();
        }
        List<Stream> mine = open.stream()
                .filter(other -> other.userId.equals(stream.userId) && !other.stopped)
                .toList();
        if (mine.size() >= limits.maxPerUser()) {
            mine.getFirst().stop();
        }
        open.add(stream);
    }

    private synchronized void release(Stream stream) {
        open.remove(stream);
    }

    public record Limits(int maxConnections, int maxPerUser, Duration heartbeat, Duration lifetime) {}

    private final class Stream implements Runnable {

        private final UUID ventureId;
        private final UUID userId;
        private final SseEmitter emitter;
        private final AtomicLong cursor;
        private final Semaphore signal = new Semaphore(0);
        private volatile boolean stopped;

        private Stream(UUID ventureId, UUID userId, OptionalLong lastSeen, SseEmitter emitter) {
            this.ventureId = ventureId;
            this.userId = userId;
            this.cursor = new AtomicLong(lastSeen.orElse(UNKNOWN));
            this.emitter = emitter;
        }

        @Override
        public void run() {
            try (AutoCloseable subscription = events.subscribe(ventureId, this::notice)) {
                emitter.send(SseEmitter.event().name("ready").reconnectTime(RETRY_MILLIS).data("{}"));
                follow();
            } catch (IOException | IllegalStateException disconnected) {
                LOG.debug("Conexão ao vivo encerrada pelo navegador");
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            } catch (Exception failure) {
                LOG.warn("Conexão ao vivo da venture {} encerrada por erro", ventureId, failure);
            } finally {
                stopped = true;
                release(this);
                emitter.complete();
            }
        }

        private void notice(RunEvent event) {
            cursor.compareAndSet(UNKNOWN, event.sequence() - 1);
            signal.release();
        }

        private void stop() {
            stopped = true;
            signal.release();
        }

        private void follow() throws IOException, InterruptedException {
            long end = System.nanoTime() + limits.lifetime().toNanos();
            sendUnseen();
            while (!stopped && System.nanoTime() - end < 0) {
                if (signal.tryAcquire(limits.heartbeat().toMillis(), TimeUnit.MILLISECONDS)) {
                    signal.drainPermits();
                    sendUnseen();
                } else {
                    emitter.send(SseEmitter.event().comment("ping"));
                }
            }
        }

        private void sendUnseen() throws IOException {
            while (!stopped && cursor.get() != UNKNOWN) {
                List<RunEvent> batch = events.after(ventureId, cursor.get(), BATCH);
                for (RunEvent event : batch) {
                    emitter.send(SseEmitter.event()
                            .id(Long.toString(event.sequence()))
                            .name("run")
                            .data("{\"runId\":\"" + event.runId() + "\",\"type\":\"" + event.type() + "\"}"));
                    cursor.set(event.sequence());
                }
                if (batch.size() < BATCH) {
                    return;
                }
            }
        }
    }
}
