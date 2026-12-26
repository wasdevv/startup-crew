package dev.wasdevv.crew.application.venture;

import static dev.wasdevv.crew.application.Fixtures.NOW;
import static dev.wasdevv.crew.application.Fixtures.OWNER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.wasdevv.crew.application.InMemoryCrew;
import dev.wasdevv.crew.application.NotFoundException;
import dev.wasdevv.crew.application.venture.VentureService.NewVenture;
import dev.wasdevv.crew.domain.DomainException;
import dev.wasdevv.crew.domain.cost.Money;
import dev.wasdevv.crew.domain.venture.Venture;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class DefaultVentureServiceTest {

    private final InMemoryCrew crew = new InMemoryCrew();
    private final VentureService service =
            new DefaultVentureService(crew.ventures, crew.transactions, Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void createsAndReconfiguresOnlyForTheOwner() {
        Venture created = create(500);
        assertThat(service.get(created.id(), OWNER)).isEqualTo(created);
        assertThat(created.createdAt()).isEqualTo(NOW);

        Venture changed = service.reconfigure(created.id(), OWNER, 900, "Fale simples");
        assertThat(changed.budget()).isEqualTo(Money.ofCents(900));
        assertThat(service.get(created.id(), OWNER).extraInstructions()).isEqualTo("Fale simples");

        UUID stranger = UUID.randomUUID();
        assertThatThrownBy(() -> service.get(created.id(), stranger)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> service.reconfigure(created.id(), stranger, 900, ""))
                .isInstanceOf(NotFoundException.class);
    }

    @ParameterizedTest
    @ValueSource(longs = {Long.MIN_VALUE, -1, 0, DefaultVentureService.MAXIMUM_BUDGET_CENTS + 1, Long.MAX_VALUE})
    void rejectsBudgetOutsideTheLimits(long cents) {
        assertThatThrownBy(() -> create(cents))
                .isInstanceOfSatisfying(DomainException.class, e -> assertThat(e.code()).isEqualTo("budget.invalid"));
        assertThat(crew.venturesById).isEmpty();
    }

    @Test
    void acceptsBudgetAtTheLimits() {
        assertThat(create(1).budget()).isEqualTo(Money.ofCents(1));
        assertThat(create(DefaultVentureService.MAXIMUM_BUDGET_CENTS).budget().micros()).isEqualTo(10_000_000_000L);
    }

    @Test
    void listsWithBoundedPages() {
        service.list(OWNER, -3);
        assertThat(crew.overviewPage).isZero();
        service.list(OWNER, 2);
        assertThat(crew.overviewPage).isEqualTo(2);
        assertThat(crew.overviewSize).isEqualTo(DefaultVentureService.PAGE_SIZE);
    }

    private Venture create(long cents) {
        return service.create(new NewVenture(OWNER, "Loja", "Vender ração", null, cents, null));
    }
}
