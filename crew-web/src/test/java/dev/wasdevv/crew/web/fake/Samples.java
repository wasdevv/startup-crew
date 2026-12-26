package dev.wasdevv.crew.web.fake;

import dev.wasdevv.crew.domain.deliverable.Citation;
import dev.wasdevv.crew.domain.deliverable.CitationStatus;
import dev.wasdevv.crew.domain.deliverable.Claim;
import dev.wasdevv.crew.domain.deliverable.ClaimKind;
import dev.wasdevv.crew.domain.deliverable.Decision;
import dev.wasdevv.crew.domain.deliverable.Deliverable;
import dev.wasdevv.crew.domain.deliverable.Metric;
import dev.wasdevv.crew.domain.deliverable.Section;
import dev.wasdevv.crew.domain.source.Source;
import dev.wasdevv.crew.domain.source.SourceType;
import java.util.List;

public final class Samples {

    private static final String QUOTE = "a recepção gasta cerca de duas horas por dia remarcando consultas";

    private Samples() {}

    public static Deliverable market() {
        return new Deliverable(
                "Clínicas pequenas perdem horário por falta sem aviso",
                "A dor é real e recorrente em clínicas com até **quatro veterinários**. O gasto atual está em pessoas, não em software [S1].",
                null,
                List.of(
                        new Section("Quem compra", "A decisão é do sócio que atende.\n\n- Paga do próprio caixa\n- Compara com o custo de `meio período` na recepção\n- Troca de sistema só quando a agenda trava"),
                        new Section("Como resolve hoje", "Agenda de papel, planilha e mensagens manuais. Nenhuma clínica ouvida mede a taxa de falta.")),
                List.of(
                        new Metric("Clínicas no recorte", "4.100", "Cadastro público de estabelecimentos, filtrado por porte"),
                        new Metric("Gasto mensal aceitável", "US$ 38 a US$ 60", "Seis entrevistas, valores declarados")),
                List.of(
                        new Claim("A recepção perde duas horas por dia com remarcações.", ClaimKind.FACT,
                                List.of(new Citation("S1", QUOTE, CitationStatus.VERIFIED))),
                        new Claim("Metade das clínicas já testou algum sistema de agenda.", ClaimKind.FACT,
                                List.of(new Citation("S2", "metade das clínicas já testou", CitationStatus.QUOTE_NOT_FOUND))),
                        new Claim("O setor cresce 14% ao ano.", ClaimKind.FACT,
                                List.of(new Citation("S3", "crescimento de 14%", CitationStatus.SOURCE_WITHOUT_TEXT))),
                        new Claim("O sócio aceita pagar por mês, sem contrato anual.", ClaimKind.ASSUMPTION, List.of()),
                        new Claim("Qual é a taxa real de falta sem aviso.", ClaimKind.UNKNOWN, List.of())),
                List.of("Quanto custa integrar com o sistema de prontuário?", "Quem responde às mensagens fora do horário?"));
    }

    public static Deliverable decision() {
        return new Deliverable(
                "Vale um piloto pago com cinco clínicas", "O problema é frequente, mas falta provar o preço.",
                Decision.NEEDS_EVIDENCE, List.of(), List.of(), List.of(), List.of());
    }

    public static Deliverable hostile() {
        String attack = "<script>alert(1)</script><img src=x onerror=alert(1)>";
        return new Deliverable(
                attack, attack, Decision.GO, List.of(new Section(attack, "**" + attack + "**\n- " + attack)),
                List.of(new Metric(attack, attack, attack)),
                List.of(new Claim(attack, ClaimKind.FACT,
                        List.of(new Citation(attack, attack, CitationStatus.SOURCE_NOT_FOUND)))),
                List.of(attack));
    }

    public static List<Source> sources() {
        return List.of(
                new Source("S1", SourceType.DOCUMENT, "entrevistas-novembro.md", "linhas 40 a 58",
                        "Na clínica do bairro, com dois veterinários, " + QUOTE
                                + " e ligando para confirmar. O sócio disse que já pensou em contratar alguém só para isso."),
                new Source("S2", SourceType.WEB_PAGE, "Panorama das clínicas veterinárias",
                        "https://exemplo.test/panorama-das-clinicas?ano=2026",
                        "O levantamento ouviu 212 clínicas. A maior parte usa planilha ou papel para a agenda."),
                new Source("S3", SourceType.WEB_RESULT, "Relatório do setor pet", "https://exemplo.test/relatorio", ""));
    }

    public static List<Source> hostileSources() {
        return List.of(
                new Source("S1", SourceType.WEB_PAGE, "<b>título</b>", "javascript:alert(1)", "<i>texto</i>"),
                new Source("S2", SourceType.WEB_PAGE, "Normal", "https://exemplo.test/a", "texto"));
    }
}
