package dev.wasdevv.crew.application.crew;

final class LeaseLostException extends RuntimeException {

    LeaseLostException() {
        super("A execução já pertence a outro worker ou foi encerrada");
    }
}
