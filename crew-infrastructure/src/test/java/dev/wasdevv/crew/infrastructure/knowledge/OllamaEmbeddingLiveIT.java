package dev.wasdevv.crew.infrastructure.knowledge;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

@EnabledIfEnvironmentVariable(named = "CREW_OLLAMA_URL", matches = ".+")
class OllamaEmbeddingLiveIT {

    @Test
    void separatesRelevantFromUnrelatedText() {
        OllamaEmbeddingProvider embeddings = new OllamaEmbeddingProvider(
                HttpClient.newHttpClient(),
                new ObjectMapper(),
                URI.create(System.getenv("CREW_OLLAMA_URL")),
                "nomic-embed-text",
                Duration.ofSeconds(60));

        List<float[]> texts = embeddings.embedDocuments(List.of(
                "O mercado de padarias artesanais no Brasil cresceu 11% em 2024, segundo a associação do setor.",
                "A política de férias prevê trinta dias corridos, com aviso prévio de dois meses ao gestor."));
        float[] related = embeddings.embedQuery("qual o tamanho do mercado de padarias");
        float[] unrelated = embeddings.embedQuery("configurar servidor kubernetes");

        assertThat(cosine(related, texts.get(0))).isGreaterThan(0.6);
        assertThat(cosine(unrelated, texts.get(0))).isLessThan(0.6);
        assertThat(cosine(unrelated, texts.get(1))).isLessThan(0.6);
    }

    private static double cosine(float[] left, float[] right) {
        double dot = 0;
        double leftNorm = 0;
        double rightNorm = 0;
        for (int index = 0; index < left.length; index++) {
            dot += left[index] * right[index];
            leftNorm += left[index] * left[index];
            rightNorm += right[index] * right[index];
        }
        return dot / Math.sqrt(leftNorm * rightNorm);
    }
}
