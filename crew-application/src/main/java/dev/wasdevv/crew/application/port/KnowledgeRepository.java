package dev.wasdevv.crew.application.port;

import dev.wasdevv.crew.domain.knowledge.Chunk;
import dev.wasdevv.crew.domain.knowledge.KnowledgeDocument;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface KnowledgeRepository {

    boolean save(KnowledgeDocument document, List<EmbeddedChunk> chunks);

    void replaceByRun(KnowledgeDocument document, List<EmbeddedChunk> chunks);

    Optional<KnowledgeDocument> findByHash(UUID ventureId, String contentHash);

    List<KnowledgeDocument> list(UUID ventureId);

    boolean delete(UUID ventureId, UUID documentId);

    void deleteByRun(UUID runId);

    List<ChunkHit> search(UUID ventureId, String embeddingModel, float[] query, String text, int limit);

    record EmbeddedChunk(Chunk chunk, String embeddingModel, float[] embedding) {}

    record ChunkHit(KnowledgeDocument document, Chunk chunk, double similarity) {}
}
