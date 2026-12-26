package dev.wasdevv.crew.web.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.wasdevv.crew.domain.cost.Money;
import dev.wasdevv.crew.domain.venture.Venture;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

class VentureScreenTest extends ScreenTest {

    @Test
    void listsWithPagesAndRedirectsPastTheEnd() throws Exception {
        for (int number = 1; number <= 11; number++) {
            ventures.add(OWNER, "Ideia " + number);
        }

        assertThat(html(page("/ventures"))).contains("Página 1 de 2", "rel=\"next\"").doesNotContain("rel=\"prev\"");
        assertThat(html(page("/ventures?page=2"))).contains("Ideia 11", "rel=\"prev\"").doesNotContain("rel=\"next\"");
        mvc.perform(page("/ventures?page=99")).andExpect(redirectedUrl("/ventures?page=2"));
        mvc.perform(page("/ventures?page=-5")).andExpect(status().isOk());
    }

    @Test
    void emptyListInvitesToCreate() throws Exception {
        ventures.clear();

        assertThat(html(page("/ventures"))).contains("Nenhuma ideia em teste", "Criar a primeira venture");
    }

    @Test
    void createsWithBudgetInDollars() throws Exception {
        mvc.perform(submit("/ventures").param("name", "Nova").param("pitch", "Uma ideia").param("budget", "12,50"))
                .andExpect(status().isFound());

        Venture created = ventures.all().getLast();
        assertThat(created.budget()).isEqualTo(Money.ofCents(1250));
        assertThat(created.ownerId()).isEqualTo(OWNER);
    }

    @Test
    void refusedFormKeepsWhatWasTyped() throws Exception {
        String html = mvc.perform(submit("/ventures").param("name", "Nome <b>").param("pitch", "Texto longo").param("budget", "12,345"))
                .andExpect(status().isUnprocessableEntity())
                .andReturn().getResponse().getContentAsString();

        assertThat(html).contains("12,345", "Texto longo", "Nome &lt;b&gt;");
        assertThat(html(submit("/ventures").param("name", "Nome").param("budget", "5"))).contains("Descreva a ideia.");
    }

    @Test
    void changesBudgetAndInstructions() throws Exception {
        mvc.perform(submit("/ventures/{id}/settings", venture.id()).param("budget", "20").param("extraInstructions", "Só B2B"))
                .andExpect(flash().attribute("notice", "Configurações salvas."));

        assertThat(html(page("/ventures/{id}/settings", venture.id()))).contains("value=\"20,00\"", "Só B2B");
        assertThat(html(submit("/ventures/{id}/settings", venture.id()).param("budget", "0").param("extraInstructions", "fica")))
                .contains("Defina um teto de gasto maior que zero.", "fica");
    }

    @Test
    void uploadsAndReportsRefusal() throws Exception {
        upload("C:\\pasta\\notas <i>.txt", "conteúdo").andExpect(status().isFound());
        assertThat(html(page("/ventures/{id}/documents", venture.id())))
                .contains("notas &lt;i&gt;.txt", "Confirmar exclusão").doesNotContain("pasta");

        upload("virus.exe", "x").andExpect(flash().attribute("problem", "Envie PDF, texto ou Markdown"));
        upload("vazio.txt", "").andExpect(flash().attribute("problem", "Escolha um arquivo com conteúdo para enviar."));
        assertThat(knowledge.list(venture.id(), OWNER)).hasSize(1);
    }

    @Test
    void agentsPageShowsCatalogAndPromptVersion() throws Exception {
        assertThat(html(page("/agents"))).contains("Seguir ou parar", "1-3f9a2c1b", "Busca na web", "Recomenda seguir ou parar");
    }

    private ResultActions upload(String name, String content) throws Exception {
        return mvc.perform(as(OWNER, MockMvcRequestBuilders.multipart("/ventures/{id}/documents", venture.id())
                        .file(new MockMultipartFile("file", name, "text/plain", content.getBytes())))
                .with(SecurityMockMvcRequestPostProcessors.csrf()));
    }
}
