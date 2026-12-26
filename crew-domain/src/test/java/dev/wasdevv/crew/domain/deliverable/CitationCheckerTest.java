package dev.wasdevv.crew.domain.deliverable;

import static org.assertj.core.api.Assertions.assertThat;

import dev.wasdevv.crew.domain.source.Source;
import dev.wasdevv.crew.domain.source.SourceType;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class CitationCheckerTest {

    private static final String TEXT = """
            O setor atende 25 milhões de clientes no Brasil.
            Segundo a pesquisa, “sete em cada dez” donos de pet‑shop
            perdem   vendas – principalmente à noite. O gasto médio cresceu 12,5% em 2025.
            """;

    private final CitationChecker checker = new CitationChecker();

    @ParameterizedTest
    @ValueSource(strings = {
        "O setor atende 25 milhões de clientes no Brasil.",
        "o SETOR atende 25 milhões",
        "\"sete em cada dez\" donos de pet-shop perdem vendas - principalmente",
        "“O setor atende 25 milhões de clientes”",
        "setor atende 25 milhões ... perdem vendas – principalmente",
        "setor atende 25 milhões […] perdem vendas",
        "setor atende 25 milhões (...) gasto médio cresceu 12,5%",
        "O gasto médio cresceu…"
    })
    void acceptsLiteralQuotesDespiteTypography(String quote) {
        assertThat(statusOf("S1", quote)).isEqualTo(CitationStatus.VERIFIED);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "O setor atende 30 milhões de clientes",
        "perdem vendas – principalmente ... setor atende 25 milhões",
        "setor atende 25 milhões ... clientes na Argentina",
        "5 milhões de clientes no Brasil",
        "O gasto médio cresceu 12",
        "tor atende 25 milhões de clientes",
        "Brasil",
        "setor ... Brasil ... vendas",
        "...",
        "\"\"",
        ""
    })
    void rejectsChangedReorderedCutOrShortQuotes(String quote) {
        assertThat(statusOf("S1", quote)).isEqualTo(CitationStatus.QUOTE_NOT_FOUND);
    }

    @Test
    void acceptsLaterWholeOccurrenceWhenTheFirstOneIsCut() {
        Source source = source("S1", "São 25 milhões de clientes, dos quais 5 milhões de clientes pagam.");
        assertThat(statusOf(source, "S1", "5 milhões de clientes")).isEqualTo(CitationStatus.VERIFIED);
    }

    @Test
    void rejectsDecimalCutAtTheStart() {
        Source source = source("S1", "O mercado cresceu 2,5 milhões de reais");
        assertThat(statusOf(source, "S1", "5 milhões de reais")).isEqualTo(CitationStatus.QUOTE_NOT_FOUND);
    }

    @Test
    void separatesMissingSourceFromSourceWithoutText() {
        Source empty = source("S2", " ");
        assertThat(statusOf(empty, "S2", "qualquer trecho longo")).isEqualTo(CitationStatus.SOURCE_WITHOUT_TEXT);
        assertThat(statusOf(empty, "S9", "qualquer trecho longo")).isEqualTo(CitationStatus.SOURCE_NOT_FOUND);
        assertThat(statusOf(empty, null, "qualquer trecho longo")).isEqualTo(CitationStatus.SOURCE_NOT_FOUND);
        assertThat(statusOf("S1", null)).isEqualTo(CitationStatus.QUOTE_NOT_FOUND);
    }

    @Test
    void ignoresTheStatusThatCameWithTheDeliverable() {
        Deliverable forged = deliverable(new Citation("S9", "trecho inventado", CitationStatus.VERIFIED));
        assertThat(checker.check(forged, List.of()).unsupportedClaims()).isEqualTo(1);
    }

    private CitationStatus statusOf(String ref, String quote) {
        return statusOf(source("S1", TEXT), ref, quote);
    }

    private CitationStatus statusOf(Source source, String ref, String quote) {
        Deliverable checked =
                checker.check(deliverable(new Citation(ref, quote, CitationStatus.UNCHECKED)), List.of(source));
        return checked.claims().getFirst().citations().getFirst().status();
    }

    private static Source source(String ref, String text) {
        return new Source(ref, SourceType.WEB_PAGE, "Pesquisa", "https://example.test", text);
    }

    private static Deliverable deliverable(Citation citation) {
        return new Deliverable("t", "s", null, List.of(), List.of(),
                List.of(new Claim("c", ClaimKind.FACT, List.of(citation))), List.of());
    }
}
