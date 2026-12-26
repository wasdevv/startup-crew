package dev.wasdevv.crew.web.controller;

import dev.wasdevv.crew.application.venture.VentureService;
import dev.wasdevv.crew.web.live.EventStreams;
import dev.wasdevv.crew.web.live.StreamLimitException;
import dev.wasdevv.crew.web.security.CrewUser;
import java.util.OptionalLong;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@Controller
public final class EventController {

    private static final String RETRY_SECONDS = "30";

    private final VentureService ventures;
    private final EventStreams streams;

    public EventController(VentureService ventures, EventStreams streams) {
        this.ventures = ventures;
        this.streams = streams;
    }

    @GetMapping(path = "/ventures/{id}/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public ResponseEntity<SseEmitter> events(
            @PathVariable UUID id,
            @RequestHeader(name = "Last-Event-ID", required = false) String lastEventId,
            @RequestParam(required = false) String after,
            @AuthenticationPrincipal CrewUser user) {
        ventures.get(id, user.id());
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header("X-Accel-Buffering", "no")
                .body(streams.open(id, user.id(), sequence(lastEventId == null ? after : lastEventId)));
    }

    @ExceptionHandler(StreamLimitException.class)
    public ResponseEntity<Void> full() {
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header(HttpHeaders.RETRY_AFTER, RETRY_SECONDS)
                .build();
    }

    private static OptionalLong sequence(String text) {
        return text != null && text.matches("\\d{1,18}")
                ? OptionalLong.of(Long.parseLong(text))
                : OptionalLong.empty();
    }
}
