package dev.wasdevv.crew.web.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.wasdevv.crew.domain.cost.Money;
import dev.wasdevv.crew.domain.knowledge.DocumentOrigin;
import dev.wasdevv.crew.domain.run.AgentRun;
import dev.wasdevv.crew.domain.run.RunStatus;
import dev.wasdevv.crew.web.fake.Samples;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

class OwnershipTest extends ScreenTest {

    @ParameterizedTest
    @ValueSource(strings = {"", "/board", "/events", "/settings", "/documents", "/runs/{run}", "/runs/{run}/live"})
    void strangersCannotRead(String path) throws Exception {
        mvc.perform(as(STRANGER, MockMvcRequestBuilders.get("/ventures/" + venture.id() + path, submitted().id())))
                .andExpect(status().isNotFound());
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "/start-ready", "/agents/market-size/start", "/runs/{run}/approve", "/runs/{run}/cancel",
        "/runs/{run}/changes?feedback=x", "/settings?budget=9,00", "/documents/{run}/delete",
        "/calls/1/cost?value=1"
    })
    void strangersCannotWrite(String path) throws Exception {
        AgentRun run = submitted();

        mvc.perform(as(STRANGER, MockMvcRequestBuilders.post("/ventures/" + venture.id() + path, run.id())).with(csrf()))
                .andExpect(status().isNotFound());

        assertThat(crew.run(venture.id(), run.id(), OWNER).summary().run().status())
                .isEqualTo(RunStatus.AWAITING_REVIEW);
        assertThat(ventures.get(venture.id(), OWNER).budget()).isEqualTo(Money.ofCents(500));
    }

    @Test
    void strangersCannotUpload() throws Exception {
        mvc.perform(as(STRANGER, MockMvcRequestBuilders.multipart("/ventures/{id}/documents", venture.id())
                        .file(new MockMultipartFile("file", "a.txt", "text/plain", "oi".getBytes())))
                        .with(csrf()))
                .andExpect(status().isNotFound());
        assertThat(knowledge.list(venture.id(), OWNER)).isEmpty();
    }

    @Test
    void runOfAnotherVentureIsNotFound() throws Exception {
        UUID other = ventures.add(OWNER, "Outra").id();

        mvc.perform(page("/ventures/{id}/runs/{run}", other, submitted().id())).andExpect(status().isNotFound());
    }

    @Test
    void malformedIdIsNotFound() throws Exception {
        mvc.perform(page("/ventures/nada")).andExpect(status().isNotFound());
    }

    @Test
    void ownerStillDeletesOwnDocument() throws Exception {
        UUID document = knowledge.add(venture.id(), null, DocumentOrigin.UPLOAD, "a.txt").id();

        mvc.perform(submit("/ventures/{id}/documents/{document}/delete", venture.id(), document))
                .andExpect(status().isFound());
        assertThat(knowledge.list(venture.id(), OWNER)).isEmpty();
    }

    private AgentRun submitted() {
        return crew.submit(
                crew.queue(venture.id(), "problem-scout", ""), new Money(100), Samples.market(), List.of());
    }
}
