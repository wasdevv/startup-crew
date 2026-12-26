package dev.wasdevv.crew.web.view;

import dev.wasdevv.crew.application.crew.CrewService.RunDetail;
import dev.wasdevv.crew.application.port.RunEvent;
import dev.wasdevv.crew.application.port.RunSummary;
import dev.wasdevv.crew.domain.deliverable.Citation;
import dev.wasdevv.crew.domain.deliverable.CitationStatus;
import dev.wasdevv.crew.domain.deliverable.Claim;
import dev.wasdevv.crew.domain.deliverable.ClaimKind;
import dev.wasdevv.crew.domain.deliverable.Deliverable;
import dev.wasdevv.crew.domain.deliverable.Metric;
import dev.wasdevv.crew.domain.run.AgentRun;
import dev.wasdevv.crew.domain.run.RunStatus;
import dev.wasdevv.crew.domain.source.Source;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

public record RunView(
        VentureView venture,
        String agentId,
        String agentName,
        String mission,
        UUID id,
        int revision,
        String state,
        boolean outdated,
        String cost,
        String duration,
        String promptVersion,
        String feedback,
        String stopReason,
        String failureDetail,
        DeliverableView deliverable,
        List<SourceView> sources,
        List<EventView> events,
        int hiddenEvents,
        List<RevisionView> history,
        boolean canApprove,
        boolean canRequestChanges,
        boolean canCancel) {

    private static final int MAX_EVENTS = 100;

    public static RunView of(RunDetail detail, Formats formats) {
        AgentRun run = detail.summary().run();
        List<RunEvent> newest = detail.events().stream()
                .sorted(Comparator.comparingLong(RunEvent::sequence).reversed())
                .toList();
        Set<String> references = detail.sources().stream().map(Source::ref).collect(Collectors.toSet());
        Map<String, List<Citation>> cited = detail.deliverable().stream()
                .flatMap(deliverable -> deliverable.claims().stream())
                .flatMap(claim -> claim.citations().stream())
                .collect(Collectors.groupingBy(citation -> String.valueOf(citation.sourceRef())));
        return new RunView(
                VentureView.of(detail.venture()),
                detail.agent().id(),
                detail.agent().name(),
                detail.agent().mission(),
                run.id(),
                run.revision(),
                States.of(run.status()),
                detail.outdated(),
                formats.cost(
                        detail.summary().cost(),
                        detail.summary().costPartial(),
                        detail.summary().costIncludesReported()),
                formats.duration(run.startedAt(), run.finishedAt()),
                version(run.promptVersion()),
                run.feedback(),
                run.stopReason() == null ? null : run.stopReason().name(),
                run.failureDetail(),
                detail.deliverable()
                        .map(deliverable -> DeliverableView.of(deliverable, references))
                        .orElse(null),
                detail.sources().stream()
                        .map(source -> SourceView.of(source, cited.getOrDefault(source.ref(), List.of())))
                        .toList(),
                newest.stream().limit(MAX_EVENTS).map(event -> EventView.of(event, formats)).toList(),
                Math.max(0, newest.size() - MAX_EVENTS),
                detail.history().stream()
                        .sorted(Comparator.comparingInt((RunSummary past) -> past.run().revision()).reversed())
                        .map(past -> RevisionView.of(past, run.id(), formats))
                        .toList(),
                run.status() == RunStatus.AWAITING_REVIEW,
                run.status() == RunStatus.AWAITING_REVIEW || run.status() == RunStatus.APPROVED,
                run.status() == RunStatus.QUEUED);
    }

    public boolean working() {
        return state.equals("queued") || state.equals("running");
    }

    static String version(String promptVersion) {
        return promptVersion == null ? "" : promptVersion.substring(promptVersion.indexOf('/') + 1);
    }

    public record DeliverableView(
            String title,
            String summary,
            String decision,
            List<SectionView> sections,
            List<Metric> metrics,
            List<ClaimView> claims,
            long facts,
            long unsupported,
            List<String> openQuestions) {

        static DeliverableView of(Deliverable deliverable, Set<String> references) {
            SafeMarkdown markdown = new SafeMarkdown(references);
            return new DeliverableView(
                    deliverable.title(),
                    markdown.toHtml(deliverable.summary()),
                    deliverable.decision() == null ? null : deliverable.decision().name(),
                    deliverable.sections().stream()
                            .map(section -> new SectionView(section.heading(), markdown.toHtml(section.body())))
                            .toList(),
                    deliverable.metrics(),
                    deliverable.claims().stream().map(claim -> ClaimView.of(claim, references)).toList(),
                    deliverable.claims().stream().filter(claim -> claim.kind() == ClaimKind.FACT).count(),
                    deliverable.unsupportedClaims(),
                    deliverable.openQuestions());
        }
    }

    public record SectionView(String heading, String html) {}

    public record ClaimView(String text, String seal, List<CitationView> citations) {

        static ClaimView of(Claim claim, Set<String> references) {
            return new ClaimView(
                    claim.text(),
                    seal(claim),
                    claim.citations().stream()
                            .map(citation -> new CitationView(
                                    citation.sourceRef(),
                                    citation.quote(),
                                    citation.status().name(),
                                    references.contains(citation.sourceRef())))
                            .toList());
        }

        private static String seal(Claim claim) {
            if (claim.kind() == ClaimKind.ASSUMPTION) {
                return "assumption";
            }
            if (claim.kind() == ClaimKind.UNKNOWN) {
                return "unknown";
            }
            if (claim.isSupported()) {
                return "verified";
            }
            Set<CitationStatus> found = claim.citations().stream().map(Citation::status).collect(Collectors.toSet());
            if (found.contains(CitationStatus.QUOTE_NOT_FOUND)) {
                return "quote-not-found";
            }
            if (found.contains(CitationStatus.SOURCE_WITHOUT_TEXT)) {
                return "source-without-text";
            }
            if (found.contains(CitationStatus.SOURCE_NOT_FOUND)) {
                return "source-not-found";
            }
            return found.isEmpty() ? "uncited" : "unchecked";
        }
    }

    public record CitationView(String ref, String quote, String status, boolean known) {}

    public record EventView(String type, String detail, String at) {

        static EventView of(RunEvent event, Formats formats) {
            return new EventView(event.type().name(), event.detail(), formats.time(event.at()));
        }
    }

    public record RevisionView(
            UUID id, int revision, String state, String feedback, String cost, String at, boolean current) {

        static RevisionView of(RunSummary past, UUID current, Formats formats) {
            AgentRun run = past.run();
            return new RevisionView(
                    run.id(),
                    run.revision(),
                    States.of(run.status()),
                    run.feedback(),
                    formats.cost(past.cost(), past.costPartial(), past.costIncludesReported()),
                    formats.dateTime(run.createdAt()),
                    run.id().equals(current));
        }
    }
}
