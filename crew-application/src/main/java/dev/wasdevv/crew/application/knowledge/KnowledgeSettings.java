package dev.wasdevv.crew.application.knowledge;

public record KnowledgeSettings(int maxBytes, int chunkSize, int chunkOverlap, int maxChunks, int searchLimit) {

    public KnowledgeSettings {
        if (maxBytes < 1 || maxChunks < 1 || searchLimit < 1) {
            throw new IllegalArgumentException("knowledge limits must be positive");
        }
    }
}
