package dev.wasdevv.crew.web.view;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.wasdevv.crew.domain.DomainException;
import dev.wasdevv.crew.domain.cost.Money;
import java.time.ZoneOffset;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class TextTest {

    private final SafeMarkdown markdown = new SafeMarkdown(Set.of("S1"));
    private final Formats formats = new Formats(ZoneOffset.UTC);

    @Test
    void rendersTheSmallSubset() {
        assertThat(markdown.toHtml("# Título\nlinha **forte**\n*leve*\n\n- um\n- dois\n1. três"))
                .isEqualTo("<h4>Título</h4><p>linha <strong>forte</strong><br><em>leve</em></p>"
                        + "<ul><li>um</li><li>dois</li></ul><ol><li>três</li></ol>");
        assertThat(markdown.toHtml("2 * 3 * 4 e `a **b**`")).isEqualTo("<p>2 * 3 * 4 e <code>a **b**</code></p>");
    }

    @Test
    void linksOnlyReferencesThatExist() {
        assertThat(markdown.toHtml("[S1] [S9] [x](javascript:alert(1))"))
                .isEqualTo("<p><a class=\"ref\" href=\"#fonte-S1\">S1</a> [S9] [x](javascript:alert(1))</p>");
    }

    @Test
    void escapesHtmlEverywhere() {
        assertThat(markdown.toHtml("# <a>\n- <b>\n`<c>` **<d>** \"$1\""))
                .doesNotContain("<a>", "<b>", "<c>", "<d>").contains("&lt;a&gt;", "&lt;c&gt;", "$1");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "5|500", "5,00|500", "5.5|550", "US$ 12,34|1234", "1.000,50|100050", "1.000|100000", "0,01|1", "0|0"
    })
    void readsBudgets(String typed, long cents) {
        assertThat(BudgetInput.toCents(typed)).isEqualTo(cents);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "abc", "-5", "1,234", "1e9", "99999999", "5,,0"})
    void refusesUnreadableBudgets(String typed) {
        assertThatThrownBy(() -> BudgetInput.toCents(typed)).isInstanceOf(DomainException.class);
    }

    @Test
    void costsNeverPretendToBeZero() {
        assertThat(formats.cost(Money.ZERO, true)).isEqualTo("custo desconhecido");
        assertThat(formats.cost(new Money(1_500_000), true)).isEqualTo("ao menos US$ 1,50");
        assertThat(formats.money(new Money(4_200))).isEqualTo("US$ 0,0042");
        assertThat(formats.money(new Money(5))).isEqualTo("menos de US$ 0,0001");
        assertThat(formats.money(new Money(1_234_560_000))).isEqualTo("US$ 1.234,56");
    }

    @ParameterizedTest
    @ValueSource(strings = {"javascript:alert(1)", "data:text/html,x", "//exemplo.test", "página 3", "https://a@b.test", "ftp://x.test"})
    void refusesUnsafeLinks(String location) {
        assertThat(SafeLinks.httpOrNull(location)).isNull();
    }
}
