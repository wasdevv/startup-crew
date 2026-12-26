package dev.wasdevv.crew.infrastructure.testing;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

@EnabledIfEnvironmentVariable(named = TestDatabase.URL_VARIABLE, matches = ".+")
class TestDatabaseIT {

    @Test
    void startsEmptyAndCountsEveryStatement() {
        TestDatabase database = TestDatabase.clean();
        UUID venture = database.seedVenture(database.seedUser());

        int executed = database.queries().count(() -> {
            database.seedRun(venture, "market", 1, "QUEUED");
            database.jdbc().sql("SELECT count(*) FROM agent_runs").query(Long.class).single();
        });

        assertThat(executed).isEqualTo(2);
        assertThat(database.queries().statements()).last().asString().startsWith("SELECT count(*)");
        assertThat(TestDatabase.clean().jdbc().sql("SELECT count(*) FROM ventures").query(Long.class).single()).isZero();
    }
}
