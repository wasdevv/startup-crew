package dev.wasdevv.crew.domain.venture;

import dev.wasdevv.crew.domain.DomainException;
import dev.wasdevv.crew.domain.cost.Money;
import java.time.Instant;
import java.util.UUID;

public record Venture(
        UUID id,
        UUID ownerId,
        String name,
        String pitch,
        String market,
        Money budget,
        String extraInstructions,
        Instant createdAt) {

    public Venture {
        name = required(name, "name", 120);
        pitch = required(pitch, "pitch", 4000);
        market = optional(market, 200);
        extraInstructions = optional(extraInstructions, 2000);
        if (budget.micros() == 0) {
            throw new DomainException("venture.budget_required", "Defina um teto de gasto maior que zero");
        }
    }

    public Venture reconfigure(Money newBudget, String newExtraInstructions) {
        return new Venture(id, ownerId, name, pitch, market, newBudget, newExtraInstructions, createdAt);
    }

    private static String required(String value, String field, int max) {
        String text = optional(value, max);
        if (text.isEmpty()) {
            throw new DomainException("venture." + field + "_required", "Campo obrigatório: " + field);
        }
        return text;
    }

    private static String optional(String value, int max) {
        String text = value == null ? "" : value.strip();
        if (text.length() > max) {
            throw new DomainException("venture.too_long", "O texto passa de " + max + " caracteres");
        }
        return text;
    }
}
