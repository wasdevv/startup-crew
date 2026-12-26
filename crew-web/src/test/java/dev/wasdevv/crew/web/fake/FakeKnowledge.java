package dev.wasdevv.crew.web.fake;

import dev.wasdevv.crew.application.knowledge.KnowledgeService;
import dev.wasdevv.crew.application.port.KnowledgeRepository.ChunkHit;
import dev.wasdevv.crew.domain.DomainException;
import dev.wasdevv.crew.domain.deliverable.Deliverable;
import dev.wasdevv.crew.domain.knowledge.DocumentOrigin;
import dev.wasdevv.crew.domain.knowledge.KnowledgeDocument;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

public final class FakeKnowledge implements KnowledgeService {

    private final FakeVentures ventures;
    private final List<KnowledgeDocument> documents = new CopyOnWriteArrayList<>();

    public FakeKnowledge(FakeVentures ventures) {
        this.ventures = ventures;
    }

    @Override
    public KnowledgeDocument upload(UUID ventureId, UUID ownerId, String fileName, byte[] content) {
        ventures.get(ventureId, ownerId);
        if (fileName.endsWith(".exe")) {
            throw new DomainException("knowledge.unsupported", "Envie PDF, texto ou Markdown");
        }
        return add(ventureId, null, DocumentOrigin.UPLOAD, fileName);
    }

    public KnowledgeDocument add(UUID ventureId, UUID runId, DocumentOrigin origin, String name) {
        KnowledgeDocument document = new KnowledgeDocument(
                UUID.randomUUID(), ventureId, runId, origin, name, UUID.randomUUID().toString(), 14, Instant.now());
        documents.add(document);
        return document;
    }

    @Override
    public List<KnowledgeDocument> list(UUID ventureId, UUID ownerId) {
        ventures.get(ventureId, ownerId);
        return documents.stream().filter(document -> document.ventureId().equals(ventureId)).toList();
    }

    @Override
    public void delete(UUID ventureId, UUID ownerId, UUID documentId) {
        ventures.get(ventureId, ownerId);
        documents.removeIf(document -> document.ventureId().equals(ventureId) && document.id().equals(documentId));
    }

    @Override
    public void indexDeliverable(UUID ventureId, UUID runId, String agentName, Deliverable deliverable) {
        throw new UnsupportedOperationException();
    }

    @Override
    public void removeDeliverable(UUID runId) {
        throw new UnsupportedOperationException();
    }

    @Override
    public List<ChunkHit> search(UUID ventureId, String query) {
        throw new UnsupportedOperationException();
    }
}
