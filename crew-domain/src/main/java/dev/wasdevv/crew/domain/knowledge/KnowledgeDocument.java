package dev.wasdevv.crew.domain.knowledge;

import java.time.Instant;
import java.util.UUID;

public record KnowledgeDocument(
        UUID id,
        UUID ventureId,
        UUID runId,
        DocumentOrigin origin,
        String name,
        String contentHash,
        int chunkCount,
        Instant createdAt) {}
