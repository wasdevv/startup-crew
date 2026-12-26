package dev.wasdevv.crew.application.port;

import java.util.function.Supplier;

public interface Transactions {

    <T> T inTransaction(Supplier<T> work);

    default void run(Runnable work) {
        inTransaction(() -> {
            work.run();
            return null;
        });
    }
}
