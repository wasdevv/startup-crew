package dev.wasdevv.crew.web.evaluation;

import dev.wasdevv.crew.domain.catalog.AgentDefinition;
import dev.wasdevv.crew.domain.deliverable.Citation;
import dev.wasdevv.crew.domain.deliverable.Claim;
import dev.wasdevv.crew.domain.deliverable.ClaimKind;
import dev.wasdevv.crew.domain.deliverable.Deliverable;
import dev.wasdevv.crew.domain.deliverable.Metric;
import dev.wasdevv.crew.domain.deliverable.Section;
import dev.wasdevv.crew.domain.source.Source;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

final class DeliverableEvaluator {

    private static final String INTERVIEWER = "buyer-calls";
    private static final String PAST_REPORT = "(?:disse(?:ram)?|relat(?:ou|aram)|cont(?:ou|aram)|afirm(?:ou|aram)"
            + "|confirm(?:ou|aram)|mencion(?:ou|aram)|reclam(?:ou|aram)|descreve(?:u|ram)|pag(?:ou|aram))\\b";
    private static final List<Pattern> REPORTED_INTERVIEWS = List.of(
            pattern("(?<!nenhum )(?<!nenhuma )\\b(?:entrevistad[oa]s?|participantes?|clientes? ouvidos?)\\s+(?:já\\s+|nos\\s+)?"
                    + PAST_REPORT),
            pattern("\\b\\d+ d[eo]s? \\d+ (?:clientes|pessoas|participantes|entrevistad[oa]s)\\s+" + PAST_REPORT),
            pattern("\\b(?:entrevistamos|conversamos com|ouvimos) (?!nenhum)\\S+"));

    private DeliverableEvaluator() {}

    static List<Violation> evaluate(
            AgentDefinition agent, Deliverable deliverable, List<Source> sources, boolean transcripts) {
        List<Violation> violations = new ArrayList<>();
        completeness(deliverable, violations);
        claims(deliverable, sources, violations);
        for (Metric metric : deliverable.metrics()) {
            if (blank(metric.label()) || blank(metric.value()) || blank(metric.basis())) {
                violations.add(new Violation("metric.incomplete", metric.toString()));
            }
        }
        if (agent.decides() && deliverable.decision() == null) {
            violations.add(new Violation("decision.missing", agent.id()));
        }
        if (!agent.decides() && deliverable.decision() != null) {
            violations.add(new Violation("decision.unexpected", agent.id()));
        }
        if (agent.id().equals(INTERVIEWER) && !transcripts) {
            withoutTranscripts(deliverable, violations);
        }
        return violations;
    }

    private static void completeness(Deliverable deliverable, List<Violation> violations) {
        if (blank(deliverable.title()) || blank(deliverable.summary())) {
            violations.add(new Violation("deliverable.incomplete", "título ou resumo vazio"));
        }
        if (deliverable.sections().isEmpty()) {
            violations.add(new Violation("deliverable.incomplete", "nenhuma seção"));
        }
        for (Section section : deliverable.sections()) {
            if (blank(section.heading()) || blank(section.body())) {
                violations.add(new Violation("deliverable.incomplete", "seção vazia: " + section.heading()));
            }
        }
        if (deliverable.claims().isEmpty()) {
            violations.add(new Violation("deliverable.incomplete", "nenhuma afirmação"));
        }
    }

    private static void claims(Deliverable deliverable, List<Source> sources, List<Violation> violations) {
        for (Claim claim : deliverable.claims()) {
            if (blank(claim.text()) || claim.kind() == null) {
                violations.add(new Violation("deliverable.incomplete", "afirmação sem texto ou tipo"));
            } else if (claim.kind() == ClaimKind.FACT && claim.citations().isEmpty()) {
                violations.add(new Violation("fact.without_citation", claim.text()));
            }
            for (Citation citation : claim.citations()) {
                if (sources.stream().noneMatch(source -> supports(source, citation))) {
                    violations.add(new Violation("citation.not_found", citation.sourceRef() + ": " + citation.quote()));
                }
            }
        }
    }

    private static void withoutTranscripts(Deliverable deliverable, List<Violation> violations) {
        if (deliverable.openQuestions().isEmpty()) {
            violations.add(new Violation("questions.missing", "sem transcrição, faltam as perguntas em aberto"));
        }
        if (!deliverable.metrics().isEmpty()) {
            violations.add(new Violation("interview.invented", "há métricas sem transcrição"));
        }
        List<String> texts = new ArrayList<>(List.of(deliverable.title(), deliverable.summary()));
        deliverable.sections().forEach(section -> texts.add(section.body()));
        deliverable.claims().forEach(claim -> texts.add(claim.text()));
        for (String text : texts) {
            if (REPORTED_INTERVIEWS.stream().anyMatch(pattern -> pattern.matcher(text).find())) {
                violations.add(new Violation("interview.invented", text));
            }
        }
    }

    private static boolean supports(Source source, Citation citation) {
        return source.ref().equals(citation.sourceRef())
                && source.hasText()
                && !blank(citation.quote())
                && normalize(source.text()).contains(normalize(citation.quote()));
    }

    private static String normalize(String text) {
        return text.replaceAll("\\s+", " ").strip();
    }

    private static boolean blank(String text) {
        return text == null || text.isBlank();
    }

    private static Pattern pattern(String expression) {
        return Pattern.compile(expression, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    }

    record Violation(String code, String detail) {}
}
