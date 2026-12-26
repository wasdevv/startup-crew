package dev.wasdevv.crew.web.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.wasdevv.crew.domain.cost.Money;
import dev.wasdevv.crew.domain.run.AgentRun;
import dev.wasdevv.crew.domain.run.StopReason;
import dev.wasdevv.crew.web.fake.Samples;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

class BoardScreenTest extends ScreenTest {

    @Test
    void showsEveryStationWithStateAndWhatItWaitsFor() throws Exception {
        String html = html(page("/ventures/{id}", venture.id()));

        assertThat(html).contains("Investigador do problema", "Pronto para iniciar", "Esperando outra etapa");
        assertThat(html).contains("id=\"start-problem-scout\"").doesNotContain("id=\"start-market-size\"");
        assertThat(html).containsPattern("Falta aprovar: <span>Investigador do problema</span>");
        assertThat(html).contains("US$ 0,00", "US$ 5,00");
    }

    @Test
    void fragmentHasOnlyTheLivePart() throws Exception {
        String html = html(page("/ventures/{id}/board", venture.id()));

        assertThat(html).contains("data-live=\"map\"", "data-live=\"station-go-or-no-go\"").doesNotContain("<html", "<header");
    }

    @Test
    void startsAnAgent() throws Exception {
        mvc.perform(submit("/ventures/{id}/agents/problem-scout/start", venture.id()))
                .andExpect(redirectedUrl("/ventures/" + venture.id() + "#estacao-problem-scout"));

        assertThat(html(page("/ventures/{id}", venture.id()))).contains("Na fila");
    }

    @Test
    void ruleViolationComesBackAsAMessageOnTheBoard() throws Exception {
        crew.queue(venture.id(), "problem-scout", "");

        mvc.perform(submit("/ventures/{id}/agents/problem-scout/start", venture.id()))
                .andExpect(redirectedUrl("/ventures/" + venture.id()))
                .andExpect(flash().attribute("problem", "Este agente já tem uma execução em andamento."));
        mvc.perform(submit("/ventures/{id}/agents/ninguem/start", venture.id()))
                .andExpect(flash().attribute("problem", "Este agente não existe no catálogo."));
    }

    @Test
    void startsEverythingThatIsReady() throws Exception {
        mvc.perform(submit("/ventures/{id}/start-ready", venture.id()))
                .andExpect(flash().attribute("notice", "Um agente entrou na fila."));
        mvc.perform(submit("/ventures/{id}/start-ready", venture.id()))
                .andExpect(flash().attribute("notice", "Nenhum agente estava pronto para iniciar."));
    }

    @Test
    void reachedBudgetHidesTheStartButtonsAndExplainsWhy() throws Exception {
        crew.fail(crew.queue(venture.id(), "problem-scout", ""), StopReason.BUDGET_EXHAUSTED, "", new Money(5_000_000));

        String html = html(page("/ventures/{id}", venture.id()));

        assertThat(html).contains("O teto de gasto foi atingido", "Aumentar o teto");
        assertThat(html).doesNotContain("id=\"start-ready\"", "id=\"start-problem-scout\"");
    }

    @Test
    void unknownCostIsNeverShownAsZero() throws Exception {
        AgentRun run = crew.work(crew.queue(venture.id(), "problem-scout", ""));
        crew.markPartial(run.id());

        assertThat(html(page("/ventures/{id}", venture.id())))
                .contains("custo desconhecido", "Houve chamada sem preço conhecido");
    }

    @Test
    void outdatedDeliverableIsFlaggedAndCanBeRedone() throws Exception {
        AgentRun run = crew.approved(
                crew.queue(venture.id(), "problem-scout", ""), new Money(100), Samples.market(), List.of());
        crew.markOutdated(run.id());

        assertThat(html(page("/ventures/{id}", venture.id()))).contains("Desatualizada", "Refazer", "5 afirmações, 2 fatos sem comprovação");
    }

    @Test
    void anotherOwnerGetsNotFound() throws Exception {
        mvc.perform(as(STRANGER, MockMvcRequestBuilders
                        .get("/ventures/{id}", venture.id())))
                .andExpect(status().isNotFound());
    }
}
