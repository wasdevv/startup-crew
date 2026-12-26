package dev.wasdevv.crew.web.integration;

import dev.wasdevv.crew.infrastructure.testing.TestDatabase;
import dev.wasdevv.crew.web.StartupCrewApplication;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(
        classes = StartupCrewApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "crew.admin.email=admin@exemplo.test",
            "crew.admin.password=senha-de-teste-longa",
            "crew.llm.provider=simulated",
            "crew.knowledge.embeddings=hashing",
            "crew.worker.enabled=false"
        })
abstract class RunningApplication {

    @DynamicPropertySource
    static void useTestDatabase(DynamicPropertyRegistry properties) {
        TestDatabase.clean();
        properties.add("spring.datasource.url", TestDatabase::url);
        properties.add("spring.datasource.username", TestDatabase::user);
        properties.add("spring.datasource.password", TestDatabase::password);
    }
}
