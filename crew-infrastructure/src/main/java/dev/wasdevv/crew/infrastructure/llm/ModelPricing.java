package dev.wasdevv.crew.infrastructure.llm;

import com.fasterxml.jackson.databind.json.JsonMapper;
import dev.wasdevv.crew.domain.cost.Money;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

public final class ModelPricing {

    private static final String RESOURCE = "/llm/model-pricing.json";
    private static final long MILLION = 1_000_000L;

    private final Table table;

    ModelPricing(Table table) {
        this.table = Objects.requireNonNull(table);
    }

    public static ModelPricing load() {
        try (InputStream input = ModelPricing.class.getResourceAsStream(RESOURCE)) {
            return new ModelPricing(JsonMapper.builder().build().readValue(input, Table.class));
        } catch (IOException failure) {
            throw new UncheckedIOException("Não foi possível ler a tabela de preços", failure);
        }
    }

    public String version() {
        return table.version();
    }

    Optional<Money> cost(List<Consumption> consumptions, long webSearches) {
        if (webSearches > 0 && table.webSearchMicros() == null) {
            return Optional.empty();
        }
        long scaled = 0;
        for (Consumption consumption : consumptions) {
            Rates rates = table.models().get(consumption.model());
            if (rates == null) {
                return Optional.empty();
            }
            scaled = Math.addExact(scaled, rates.scaledCost(consumption));
        }
        long searches = webSearches == 0 ? 0 : Math.multiplyExact(webSearches, table.webSearchMicros());
        return Optional.of(new Money(Math.addExact(Math.ceilDiv(scaled, MILLION), searches)));
    }

    record Consumption(
            String model, long input, long output, long cacheRead, long cacheWriteFiveMinutes, long cacheWriteOneHour) {}

    record Table(String version, String currency, Long webSearchMicros, Map<String, Rates> models) {

        Table {
            models = Map.copyOf(models);
        }
    }

    record Rates(Long inputMicrosPerMillion, Long outputMicrosPerMillion, Long cacheReadMicrosPerMillion) {

        Rates {
            Objects.requireNonNull(inputMicrosPerMillion, "inputMicrosPerMillion");
            Objects.requireNonNull(outputMicrosPerMillion, "outputMicrosPerMillion");
            Objects.requireNonNull(cacheReadMicrosPerMillion, "cacheReadMicrosPerMillion");
        }

        private long scaledCost(Consumption consumption) {
            long input = Math.multiplyExact(consumption.input(), inputMicrosPerMillion);
            long output = Math.multiplyExact(consumption.output(), outputMicrosPerMillion);
            long read = Math.multiplyExact(consumption.cacheRead(), cacheReadMicrosPerMillion);
            long fiveMinutes =
                    Math.multiplyExact(consumption.cacheWriteFiveMinutes(), Math.ceilDiv(inputMicrosPerMillion * 5, 4L));
            long oneHour = Math.multiplyExact(consumption.cacheWriteOneHour(), inputMicrosPerMillion * 2);
            return Math.addExact(
                    Math.addExact(input, output), Math.addExact(read, Math.addExact(fiveMinutes, oneHour)));
        }
    }
}
