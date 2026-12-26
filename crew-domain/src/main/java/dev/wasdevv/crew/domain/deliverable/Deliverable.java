package dev.wasdevv.crew.domain.deliverable;

import java.util.List;

public record Deliverable(
        String title,
        String summary,
        Decision decision,
        List<Section> sections,
        List<Metric> metrics,
        List<Claim> claims,
        List<String> openQuestions) {

    public Deliverable {
        sections = List.copyOf(sections);
        metrics = List.copyOf(metrics);
        claims = List.copyOf(claims);
        openQuestions = List.copyOf(openQuestions);
    }

    public long unsupportedClaims() {
        return claims.stream().filter(claim -> !claim.isSupported()).count();
    }

    public Deliverable withClaims(List<Claim> verified) {
        return new Deliverable(title, summary, decision, sections, metrics, verified, openQuestions);
    }
}
