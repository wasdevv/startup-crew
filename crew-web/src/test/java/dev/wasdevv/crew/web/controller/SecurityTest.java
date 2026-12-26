package dev.wasdevv.crew.web.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrlPattern;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import dev.wasdevv.crew.web.fake.FakeUsers;
import java.net.URI;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.ResultActions;

class SecurityTest extends ScreenTest {

    @Autowired
    FakeUsers users;

    @Test
    void everythingButLoginNeedsAnAccount() throws Exception {
        for (String path : new String[] {"/ventures", "/agents", "/ventures/" + venture.id() + "/events", "/actuator/env"}) {
            mvc.perform(get(path)).andExpect(redirectedUrlPattern("**/login"));
        }
        mvc.perform(get("/login")).andExpect(status().isOk());
        mvc.perform(get("/css/app.css")).andExpect(status().isOk());
    }

    @Test
    void headersForbidInlineCodeAndFraming() throws Exception {
        String policy = mvc.perform(get("/login"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Referrer-Policy", "same-origin"))
                .andReturn().getResponse().getHeader("Content-Security-Policy");

        assertThat(policy).contains("default-src 'none'", "script-src 'self'", "frame-ancestors 'none'")
                .doesNotContain("unsafe-inline", "unsafe-eval", "http:", "https:");
    }

    @Test
    void screensHaveNoInlineCode() throws Exception {
        for (String path : new String[] {"", "/settings", "/documents"}) {
            assertThat(html(page("/ventures/" + venture.id() + path)))
                    .doesNotContainPattern("\\sstyle=|\\son[a-z]+=|<style|<script>|https?://(?!www\\.w3\\.org)");
        }
    }

    @Test
    void writesNeedTheCsrfToken() throws Exception {
        mvc.perform(as(OWNER, post("/ventures/{id}/start-ready", venture.id()))).andExpect(status().isForbidden());
        mvc.perform(post("/login").param("email", "x")).andExpect(redirectedUrl("/login?expired"));
    }

    @Test
    void firstAccountIsCreatedOnBootWithAHash() throws Exception {
        assertThat(users.findByEmail("admin@exemplo.test").orElseThrow().passwordHash()).startsWith("$2a$12$");

        login(" ADMIN@exemplo.test", "senha-de-teste-longa", "10.0.0.1").andExpect(redirectedUrl("/ventures"));
    }

    @Test
    void blocksAfterFiveFailuresEvenWithTheRightPassword() throws Exception {
        for (int attempt = 0; attempt < 5; attempt++) {
            login("admin@exemplo.test", "errada", "10.0.0.2").andExpect(redirectedUrl("/login?error"));
        }

        login("admin@exemplo.test", "senha-de-teste-longa", "10.0.0.2").andExpect(redirectedUrl("/login?locked"));
        mvc.perform(post(URI.create("/%6Cogin")).with(csrf()).with(request -> {
                    request.setRemoteAddr("10.0.0.2");
                    return request;
                }).param("email", "admin@exemplo.test").param("password", "senha-de-teste-longa"))
                .andExpect(result -> assertThat(result.getRequest().getSession().getAttribute("SPRING_SECURITY_CONTEXT")).isNull());
        login("admin@exemplo.test", "senha-de-teste-longa", "10.0.0.3").andExpect(redirectedUrl("/ventures"));
    }

    private ResultActions login(String email, String password, String address) throws Exception {
        return mvc.perform(post("/login").with(csrf()).with(request -> {
            request.setRemoteAddr(address);
            return request;
        }).param("email", email).param("password", password));
    }
}
