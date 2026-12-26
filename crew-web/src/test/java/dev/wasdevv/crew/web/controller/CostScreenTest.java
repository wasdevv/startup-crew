package dev.wasdevv.crew.web.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.wasdevv.crew.domain.cost.Money;
import dev.wasdevv.crew.domain.run.AgentRun;
import dev.wasdevv.crew.domain.run.StopReason;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.ResultActions;

class CostScreenTest extends ScreenTest {

    private AgentRun run;
    private long call;

    @BeforeEach
    void loseTheAnswerOfOneCall() {
        run = crew.fail(
                crew.queue(venture.id(), "problem-scout", ""), StopReason.PROVIDER_ERROR, "", new Money(200_000));
        call = costs.addUnknown(run);
    }

    @Test
    void boardListsTheCallAndStopsOfferingToStart() throws Exception {
        String html = html(page("/ventures/{id}", venture.id()));

        assertThat(html).contains(
                "Falta informar quanto custou uma chamada", "Chamadas com custo desconhecido",
                "Investigador do problema</a>", "Revisão 1", "modelo claude-opus-5-6", "ao menos US$ 0,20");
        assertThat(html).doesNotContain("id=\"start-ready\"", "id=\"start-problem-scout\"");
    }

    @Test
    void neverSuggestsAValue() throws Exception {
        for (String path : new String[] {"", "/board", "/settings"}) {
            Matcher field = Pattern.compile("<input[^>]*\\sid=\"cost-" + call + "\"[^>]*>")
                    .matcher(html(page("/ventures/" + venture.id() + path)));
            assertThat(field.find()).isTrue();
            assertThat(field.group()).contains("required", " value=\"\"").doesNotContain("placeholder");
        }
    }

    @Test
    void reportingUnlocksAndTellsInformedFromMeasured() throws Exception {
        report("0,0123", "board")
                .andExpect(redirectedUrl("/ventures/" + venture.id()))
                .andExpect(flash().attribute("notice", "Custo informado."));

        assertThat(html(page("/ventures/{id}", venture.id())))
                .contains("id=\"start-problem-scout\"", "Parte do gasto foi informada por você",
                        "US$ 0,21 (inclui valor informado)")
                .doesNotContain("Chamadas com custo desconhecido", "ao menos");
        assertThat(html(page("/ventures/{id}/settings", venture.id())))
                .contains("Custos informados por você", "US$ 0,0123", "Informado em");
        assertThat(html(page("/ventures/{id}/runs/{run}", venture.id(), run.id())))
                .contains("US$ 0,21 (inclui valor informado)");
    }

    @Test
    void budgetReachedByTheReportedValueIsShown() throws Exception {
        report("4,80", "board").andExpect(status().isFound());

        assertThat(html(page("/ventures/{id}", venture.id())))
                .contains("O teto de gasto foi atingido", "Aumentar o teto")
                .doesNotContain("id=\"start-problem-scout\"");
    }

    @Test
    void zeroOnlyCountsWhenTyped() throws Exception {
        report("", "settings")
                .andExpect(redirectedUrl("/ventures/" + venture.id() + "/settings"))
                .andExpect(flash().attribute("problem", "Digite o valor cobrado. Se não houve cobrança, digite 0"));
        assertThat(crew.board(venture.id(), OWNER).spending().partial()).isTrue();

        report("0", "settings").andExpect(flash().attributeExists("notice"));
        assertThat(crew.board(venture.id(), OWNER).spending().partial()).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"-1", "0,0000001", "abc", "1.234", "1e3", "NaN", "1,2,3"})
    void refusedValueIsKeptOnTheForm(String typed) throws Exception {
        report(typed, "settings")
                .andExpect(flash().attributeExists("problem"))
                .andExpect(flash().attribute("refusedValue", typed));

        assertThat(html(page("/ventures/{id}/settings", venture.id())
                        .flashAttr("refusedCall", call).flashAttr("refusedValue", "<b>\"")))
                .contains("value=\"&lt;b&gt;&quot;\"", "aria-invalid=\"true\"");
        assertThat(crew.board(venture.id(), OWNER).spending().partial()).isTrue();
    }

    @Test
    void secondReportIsRefused() throws Exception {
        report("1", "board").andExpect(flash().attributeExists("notice"));
        report("2", "board").andExpect(flash().attribute(
                "problem", "O custo desta chamada já tinha sido informado. O primeiro valor foi mantido."));

        assertThat(crew.board(venture.id(), OWNER).spending().known()).isEqualTo(new Money(1_200_000));
    }

    @Test
    void onlyTheOwnerReportsAndTheTokenIsRequired() throws Exception {
        String path = "/ventures/" + venture.id() + "/calls/" + call + "/cost?value=1";
        UUID other = ventures.add(OWNER, "Outra").id();

        mvc.perform(as(STRANGER, post(path)).with(csrf())).andExpect(status().isNotFound());
        mvc.perform(as(OWNER, post(path))).andExpect(status().isForbidden());
        mvc.perform(submit("/ventures/{id}/calls/{call}/cost", other, call).param("value", "1"))
                .andExpect(status().isNotFound());
        mvc.perform(submit("/ventures/{id}/calls/nada/cost", venture.id()).param("value", "1"))
                .andExpect(status().isNotFound());
        assertThat(crew.board(venture.id(), OWNER).spending().partial()).isTrue();
    }

    @Test
    void refusedSettingsStillShowThePendingCalls() throws Exception {
        assertThat(html(submit("/ventures/{id}/settings", venture.id()).param("budget", "x")))
                .contains("Chamadas com custo desconhecido");
    }

    @Test
    void screensWithPendingCostHaveNoInlineCode() throws Exception {
        for (String path : new String[] {"", "/settings"}) {
            assertThat(html(page("/ventures/" + venture.id() + path)))
                    .doesNotContainPattern("\\sstyle=|\\son[a-z]+=|<style|<script>");
        }
    }

    private ResultActions report(String value, String from) throws Exception {
        return mvc.perform(submit("/ventures/{id}/calls/{call}/cost", venture.id(), call)
                .param("value", value)
                .param("from", from));
    }
}
