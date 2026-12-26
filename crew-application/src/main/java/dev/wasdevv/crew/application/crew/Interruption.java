package dev.wasdevv.crew.application.crew;

import java.io.InterruptedIOException;
import java.nio.channels.ClosedByInterruptException;

final class Interruption {

    private static final int MAXIMUM_CAUSES = 20;

    private Interruption() {}

    static void shield(Runnable work) {
        boolean interrupted = Thread.interrupted();
        try {
            work.run();
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    static boolean caused(Throwable failure) {
        if (Thread.currentThread().isInterrupted()) {
            return true;
        }
        Throwable cause = failure;
        for (int depth = 0; cause != null && depth < MAXIMUM_CAUSES; depth++) {
            if (cause instanceof InterruptedException
                    || cause instanceof ClosedByInterruptException
                    || cause.getClass() == InterruptedIOException.class) {
                return true;
            }
            cause = cause.getCause();
        }
        return false;
    }
}
