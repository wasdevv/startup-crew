package dev.wasdevv.crew.web.view;

import dev.wasdevv.crew.domain.venture.Venture;
import java.util.UUID;

public record VentureView(UUID id, String name, String pitch, String market) {

    public static VentureView of(Venture venture) {
        return new VentureView(venture.id(), venture.name(), venture.pitch(), venture.market());
    }
}
