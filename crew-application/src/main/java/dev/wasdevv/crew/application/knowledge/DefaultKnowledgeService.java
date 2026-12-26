package dev.wasdevv.crew.application.knowledge;

import dev.wasdevv.crew.application.NotFoundException;
import dev.wasdevv.crew.application.port.EmbeddingProvider;
import dev.wasdevv.crew.application.port.KnowledgeRepository;
import dev.wasdevv.crew.application.port.KnowledgeRepository.ChunkHit;
import dev.wasdevv.crew.application.port.KnowledgeRepository.EmbeddedChunk;
import dev.wasdevv.crew.application.port.TextExtractor;
import dev.wasdevv.crew.application.port.Transactions;
import dev.wasdevv.crew.application.port.VentureRepository;
import dev.wasdevv.crew.domain.DomainException;
import dev.wasdevv.crew.domain.deliverable.Deliverable;
import dev.wasdevv.crew.domain.knowledge.Chunk;
import dev.wasdevv.crew.domain.knowledge.DocumentOrigin;
import dev.wasdevv.crew.domain.knowledge.KnowledgeDocument;
import dev.wasdevv.crew.domain.knowledge.Passage;
import dev.wasdevv.crew.domain.knowledge.TextChunker;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public final class DefaultKnowledgeService implements KnowledgeService {

    private static final int MAX_QUERY = 1000;
    private static final int MAX_TITLE = 200;
    private static final int ATTEMPTS = 5;

    private final VentureRepository ventures;
    private final KnowledgeRepository documents;
    private final TextExtractor extractor;
    private final EmbeddingProvider embeddings;
    private final Transactions transactions;
    private final Clock clock;
    private final KnowledgeSettings settings;
    private final UploadPolicy policy;
    private final TextChunker chunker;

    public DefaultKnowledgeService(
            VentureRepository ventures,
            KnowledgeRepository documents,
            TextExtractor extractor,
            EmbeddingProvider embeddings,
            Transactions transactions,
            Clock clock,
            KnowledgeSettings settings) {
        this.ventures = ventures;
        this.documents = documents;
        this.extractor = extractor;
        this.embeddings = embeddings;
        this.transactions = transactions;
        this.clock = clock;
        this.settings = settings;
        this.policy = new UploadPolicy(settings.maxBytes());
        this.chunker = new TextChunker(settings.chunkSize(), settings.chunkOverlap());
    }

    @Override
    public KnowledgeDocument upload(UUID ventureId, UUID ownerId, String fileName, byte[] content) {
        requireOwned(ventureId, ownerId);
        String name = policy.accept(fileName, content);
        String hash = hash("upload", content);
        Optional<KnowledgeDocument> existing = documents.findByHash(ventureId, hash);
        if (existing.isPresent()) {
            return existing.get();
        }
        List<EmbeddedChunk> chunks = embed(extractor.extract(name, content).stream()
                .map(section -> new Passage(section.location(), section.text()))
                .toList());
        KnowledgeDocument document = new KnowledgeDocument(
                UUID.randomUUID(), ventureId, null, DocumentOrigin.UPLOAD, name, hash, chunks.size(), now());
        for (int attempt = 0; attempt < ATTEMPTS; attempt++) {
            if (transactions.inTransaction(() -> documents.save(document, chunks))) {
                return document;
            }
            Optional<KnowledgeDocument> winner = documents.findByHash(ventureId, hash);
            if (winner.isPresent()) {
                return winner.get();
            }
        }
        throw new DomainException("knowledge.conflict", "O documento mudou durante o envio. Tente de novo");
    }

    @Override
    public List<KnowledgeDocument> list(UUID ventureId, UUID ownerId) {
        requireOwned(ventureId, ownerId);
        return documents.list(ventureId);
    }

    @Override
    public void delete(UUID ventureId, UUID ownerId, UUID documentId) {
        requireOwned(ventureId, ownerId);
        if (!documents.delete(ventureId, documentId)) {
            throw new NotFoundException("Documento não encontrado");
        }
    }

    @Override
    public void indexDeliverable(UUID ventureId, UUID runId, String agentName, Deliverable deliverable) {
        List<Passage> passages = DeliverableText.passages(deliverable);
        String title = truncate(clean(agentName + ": " + deliverable.title()).replaceAll("\\s+", " "), MAX_TITLE);
        String hash = hash("deliverable:" + runId, (title + passages).getBytes(StandardCharsets.UTF_8));
        if (documents.findByHash(ventureId, hash).isPresent()) {
            return;
        }
        List<EmbeddedChunk> chunks = embed(passages);
        KnowledgeDocument document = new KnowledgeDocument(
                UUID.randomUUID(), ventureId, runId, DocumentOrigin.DELIVERABLE, title, hash, chunks.size(), now());
        transactions.run(() -> documents.replaceByRun(document, chunks));
    }

    @Override
    public void removeDeliverable(UUID runId) {
        documents.deleteByRun(runId);
    }

    @Override
    public List<ChunkHit> search(UUID ventureId, String query) {
        String text = truncate(clean(query == null ? "" : query), MAX_QUERY);
        if (text.isEmpty()) {
            return List.of();
        }
        return documents.search(
                ventureId, embeddings.model(), embeddings.embedQuery(text), text, settings.searchLimit());
    }

    private void requireOwned(UUID ventureId, UUID ownerId) {
        if (ventures.findOwned(ventureId, ownerId).isEmpty()) {
            throw new NotFoundException("Ideia não encontrada");
        }
    }

    private List<EmbeddedChunk> embed(List<Passage> passages) {
        List<Chunk> chunks = chunker.split(passages.stream()
                .map(passage -> new Passage(truncate(clean(passage.location()), MAX_TITLE), clean(passage.text())))
                .toList());
        if (chunks.isEmpty()) {
            throw new DomainException("knowledge.no_text", "Não há texto para indexar");
        }
        if (chunks.size() > settings.maxChunks()) {
            throw new DomainException(
                    "knowledge.too_long", "O texto é longo demais. Divida o arquivo em partes menores");
        }
        List<float[]> vectors = embeddings.embedDocuments(chunks.stream().map(Chunk::text).toList());
        if (vectors.size() != chunks.size()) {
            throw new IllegalStateException("embedding count does not match chunk count");
        }
        List<EmbeddedChunk> embedded = new ArrayList<>(chunks.size());
        for (int index = 0; index < chunks.size(); index++) {
            embedded.add(new EmbeddedChunk(chunks.get(index), embeddings.model(), vectors.get(index)));
        }
        return embedded;
    }

    private String hash(String scope, byte[] content) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update((scope + "\n" + embeddings.model() + "\n").getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest.digest(content));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private static String clean(String text) {
        return text.replaceAll("[\\p{Cntrl}&&[^\\n\\t\\r]]|\\p{Cs}", " ").strip();
    }

    private static String truncate(String text, int max) {
        if (text.length() <= max) {
            return text;
        }
        return text.substring(0, Character.isLowSurrogate(text.charAt(max)) ? max - 1 : max);
    }
}
