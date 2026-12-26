package dev.wasdevv.crew.application.venture;

import dev.wasdevv.crew.application.port.Page;
import dev.wasdevv.crew.application.port.VentureOverview;
import dev.wasdevv.crew.domain.venture.Venture;
import java.util.UUID;

public interface VentureService {

    Venture create(NewVenture command);

    Venture get(UUID ventureId, UUID ownerId);

    Page<VentureOverview> list(UUID ownerId, int page);

    Venture reconfigure(UUID ventureId, UUID ownerId, long budgetCents, String extraInstructions);

    record NewVenture(
            UUID ownerId, String name, String pitch, String market, long budgetCents, String extraInstructions) {}
}
