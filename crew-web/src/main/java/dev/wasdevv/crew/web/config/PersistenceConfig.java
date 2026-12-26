package dev.wasdevv.crew.web.config;

import dev.wasdevv.crew.application.port.CostLedger;
import dev.wasdevv.crew.application.port.DeliverableRepository;
import dev.wasdevv.crew.application.port.RunEvents;
import dev.wasdevv.crew.application.port.RunRepository;
import dev.wasdevv.crew.application.port.SourceRepository;
import dev.wasdevv.crew.application.port.Transactions;
import dev.wasdevv.crew.application.port.UserRepository;
import dev.wasdevv.crew.application.port.VentureRepository;
import dev.wasdevv.crew.infrastructure.persistence.JdbcCostLedger;
import dev.wasdevv.crew.infrastructure.persistence.JdbcDeliverableRepository;
import dev.wasdevv.crew.infrastructure.persistence.JdbcRunEvents;
import dev.wasdevv.crew.infrastructure.persistence.JdbcRunRepository;
import dev.wasdevv.crew.infrastructure.persistence.JdbcSourceRepository;
import dev.wasdevv.crew.infrastructure.persistence.JdbcUserRepository;
import dev.wasdevv.crew.infrastructure.persistence.JdbcVentureRepository;
import dev.wasdevv.crew.infrastructure.persistence.SpringTransactions;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;

@Configuration(proxyBeanMethods = false)
public class PersistenceConfig {

    @Bean
    Transactions transactions(PlatformTransactionManager transactionManager) {
        return new SpringTransactions(transactionManager);
    }

    @Bean
    UserRepository userRepository(JdbcClient jdbc) {
        return new JdbcUserRepository(jdbc);
    }

    @Bean
    VentureRepository ventureRepository(JdbcClient jdbc) {
        return new JdbcVentureRepository(jdbc);
    }

    @Bean
    RunRepository runRepository(JdbcClient jdbc) {
        return new JdbcRunRepository(jdbc);
    }

    @Bean
    DeliverableRepository deliverableRepository(JdbcClient jdbc) {
        return new JdbcDeliverableRepository(jdbc);
    }

    @Bean
    SourceRepository sourceRepository(JdbcClient jdbc) {
        return new JdbcSourceRepository(jdbc);
    }

    @Bean
    CostLedger costLedger(JdbcClient jdbc) {
        return new JdbcCostLedger(jdbc);
    }

    @Bean
    RunEvents runEvents(JdbcClient jdbc, PlatformTransactionManager transactionManager) {
        return new JdbcRunEvents(jdbc, transactionManager);
    }
}
