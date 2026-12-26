package dev.wasdevv.crew.web.fake;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

@TestConfiguration(proxyBeanMethods = false)
public class FakeServices {

    @Bean
    FakeCatalog catalog() {
        return new FakeCatalog();
    }

    @Bean
    FakeVentures ventures() {
        return new FakeVentures();
    }

    @Bean
    FakeRunEvents runEvents() {
        return new FakeRunEvents();
    }

    @Bean
    FakeUsers users() {
        return new FakeUsers();
    }

    @Bean
    FakeCrew crew(FakeVentures ventures, FakeRunEvents events, FakeCatalog catalog) {
        return new FakeCrew(ventures, events, catalog.catalog());
    }

    @Bean
    FakeCosts costs(FakeVentures ventures, FakeCrew crew) {
        return new FakeCosts(ventures, crew);
    }

    @Bean
    FakeKnowledge knowledge(FakeVentures ventures) {
        return new FakeKnowledge(ventures);
    }
}
