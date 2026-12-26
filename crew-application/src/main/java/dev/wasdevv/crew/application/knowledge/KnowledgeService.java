package dev.wasdevv.crew.application.knowledge;

import dev.wasdevv.crew.application.port.KnowledgeRepository.ChunkHit;
import dev.wasdevv.crew.domain.deliverable.Deliverable;
import dev.wasdevv.crew.domain.knowledge.KnowledgeDocument;
import java.util.List;
import java.util.UUID;

public interface KnowledgeService {

    KnowledgeDocument upload(UUID ventureId, UUID ownerId, String fileName, byte[] content);

    List<KnowledgeDocument> list(UUID ventureId, UUID ownerId);

    void delete(UUID ventureId, UUID ownerId, UUID documentId);

    void indexDeliverable(UUID ventureId, UUID runId, String agentName, Deliverable deliverable);

    void removeDeliverable(UUID runId);

    List<ChunkHit> search(UUID ventureId, String query);
}
