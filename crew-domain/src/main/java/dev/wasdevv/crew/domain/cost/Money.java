package dev.wasdevv.crew.domain.cost;

import dev.wasdevv.crew.domain.DomainException;

public record Money(long micros) implements Comparable<Money> {

    public static final Money ZERO = new Money(0);

    public Money {
        if (micros < 0) {
            throw new DomainException("money.negative", "O valor não pode ser negativo");
        }
    }

    public static Money ofCents(long cents) {
        return new Money(Math.multiplyExact(cents, 10_000L));
    }

    public Money plus(Money other) {
        return new Money(Math.addExact(micros, other.micros));
    }

    public boolean covers(Money spent) {
        return spent.micros < micros;
    }

    @Override
    public int compareTo(Money other) {
        return Long.compare(micros, other.micros);
    }
}
