package dev.wasdevv.crew.application.port;

import java.util.List;

public record Page<T>(List<T> items, int number, int size, long total) {

    public Page {
        items = List.copyOf(items);
    }

    public boolean hasNext() {
        return (long) (number + 1) * size < total;
    }
}
