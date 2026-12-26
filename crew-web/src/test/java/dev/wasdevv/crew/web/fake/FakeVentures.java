package dev.wasdevv.crew.web.fake;

import dev.wasdevv.crew.application.NotFoundException;
import dev.wasdevv.crew.application.port.Page;
import dev.wasdevv.crew.application.port.VentureOverview;
import dev.wasdevv.crew.application.venture.VentureService;
import dev.wasdevv.crew.domain.cost.Money;
import dev.wasdevv.crew.domain.venture.Venture;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class FakeVentures implements VentureService {

    public static final int PAGE_SIZE = 10;

    private final List<Venture> stored = new ArrayList<>();
    private final List<VentureOverview> overviews = new ArrayList<>();

    @Override
    public synchronized Venture create(NewVenture command) {
        Venture venture = new Venture(
                UUID.randomUUID(), command.ownerId(), command.name(), command.pitch(), command.market(),
                Money.ofCents(command.budgetCents()), command.extraInstructions(), Instant.now());
        add(new VentureOverview(venture, 0, 0, Money.ZERO, false, false));
        return venture;
    }

    @Override
    public synchronized Venture get(UUID ventureId, UUID ownerId) {
        return stored.stream()
                .filter(venture -> venture.id().equals(ventureId) && venture.ownerId().equals(ownerId))
                .findFirst()
                .orElseThrow(() -> new NotFoundException("Venture não encontrada"));
    }

    @Override
    public synchronized Page<VentureOverview> list(UUID ownerId, int page) {
        List<VentureOverview> mine =
                overviews.stream().filter(overview -> overview.venture().ownerId().equals(ownerId)).toList();
        return new Page<>(
                mine.stream().skip((long) page * PAGE_SIZE).limit(PAGE_SIZE).toList(), page, PAGE_SIZE, mine.size());
    }

    @Override
    public synchronized Venture reconfigure(UUID ventureId, UUID ownerId, long budgetCents, String extraInstructions) {
        Venture changed = get(ventureId, ownerId).reconfigure(Money.ofCents(budgetCents), extraInstructions);
        stored.replaceAll(venture -> venture.id().equals(ventureId) ? changed : venture);
        return changed;
    }

    public synchronized Venture add(VentureOverview overview) {
        stored.add(overview.venture());
        overviews.add(overview);
        return overview.venture();
    }

    public synchronized Venture add(UUID ownerId, String name) {
        return add(new VentureOverview(
                new Venture(
                        UUID.randomUUID(), ownerId, name, "Descrição de " + name, "Brasil", Money.ofCents(500), "",
                        Instant.parse("2026-12-01T12:00:00Z")),
                1, 0, new Money(1_230_000), false, false));
    }

    public synchronized void clear() {
        stored.clear();
        overviews.clear();
    }

    public synchronized List<Venture> all() {
        return List.copyOf(stored);
    }
}
