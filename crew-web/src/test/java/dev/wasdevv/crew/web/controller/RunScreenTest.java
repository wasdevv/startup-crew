package dev.wasdevv.crew.web.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.wasdevv.crew.domain.cost.Money;
import dev.wasdevv.crew.domain.run.AgentRun;
import dev.wasdevv.crew.domain.run.RunStatus;
import dev.wasdevv.crew.domain.run.StopReason;
import dev.wasdevv.crew.web.fake.Samples;
import org.junit.jupiter.api.Test;

class RunScreenTest extends ScreenTest {

    @Test
    void showsDeliverableClaimsWithSealsAndSources() throws Exception {
        String html = html(page("/ventures/{id}/runs/{run}", venture.id(), submitted().id()));

        assertThat(html).contains("Comprovada", "Trecho não encontrado", "Fonte sem texto", "Premissa", "Não sabemos");
        assertThat(html).contains("id=\"fonte-S1\"", "href=\"#fonte-S1\"", "<strong>quatro veterinários</strong>");
        assertThat(html).contains("<mark>a recepção gasta cerca de duas horas por dia remarcando consultas</mark>");
        assertThat(html).contains("Entrega enviada para revisão", "2 fatos estão sem comprovação");
    }

    @Test
    void modelTextNeverBecomesMarkup() throws Exception {
        AgentRun run = crew.submit(crew.queue(venture.id(), "problem-scout", "<script>alert(2)</script>"),
                new Money(100), Samples.hostile(), Samples.hostileSources());

        String html = html(page("/ventures/{id}/runs/{run}", venture.id(), run.id()));

        assertThat(html).doesNotContain("<script>alert", "<img src=x", "<b>título", "<i>texto", "href=\"javascript:");
        assertThat(html).contains("&lt;script&gt;alert(1)", "Fonte inexistente");
        assertThat(html).contains("href=\"https://exemplo.test/a\" target=\"_blank\" rel=\"noopener noreferrer nofollow\"");
    }

    @Test
    void approves() throws Exception {
        AgentRun run = submitted();

        mvc.perform(submit("/ventures/{id}/runs/{run}/approve", venture.id(), run.id()))
                .andExpect(redirectedUrl("/ventures/" + venture.id()));

        assertThat(stateOf(run)).isEqualTo(RunStatus.APPROVED);
    }

    @Test
    void secondApprovalIsAMessageNotAnError() throws Exception {
        AgentRun run = submitted();
        crew.approve(venture.id(), run.id(), OWNER);

        mvc.perform(submit("/ventures/{id}/runs/{run}/approve", venture.id(), run.id()))
                .andExpect(redirectedUrl("/ventures/" + venture.id() + "/runs/" + run.id()))
                .andExpect(flash().attribute("problem", "Esta execução mudou de estado e não aceita mais essa ação."));
    }

    @Test
    void requestsChangesAndOpensTheNewRevision() throws Exception {
        AgentRun run = submitted();

        String next = mvc.perform(submit("/ventures/{id}/runs/{run}/changes", venture.id(), run.id())
                        .param("feedback", "Separe por porte.\r\nCite a fonte."))
                .andExpect(status().isFound())
                .andReturn().getResponse().getRedirectedUrl();

        assertThat(next).isNotEqualTo("/ventures/" + venture.id() + "/runs/" + run.id());
        assertThat(html(page(next))).contains("Separe por porte.\nCite a fonte.", "Na fila", "Cancelar execução", "Revisão 1");
    }

    @Test
    void refusedCommentStaysOnTheScreen() throws Exception {
        AgentRun run = submitted();
        crew.requestChanges(venture.id(), run.id(), OWNER, "primeiro");

        String html = mvc.perform(submit("/ventures/{id}/runs/{run}/changes", venture.id(), run.id())
                        .param("feedback", "não perca <isto>"))
                .andExpect(status().isUnprocessableEntity())
                .andReturn().getResponse().getContentAsString();

        assertThat(html).contains("Esta execução mudou de estado", "não perca &lt;isto&gt;");
    }

    @Test
    void blankCommentIsRefused() throws Exception {
        String html = html(submit("/ventures/{id}/runs/{run}/changes", venture.id(), submitted().id()).param("feedback", " "));

        assertThat(html).contains("Escreva o que precisa mudar.");
    }

    @Test
    void failureExplainsTheReason() throws Exception {
        AgentRun run = crew.fail(crew.queue(venture.id(), "problem-scout", ""),
                StopReason.BUDGET_EXHAUSTED, "Gasto acima do teto", new Money(100));

        assertThat(html(page("/ventures/{id}/runs/{run}", venture.id(), run.id())))
                .contains("O teto de gasto foi atingido", "Gasto acima do teto", "Aumentar o teto");
    }

    @Test
    void cancelsWhileQueued() throws Exception {
        AgentRun run = crew.queue(venture.id(), "problem-scout", "");

        mvc.perform(submit("/ventures/{id}/runs/{run}/cancel", venture.id(), run.id())).andExpect(status().isFound());

        assertThat(stateOf(run)).isEqualTo(RunStatus.CANCELLED);
    }

    private AgentRun submitted() {
        return crew.submit(
                crew.queue(venture.id(), "problem-scout", ""), new Money(100), Samples.market(), Samples.sources());
    }

    private RunStatus stateOf(AgentRun run) {
        return crew.run(venture.id(), run.id(), OWNER).summary().run().status();
    }
}
