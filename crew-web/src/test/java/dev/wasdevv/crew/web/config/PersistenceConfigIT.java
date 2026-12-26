package dev.wasdevv.crew.web.config;

import static org.assertj.core.api.Assertions.assertThat;

import dev.wasdevv.crew.application.port.CostLedger;
import dev.wasdevv.crew.application.port.DeliverableRepository;
import dev.wasdevv.crew.application.port.RunEvents;
import dev.wasdevv.crew.application.port.RunRepository;
import dev.wasdevv.crew.application.port.SourceRepository;
import dev.wasdevv.crew.application.port.Transactions;
import dev.wasdevv.crew.application.port.UserAccount;
import dev.wasdevv.crew.application.port.UserRepository;
import dev.wasdevv.crew.application.port.VentureRepository;
import dev.wasdevv.crew.infrastructure.testing.TestDatabase;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.jdbc.DataSourceTransactionManagerAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.JdbcClientAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.JdbcTemplateAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

@EnabledIfEnvironmentVariable(named = TestDatabase.URL_VARIABLE, matches = ".+")
class PersistenceConfigIT {

    @Test
    void wiresEveryPersistencePort() {
        TestDatabase database = TestDatabase.clean();
        new ApplicationContextRunner()
                .withBean(DataSource.class, database::dataSource)
                .withConfiguration(AutoConfigurations.of(
                        JdbcTemplateAutoConfiguration.class,
                        JdbcClientAutoConfiguration.class,
                        DataSourceTransactionManagerAutoConfiguration.class))
                .withUserConfiguration(PersistenceConfig.class)
                .run(context -> {
                    assertThat(context)
                            .hasSingleBean(VentureRepository.class)
                            .hasSingleBean(RunRepository.class)
                            .hasSingleBean(DeliverableRepository.class)
                            .hasSingleBean(SourceRepository.class)
                            .hasSingleBean(RunEvents.class)
                            .hasSingleBean(CostLedger.class)
                            .hasSingleBean(Transactions.class);
                    UserAccount account = new UserAccount(UUID.randomUUID(), "ana@example.test", "hash");
                    UserRepository users = context.getBean(UserRepository.class);
                    context.getBean(Transactions.class).run(() -> users.insert(account));
                    assertThat(users.findByEmail(account.email())).contains(account);
                });
    }
}
