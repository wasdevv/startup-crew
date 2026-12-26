package dev.wasdevv.crew.application.knowledge;

import dev.wasdevv.crew.domain.deliverable.Claim;
import dev.wasdevv.crew.domain.deliverable.Decision;
import dev.wasdevv.crew.domain.deliverable.Deliverable;
import dev.wasdevv.crew.domain.deliverable.Metric;
import dev.wasdevv.crew.domain.deliverable.Section;
import dev.wasdevv.crew.domain.knowledge.Passage;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

final class DeliverableText {

    private DeliverableText() {}

    static List<Passage> passages(Deliverable deliverable) {
        List<Passage> passages = new ArrayList<>();
        add(passages, "Resumo", summary(deliverable));
        for (Section section : deliverable.sections()) {
            add(passages, section.heading(), section.body());
        }
        add(passages, "Métricas", deliverable.metrics().stream()
                .map(DeliverableText::metric)
                .collect(Collectors.joining("\n\n")));
        add(passages, "Afirmações", deliverable.claims().stream()
                .map(DeliverableText::claim)
                .collect(Collectors.joining("\n\n")));
        add(passages, "Perguntas em aberto", String.join("\n\n", deliverable.openQuestions()));
        return passages;
    }

    private static void add(List<Passage> passages, String location, String text) {
        if (text != null && !text.isBlank()) {
            passages.add(new Passage(location, text));
        }
    }

    private static String summary(Deliverable deliverable) {
        String text = deliverable.title() + "\n\n" + deliverable.summary();
        return deliverable.decision() == null ? text : text + "\n\nDecisão: " + label(deliverable.decision()) + ".";
    }

    private static String label(Decision decision) {
        return switch (decision) {
            case GO -> "seguir";
            case NO_GO -> "não seguir";
            case NEEDS_EVIDENCE -> "falta evidência";
        };
    }

    private static String metric(Metric metric) {
        return metric.label() + ": " + metric.value() + " (" + metric.basis() + ")";
    }

    private static String claim(Claim claim) {
        String label = switch (claim.kind()) {
            case FACT -> claim.isSupported() ? "Fato comprovado" : "Não comprovado";
            case ASSUMPTION -> "Suposição";
            case UNKNOWN -> "Desconhecido";
        };
        return label + ": " + claim.text();
    }
}
