package dev.wasdevv.crew.infrastructure.knowledge;

public record SearchThresholds(double minSimilarity, double minTermCoverage) {

    public SearchThresholds {
        if (!(minSimilarity > 0 && minSimilarity <= 1 && minTermCoverage > 0 && minTermCoverage <= 1)) {
            throw new IllegalArgumentException("search thresholds must be in (0, 1]");
        }
    }
}
