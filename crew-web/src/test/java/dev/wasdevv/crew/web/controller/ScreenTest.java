package dev.wasdevv.crew.web.controller;

import dev.wasdevv.crew.domain.venture.Venture;
import dev.wasdevv.crew.web.config.SecurityConfig;
import dev.wasdevv.crew.web.config.WebConfig;
import dev.wasdevv.crew.web.fake.FakeCosts;
import dev.wasdevv.crew.web.fake.FakeCrew;
import dev.wasdevv.crew.web.fake.FakeKnowledge;
import dev.wasdevv.crew.web.fake.FakeRunEvents;
import dev.wasdevv.crew.web.fake.FakeServices;
import dev.wasdevv.crew.web.fake.FakeVentures;
import dev.wasdevv.crew.web.security.CrewUser;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

@WebMvcTest(properties = {"crew.admin.email=admin@exemplo.test", "crew.admin.password=senha-de-teste-longa"})
@Import({SecurityConfig.class, WebConfig.class, FakeServices.class})
abstract class ScreenTest {

    static final UUID OWNER = UUID.randomUUID();
    static final UUID STRANGER = UUID.randomUUID();

    @Autowired
    MockMvc mvc;

    @Autowired
    FakeVentures ventures;

    @Autowired
    FakeCrew crew;

    @Autowired
    FakeCosts costs;

    @Autowired
    FakeKnowledge knowledge;

    @Autowired
    FakeRunEvents events;

    Venture venture;

    @BeforeEach
    void startWithOneVenture() {
        ventures.clear();
        venture = ventures.add(OWNER, "Agenda sem faltas");
    }

    static MockHttpServletRequestBuilder page(String path, Object... variables) {
        return as(OWNER, MockMvcRequestBuilders.get(path, variables));
    }

    static MockHttpServletRequestBuilder submit(String path, Object... variables) {
        return as(OWNER, MockMvcRequestBuilders.post(path, variables))
                .with(SecurityMockMvcRequestPostProcessors.csrf());
    }

    static MockHttpServletRequestBuilder as(UUID user, MockHttpServletRequestBuilder request) {
        return request.with(SecurityMockMvcRequestPostProcessors.user(new CrewUser(user, user + "@exemplo.test", "x")));
    }

    String html(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request).andReturn().getResponse().getContentAsString();
    }
}
