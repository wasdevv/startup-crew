package dev.wasdevv.crew.infrastructure.knowledge;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class HashingEmbeddingProviderTest {

    private final HashingEmbeddingProvider embeddings = new HashingEmbeddingProvider();

    @Test
    void isDeterministicAndNormalized() {
        float[] vector = embeddings.embedQuery("mercado de padarias");

        assertThat(vector).hasSize(768).isEqualTo(new HashingEmbeddingProvider().embedQuery("mercado de padarias"));
        assertThat(dot(vector, vector)).isBetween(0.999, 1.001);
    }

    @Test
    void ignoresAccentsCaseAndPlural() {
        assertThat(embeddings.embedQuery("Precificações")).isEqualTo(embeddings.embedQuery("precificacao"));
    }

    @Test
    void ranksSharedWordsAboveUnrelatedText() {
        float[] query = embeddings.embedQuery("mercado de padarias");
        List<float[]> texts = embeddings.embedDocuments(List.of("O mercado das padarias cresce", "Férias do gestor"));

        assertThat(dot(query, texts.get(0))).isGreaterThan(0.5);
        assertThat(dot(query, texts.get(1))).isLessThan(0.12);
    }

    private static double dot(float[] left, float[] right) {
        double sum = 0;
        for (int index = 0; index < left.length; index++) {
            sum += left[index] * right[index];
        }
        return sum;
    }
}
