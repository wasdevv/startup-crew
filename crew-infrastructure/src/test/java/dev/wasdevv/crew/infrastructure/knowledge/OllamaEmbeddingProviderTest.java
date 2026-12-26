package dev.wasdevv.crew.infrastructure.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import dev.wasdevv.crew.domain.DomainException;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class OllamaEmbeddingProviderTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final List<JsonNode> requests = new CopyOnWriteArrayList<>();
    private volatile Function<JsonNode, String> answer = request -> vectors(request.get("input").size(), 768);
    private volatile int status = 200;
    private volatile long delayMillis;
    private HttpServer server;

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/api/embed", exchange -> {
            JsonNode request = JSON.readTree(exchange.getRequestBody());
            requests.add(request);
            try {
                Thread.sleep(delayMillis);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            byte[] body = answer.apply(request).getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void sendsDocumentsInBatchesWithTheTaskPrefix() {
        List<String> texts = IntStream.range(0, 40).mapToObj(index -> "trecho " + index).toList();

        assertThat(provider(5000).embedDocuments(texts)).hasSize(40);

        assertThat(requests).extracting(request -> request.get("input").size()).containsExactly(16, 16, 8);
        assertThat(requests.get(1).get("input").get(0).asText()).isEqualTo("search_document: trecho 16");
        assertThat(requests.getFirst().get("truncate").asBoolean(true)).isFalse();
    }

    @Test
    void usesTheQueryPrefix() {
        provider(5000).embedQuery("mercado");

        assertThat(requests.getFirst().get("input").get(0).asText()).isEqualTo("search_query: mercado");
    }

    @Test
    void refusesAnswersWithTheWrongShape() {
        answer = request -> vectors(1, 384);
        assertFails(5000, "knowledge.embeddings_invalid");
        answer = request -> vectors(2, 768);
        assertFails(5000, "knowledge.embeddings_invalid");
        answer = request -> "{}";
        assertFails(5000, "knowledge.embeddings_invalid");
        answer = request -> "<html>";
        assertFails(5000, "knowledge.embeddings_invalid");
    }

    @Test
    void reportsUnavailability() {
        status = 500;
        assertFails(5000, "knowledge.embeddings_unavailable");
        status = 200;
        delayMillis = 1000;
        assertFails(100, "knowledge.embeddings_unavailable");
        server.stop(0);
        assertFails(5000, "knowledge.embeddings_unavailable");
    }

    private void assertFails(int timeoutMillis, String code) {
        assertThatThrownBy(() -> provider(timeoutMillis).embedQuery("x"))
                .isInstanceOfSatisfying(DomainException.class, error -> assertThat(error.code()).isEqualTo(code));
    }

    private OllamaEmbeddingProvider provider(int timeoutMillis) {
        return new OllamaEmbeddingProvider(
                HttpClient.newHttpClient(),
                JSON,
                URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/"),
                "nomic-embed-text",
                Duration.ofMillis(timeoutMillis));
    }

    private static String vectors(int count, int dimensions) {
        String vector = "[" + String.join(",", Collections.nCopies(dimensions, "0.5")) + "]";
        return "{\"embeddings\":[" + String.join(",", Collections.nCopies(count, vector)) + "]}";
    }
}
