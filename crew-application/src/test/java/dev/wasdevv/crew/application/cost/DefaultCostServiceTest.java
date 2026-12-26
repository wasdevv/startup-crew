package dev.wasdevv.crew.application.cost;

import static dev.wasdevv.crew.application.Fixtures.NOW;
import static dev.wasdevv.crew.application.Fixtures.OWNER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.wasdevv.crew.application.Fixtures;
import dev.wasdevv.crew.application.InMemoryCrew;
import dev.wasdevv.crew.application.NotFoundException;
import dev.wasdevv.crew.application.crew.CrewService;
import dev.wasdevv.crew.application.crew.DefaultCrewService;
import dev.wasdevv.crew.application.port.CostLedger.Spending;
import dev.wasdevv.crew.application.port.LlmCall;
import dev.wasdevv.crew.application.port.ReportedCost;
import dev.wasdevv.crew.application.port.RunEvent;
import dev.wasdevv.crew.domain.DomainException;
import dev.wasdevv.crew.domain.cost.Money;
import dev.wasdevv.crew.domain.cost.TokenUsage;
import dev.wasdevv.crew.domain.venture.Venture;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class DefaultCostServiceTest {

    private static final UUID RUN = UUID.randomUUID();

    private final InMemoryCrew crew = new InMemoryCrew();
    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private final Venture venture = Fixtures.venture(500);
    private final CostService costs =
            new DefaultCostService(crew.ventures, crew.ledger, crew.events, crew.transactions, clock);
    private final CrewService service = new DefaultCrewService(
            Fixtures::catalog, crew.ventures, crew.runs, crew.deliverables, crew.sources, crew.events, crew.ledger,
            crew.knowledge, () -> {}, crew.transactions, clock);

    @BeforeEach
    void insertVenture() {
        crew.ventures.insert(venture);
    }

    @Test
    void onlyTheReportedValueUnlocksTheVenture() {
        long first = unknownCall();
        long second = unknownCall();
        assertCode("budget.cost_unknown", this::start);

        costs.report(venture.id(), OWNER, first, new Money(12_300));
        assertCode("budget.cost_unknown", this::start);

        costs.report(venture.id(), OWNER, second, Money.ZERO);
        assertThat(crew.ledger.ofVenture(venture.id())).isEqualTo(new Spending(new Money(12_300), false, true));
        start();
    }

    @Test
    void reportKeepsWhoWhenAndTheUnknownCall() {
        long call = unknownCall();
        costs.report(venture.id(), OWNER, call, new Money(12_300));

        assertThat(costs.uncosted(venture.id(), OWNER)).singleElement().satisfies(reported ->
                assertThat(reported.report()).contains(new ReportedCost(new Money(12_300), OWNER, NOW)));
        assertThat(crew.calls.getFirst().cost()).isEmpty();
        assertThat(crew.published).singleElement().satisfies(event -> {
            assertThat(event.type()).isEqualTo(RunEvent.Type.COST_REPORTED);
            assertThat(event.runId()).isEqualTo(RUN);
            assertThat(event.detail()).isEqualTo("US$ 0,0123");
        });
    }

    @Test
    void budgetStillAppliesAfterReporting() {
        costs.report(venture.id(), OWNER, unknownCall(), Money.ofCents(500));
        assertCode("budget.exhausted", this::start);
    }

    @Test
    void secondReportNeverOverwritesTheFirst() {
        long call = unknownCall();
        costs.report(venture.id(), OWNER, call, new Money(10));
        assertCode("cost.already_reported", () -> costs.report(venture.id(), OWNER, call, new Money(20)));
        assertThat(crew.ledger.ofVenture(venture.id()).known()).isEqualTo(new Money(10));
        assertThat(crew.published).hasSize(1);
    }

    @Test
    void acceptsTheLimitAndRejectsMore() {
        long call = unknownCall();
        assertCode("cost.too_high", () -> costs.report(
                venture.id(), OWNER, call, DefaultCostService.MAXIMUM.plus(new Money(1))));
        assertThat(crew.reports).isEmpty();
        costs.report(venture.id(), OWNER, call, DefaultCostService.MAXIMUM);
        assertThat(crew.reports).hasSize(1);
    }

    @Test
    void strangersOtherVenturesAndMeasuredCallsAreNotFound() {
        long unknown = unknownCall();
        crew.ledger.record(call(Optional.of(new Money(5))));
        Venture other = Fixtures.venture(500);
        crew.ventures.insert(other);

        assertNotFound(() -> costs.uncosted(venture.id(), UUID.randomUUID()));
        assertNotFound(() -> costs.report(venture.id(), UUID.randomUUID(), unknown, Money.ZERO));
        assertNotFound(() -> costs.report(other.id(), OWNER, unknown, Money.ZERO));
        assertNotFound(() -> costs.report(venture.id(), OWNER, unknown + 1, Money.ZERO));
        assertNotFound(() -> costs.report(venture.id(), OWNER, 999, Money.ZERO));
        assertThat(crew.reports).isEmpty();
    }

    private void start() {
        service.start(venture.id(), "scout", OWNER);
    }

    private long unknownCall() {
        crew.ledger.record(call(Optional.empty()));
        return crew.calls.size() - 1;
    }

    private LlmCall call(Optional<Money> cost) {
        return new LlmCall(venture.id(), RUN, "modelo", TokenUsage.NONE, cost, "interrupted", NOW);
    }

    private static void assertNotFound(ThrowingCallable action) {
        assertThatThrownBy(action).isInstanceOf(NotFoundException.class);
    }

    private static void assertCode(String code, ThrowingCallable action) {
        assertThatThrownBy(action)
                .isInstanceOfSatisfying(DomainException.class, e -> assertThat(e.code()).isEqualTo(code));
    }
}
