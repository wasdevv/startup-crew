package dev.wasdevv.crew.web.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.wasdevv.crew.application.knowledge.DefaultKnowledgeService;
import dev.wasdevv.crew.application.knowledge.KnowledgeService;
import dev.wasdevv.crew.application.knowledge.KnowledgeSettings;
import dev.wasdevv.crew.application.port.EmbeddingProvider;
import dev.wasdevv.crew.application.port.KnowledgeRepository;
import dev.wasdevv.crew.application.port.TextExtractor;
import dev.wasdevv.crew.application.port.Transactions;
import dev.wasdevv.crew.application.port.VentureRepository;
import dev.wasdevv.crew.infrastructure.knowledge.DocumentTextExtractor;
import dev.wasdevv.crew.infrastructure.knowledge.HashingEmbeddingProvider;
import dev.wasdevv.crew.infrastructure.knowledge.JdbcKnowledgeRepository;
import dev.wasdevv.crew.infrastructure.knowledge.OllamaEmbeddingProvider;
import dev.wasdevv.crew.infrastructure.knowledge.SearchThresholds;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.util.unit.DataSize;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(KnowledgeConfig.KnowledgeProperties.class)
public class KnowledgeConfig {

    @Bean
    EmbeddingProvider embeddingProvider(KnowledgeProperties properties, ObjectMapper json) {
        return switch (properties.embeddings()) {
            case HASHING -> new HashingEmbeddingProvider();
            case OLLAMA -> new OllamaEmbeddingProvider(
                    HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build(),
                    json,
                    properties.ollamaUrl(),
                    properties.ollamaModel(),
                    properties.ollamaTimeout());
        };
    }

    @Bean
    KnowledgeRepository knowledgeRepository(JdbcTemplate template, KnowledgeProperties properties) {
        double minSimilarity = properties.minSimilarity() == null
                ? properties.embeddings().minSimilarity
                : properties.minSimilarity();
        return new JdbcKnowledgeRepository(
                template, new SearchThresholds(minSimilarity, properties.minTermCoverage()));
    }

    @Bean
    TextExtractor textExtractor(KnowledgeProperties properties) {
        return new DocumentTextExtractor(
                properties.maxPages(), Math.multiplyExact(properties.maxChunks(), properties.chunkSize()));
    }

    @Bean
    KnowledgeService knowledgeService(
            VentureRepository ventures,
            KnowledgeRepository documents,
            TextExtractor extractor,
            EmbeddingProvider embeddings,
            Transactions transactions,
            KnowledgeProperties properties) {
        return new DefaultKnowledgeService(
                ventures,
                documents,
                extractor,
                embeddings,
                transactions,
                Clock.systemUTC(),
                new KnowledgeSettings(
                        Math.toIntExact(properties.maxFileSize().toBytes()),
                        properties.chunkSize(),
                        properties.chunkOverlap(),
                        properties.maxChunks(),
                        properties.searchLimit()));
    }

    public enum Embeddings {
        HASHING(0.12),
        OLLAMA(0.6);

        private final double minSimilarity;

        Embeddings(double minSimilarity) {
            this.minSimilarity = minSimilarity;
        }
    }

    @ConfigurationProperties("crew.knowledge")
    public record KnowledgeProperties(
            @DefaultValue("hashing") Embeddings embeddings,
            @DefaultValue("http://127.0.0.1:11434") URI ollamaUrl,
            @DefaultValue("nomic-embed-text") String ollamaModel,
            @DefaultValue("60s") Duration ollamaTimeout,
            @DefaultValue("10MB") DataSize maxFileSize,
            @DefaultValue("300") int maxPages,
            @DefaultValue("1000") int maxChunks,
            @DefaultValue("1200") int chunkSize,
            @DefaultValue("200") int chunkOverlap,
            @DefaultValue("8") int searchLimit,
            Double minSimilarity,
            @DefaultValue("0.6") double minTermCoverage) {}
}
