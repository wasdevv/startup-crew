package dev.wasdevv.crew.web.view;

import dev.wasdevv.crew.domain.knowledge.DocumentOrigin;
import dev.wasdevv.crew.domain.knowledge.KnowledgeDocument;
import java.util.UUID;

public record DocumentView(UUID id, String name, boolean uploaded, UUID runId, int chunks, String createdAt) {

    public static DocumentView of(KnowledgeDocument document, Formats formats) {
        return new DocumentView(
                document.id(),
                document.name(),
                document.origin() == DocumentOrigin.UPLOAD,
                document.runId(),
                document.chunkCount(),
                formats.dateTime(document.createdAt()));
    }
}
