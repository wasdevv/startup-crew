package dev.wasdevv.crew.infrastructure.knowledge;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.wasdevv.crew.application.port.EmbeddingProvider;
import dev.wasdevv.crew.domain.DomainException;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class OllamaEmbeddingProvider implements EmbeddingProvider {

    private static final Logger LOG = LoggerFactory.getLogger(OllamaEmbeddingProvider.class);
    private static final int BATCH = 16;

    private final HttpClient http;
    private final ObjectMapper json;
    private final URI endpoint;
    private final String model;
    private final Duration timeout;

    public OllamaEmbeddingProvider(HttpClient http, ObjectMapper json, URI baseUrl, String model, Duration timeout) {
        this.http = http;
        this.json = json;
        this.endpoint = URI.create(baseUrl.toString().replaceAll("/+$", "") + "/api/embed");
        this.model = model;
        this.timeout = timeout;
    }

    @Override
    public String model() {
        return "ollama:" + model;
    }

    @Override
    public List<float[]> embedDocuments(List<String> texts) {
        List<float[]> vectors = new ArrayList<>(texts.size());
        for (int from = 0; from < texts.size(); from += BATCH) {
            vectors.addAll(request("search_document: ", texts.subList(from, Math.min(texts.size(), from + BATCH))));
        }
        return vectors;
    }

    @Override
    public float[] embedQuery(String text) {
        return request("search_query: ", List.of(text)).getFirst();
    }

    private List<float[]> request(String prefix, List<String> texts) {
        List<String> input = texts.stream().map(prefix::concat).toList();
        try {
            byte[] body = json.writeValueAsBytes(Map.of("model", model, "input", input, "truncate", false));
            HttpResponse<byte[]> response = http.send(
                    HttpRequest.newBuilder(endpoint)
                            .timeout(timeout)
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofByteArray(body))
                            .build(),
                    HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() != 200) {
                LOG.warn("Ollama respondeu {} para o modelo {}", response.statusCode(), model);
                throw unavailable();
            }
            return vectors(json.readTree(response.body()).path("embeddings"), texts.size());
        } catch (JsonProcessingException malformed) {
            throw invalid("JSON malformado");
        } catch (IOException failure) {
            LOG.warn("Ollama inacessível em {}: {}", endpoint, failure.toString());
            throw unavailable();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw unavailable();
        }
    }

    private static List<float[]> vectors(JsonNode embeddings, int expected) {
        if (embeddings.size() != expected) {
            throw invalid("quantidade de vetores " + embeddings.size() + ", esperado " + expected);
        }
        List<float[]> vectors = new ArrayList<>(expected);
        for (JsonNode embedding : embeddings) {
            if (embedding.size() != DIMENSIONS) {
                throw invalid("dimensão " + embedding.size() + ", esperado " + DIMENSIONS);
            }
            float[] vector = new float[DIMENSIONS];
            for (int index = 0; index < DIMENSIONS; index++) {
                JsonNode value = embedding.get(index);
                vector[index] = value.isNumber() ? value.floatValue() : Float.NaN;
                if (!Float.isFinite(vector[index])) {
                    throw invalid("valor não numérico");
                }
            }
            vectors.add(vector);
        }
        return vectors;
    }

    private static DomainException unavailable() {
        return new DomainException(
                "knowledge.embeddings_unavailable", "O modelo de busca não respondeu. Tente de novo em instantes");
    }

    private static DomainException invalid(String detail) {
        return new DomainException(
                "knowledge.embeddings_invalid", "O modelo de busca devolveu uma resposta inválida: " + detail);
    }
}
