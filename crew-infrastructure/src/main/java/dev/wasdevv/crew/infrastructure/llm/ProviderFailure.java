package dev.wasdevv.crew.infrastructure.llm;

import com.anthropic.errors.AnthropicServiceException;
import com.anthropic.errors.BadRequestException;
import com.anthropic.errors.ContentTooLargeException;
import com.anthropic.errors.InternalServerException;
import com.anthropic.errors.NotFoundException;
import com.anthropic.errors.OverloadedException;
import com.anthropic.errors.PaymentRequiredException;
import com.anthropic.errors.PermissionDeniedException;
import com.anthropic.errors.RateLimitException;
import com.anthropic.errors.SseException;
import com.anthropic.errors.UnauthorizedException;
import com.anthropic.models.ErrorType;
import dev.wasdevv.crew.application.port.AgentModelException;
import dev.wasdevv.crew.domain.run.StopReason;
import java.net.ConnectException;
import java.net.UnknownHostException;
import java.time.Duration;
import java.util.Optional;
import java.util.stream.Stream;

record ProviderFailure(RuntimeException error) {

    private static final String SPEND_LIMIT = "enforced_spend_limit_reached";

    boolean neverReachedTheModel() {
        return rejectedOverHttp() || neverConnected();
    }

    boolean canRetry() {
        return neverConnected()
                || error instanceof OverloadedException
                || error instanceof InternalServerException
                || (error instanceof RateLimitException limit && !reachedSpendLimit(limit));
    }

    Optional<Duration> requestedDelay() {
        if (!(error instanceof AnthropicServiceException service)) {
            return Optional.empty();
        }
        return service.headers().values("retry-after").stream()
                .filter(value -> value.matches("\\d{1,6}"))
                .findFirst()
                .map(value -> Duration.ofSeconds(Long.parseLong(value)));
    }

    AgentModelException translate() {
        if (Thread.currentThread().isInterrupted()) {
            return new AgentModelException(StopReason.INTERRUPTED, "A chamada ao modelo foi interrompida");
        }
        return new AgentModelException(StopReason.PROVIDER_ERROR, message() + details());
    }

    private String message() {
        return switch (error) {
            case UnauthorizedException ignored -> "O provedor do modelo recusou a credencial configurada";
            case PermissionDeniedException ignored -> "A credencial configurada não tem permissão para usar o modelo";
            case PaymentRequiredException ignored -> "A conta do provedor do modelo tem uma pendência de pagamento";
            case NotFoundException ignored -> "O modelo configurado não existe ou não está disponível para a conta";
            case ContentTooLargeException ignored -> "O pedido ao modelo passou do tamanho aceito";
            case BadRequestException ignored -> "O provedor do modelo considerou o pedido inválido";
            case RateLimitException limit when reachedSpendLimit(limit) ->
                    "O limite mensal de gasto no provedor do modelo foi atingido";
            case RateLimitException ignored -> "O provedor do modelo limitou o número de pedidos. Tente mais tarde";
            case OverloadedException ignored -> "O provedor do modelo está sobrecarregado. Tente mais tarde";
            case SseException ignored -> "O provedor do modelo interrompeu a resposta com um erro";
            case AnthropicServiceException ignored -> "O provedor do modelo falhou ao responder";
            default -> neverConnected()
                    ? "Não foi possível conectar ao provedor do modelo"
                    : "A resposta do provedor do modelo se perdeu antes do fim";
        };
    }

    private String details() {
        if (!(error instanceof AnthropicServiceException service)) {
            return "";
        }
        String type = service.type().map(ErrorType::asString).map(value -> ", " + value).orElse("");
        String request = service.requestId().map(value -> ", pedido " + value).orElse("");
        return " (HTTP " + service.statusCode() + type + request + ")";
    }

    private static boolean reachedSpendLimit(RateLimitException limit) {
        return SPEND_LIMIT.equals(limit.errorCode().orElse(""));
    }

    private boolean rejectedOverHttp() {
        return error instanceof AnthropicServiceException && !(error instanceof SseException);
    }

    private boolean neverConnected() {
        return Stream.<Throwable>iterate(error, cause -> cause != null, Throwable::getCause)
                .limit(10)
                .anyMatch(cause -> cause instanceof ConnectException || cause instanceof UnknownHostException);
    }
}
