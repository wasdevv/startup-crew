package dev.wasdevv.crew.web.live;

public final class StreamLimitException extends RuntimeException {

    public StreamLimitException() {
        super("Limite de conexões ao vivo atingido");
    }
}
