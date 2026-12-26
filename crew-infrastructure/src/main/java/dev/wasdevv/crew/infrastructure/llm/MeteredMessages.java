package dev.wasdevv.crew.infrastructure.llm;

import com.anthropic.client.AnthropicClient;
import com.anthropic.core.http.StreamResponse;
import com.anthropic.helpers.BetaMessageAccumulator;
import com.anthropic.models.beta.messages.BetaMessage;
import com.anthropic.models.beta.messages.BetaRawMessageStreamEvent;
import com.anthropic.models.beta.messages.BetaStopReason;
import com.anthropic.models.beta.messages.MessageCreateParams;
import dev.wasdevv.crew.application.port.AgentModel.Session;
import dev.wasdevv.crew.application.port.AgentModelException;
import dev.wasdevv.crew.domain.run.StopReason;
import java.time.Duration;
import java.util.Iterator;

final class MeteredMessages {

    private static final Duration LONGEST_DELAY = Duration.ofSeconds(30);

    private final AnthropicClient client;
    private final UsageReader usage;
    private final int maxAttempts;
    private final Duration retryDelay;

    MeteredMessages(AnthropicClient client, UsageReader usage, int maxAttempts, Duration retryDelay) {
        this.client = client;
        this.usage = usage;
        this.maxAttempts = maxAttempts;
        this.retryDelay = retryDelay;
    }

    BetaMessage send(MessageCreateParams params, Session session) {
        for (int attempt = 1; ; attempt++) {
            session.beforeCall();
            Attempt result = stream(params);
            ProviderFailure failure = result.failure();
            if (failure == null) {
                session.afterCall(usage.complete(result.message(), stopReason(result.message())));
                return result.message();
            }
            if (result.message() != null) {
                session.afterCall(usage.interrupted(result.message()));
                throw failure.translate();
            }
            if (!failure.neverReachedTheModel()) {
                session.afterCall(usage.unanswered());
                throw failure.translate();
            }
            Duration delay = failure.requestedDelay().orElse(retryDelay.multipliedBy(1L << (attempt - 1)));
            if (attempt >= maxAttempts || !failure.canRetry() || delay.compareTo(LONGEST_DELAY) > 0) {
                throw failure.translate();
            }
            pause(delay);
        }
    }

    static String stopReason(BetaMessage message) {
        return message.stopReason().map(BetaStopReason::asString).orElse("missing");
    }

    private Attempt stream(MessageCreateParams params) {
        BetaMessageAccumulator accumulator = BetaMessageAccumulator.create();
        BetaMessage opened = null;
        try (StreamResponse<BetaRawMessageStreamEvent> response = client.beta().messages().createStreaming(params)) {
            Iterator<BetaRawMessageStreamEvent> events = response.stream().iterator();
            while (events.hasNext()) {
                BetaRawMessageStreamEvent event = events.next();
                if (event.messageStart().isPresent()) {
                    opened = event.messageStart().get().message();
                }
                accumulator.accumulate(event);
            }
            return new Attempt(accumulator.message(), null);
        } catch (RuntimeException failure) {
            return new Attempt(opened, new ProviderFailure(failure));
        }
    }

    private static void pause(Duration delay) {
        try {
            Thread.sleep(delay);
        } catch (InterruptedException interruption) {
            Thread.currentThread().interrupt();
            throw new AgentModelException(StopReason.INTERRUPTED, "A espera pelo modelo foi interrompida");
        }
    }

    private record Attempt(BetaMessage message, ProviderFailure failure) {}
}
