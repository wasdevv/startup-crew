package dev.wasdevv.crew.infrastructure.llm;

import static org.assertj.core.api.Assertions.assertThat;

import dev.wasdevv.crew.domain.cost.Money;
import dev.wasdevv.crew.infrastructure.llm.ModelPricing.Consumption;
import dev.wasdevv.crew.infrastructure.llm.ModelPricing.Rates;
import dev.wasdevv.crew.infrastructure.llm.ModelPricing.Table;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ModelPricingTest {

    private static final long MILLION = 1_000_000;

    private final ModelPricing pricing = ModelPricing.load();

    @Test
    void appliesTheOfficialRates() {
        assertThat(pricing.cost(List.of(allRates("claude-opus-5-6")), 0))
                .contains(new Money(4_000_000 + 20_000_000 + 200_000 + 5_000_000 + 8_000_000));
        assertThat(pricing.cost(List.of(allRates("claude-sonnet-5-6")), 0))
                .contains(new Money(2_000_000 + 10_000_000 + 100_000 + 2_500_000 + 4_000_000));
    }

    @Test
    void roundsFractionsUp() {
        assertThat(pricing.cost(List.of(new Consumption("claude-opus-5-6", 0, 0, 1, 0, 0)), 0)).contains(new Money(1));
    }

    @Test
    void neverTurnsAnUnknownPriceIntoZero() {
        Consumption known = new Consumption("claude-opus-5-6", 1, 1, 0, 0, 0);
        assertThat(pricing.cost(List.of(known, allRates("outro-modelo")), 0)).isEmpty();

        ModelPricing withoutSearchPrice = new ModelPricing(
                new Table("teste", "USD", null, Map.of("claude-opus-5-6", new Rates(1L, 1L, 1L))));
        assertThat(withoutSearchPrice.cost(List.of(known), 1)).isEmpty();
        assertThat(withoutSearchPrice.cost(List.of(known), 0)).isPresent();
    }

    private static Consumption allRates(String model) {
        return new Consumption(model, MILLION, MILLION, MILLION, MILLION, MILLION);
    }
}
