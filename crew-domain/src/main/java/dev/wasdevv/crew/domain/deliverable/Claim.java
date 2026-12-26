package dev.wasdevv.crew.domain.deliverable;

import java.util.List;

public record Claim(String text, ClaimKind kind, List<Citation> citations) {

    public Claim {
        citations = List.copyOf(citations);
    }

    public boolean isSupported() {
        return kind != ClaimKind.FACT
                || citations.stream().anyMatch(citation -> citation.status() == CitationStatus.VERIFIED);
    }
}
