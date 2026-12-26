package dev.wasdevv.crew.infrastructure.prompt;

import dev.wasdevv.crew.domain.deliverable.Citation;
import dev.wasdevv.crew.domain.deliverable.Claim;
import dev.wasdevv.crew.domain.deliverable.ClaimKind;
import dev.wasdevv.crew.domain.deliverable.Deliverable;
import dev.wasdevv.crew.domain.venture.Venture;

final class PromptData {

    private PromptData() {}

    static String block(String tag, String content) {
        return "<" + tag + ">\n" + escape(content) + "\n</" + tag + ">";
    }

    static String approved(String agentId, Deliverable deliverable) {
        return "<approved_deliverable agent=\"" + agentId + "\">\n" + escape(describe(deliverable))
                + "\n</approved_deliverable>";
    }

    static String describe(Venture venture) {
        return "Nome: " + venture.name()
                + "\nMercado: " + (venture.market().isEmpty() ? "não informado" : venture.market())
                + "\nIdeia:\n" + venture.pitch();
    }

    static String describe(Deliverable deliverable) {
        StringBuilder text = new StringBuilder();
        text.append("Título: ").append(deliverable.title());
        text.append("\nResumo: ").append(deliverable.summary());
        if (deliverable.decision() != null) {
            text.append("\nDecisão: ").append(deliverable.decision());
        }
        deliverable.sections().forEach(section ->
                text.append("\n\n## ").append(section.heading()).append('\n').append(section.body()));
        if (!deliverable.metrics().isEmpty()) {
            text.append("\n\n## Métricas");
            deliverable.metrics().forEach(metric -> text.append("\n- ").append(metric.label()).append(": ")
                    .append(metric.value()).append(" (base: ").append(metric.basis()).append(')'));
        }
        if (!deliverable.claims().isEmpty()) {
            text.append("\n\n## Afirmações");
            deliverable.claims().forEach(claim -> describe(text, claim));
        }
        if (!deliverable.openQuestions().isEmpty()) {
            text.append("\n\n## Perguntas em aberto");
            deliverable.openQuestions().forEach(question -> text.append("\n- ").append(question));
        }
        return text.toString();
    }

    private static void describe(StringBuilder text, Claim claim) {
        text.append("\n- [").append(claim.kind());
        if (claim.kind() == ClaimKind.FACT) {
            text.append(claim.isSupported() ? ", comprovado" : ", não comprovado");
        }
        text.append("] ").append(claim.text());
        for (Citation citation : claim.citations()) {
            text.append("\n  trecho citado: \"").append(citation.quote()).append('"');
        }
    }

    private static String escape(String content) {
        return content.replace("<", "&lt;");
    }
}
