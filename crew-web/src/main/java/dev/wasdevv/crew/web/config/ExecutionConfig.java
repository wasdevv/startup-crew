package dev.wasdevv.crew.web.config;

import dev.wasdevv.crew.application.cost.CostService;
import dev.wasdevv.crew.application.cost.DefaultCostService;
import dev.wasdevv.crew.application.crew.CrewService;
import dev.wasdevv.crew.application.crew.DefaultCrewService;
import dev.wasdevv.crew.application.crew.DefaultRunExecutor;
import dev.wasdevv.crew.application.crew.RunExecutor;
import dev.wasdevv.crew.application.knowledge.KnowledgeService;
import dev.wasdevv.crew.application.port.AgentCatalogSource;
import dev.wasdevv.crew.application.port.AgentModel;
import dev.wasdevv.crew.application.port.CostLedger;
import dev.wasdevv.crew.application.port.DeliverableRepository;
import dev.wasdevv.crew.application.port.PromptRenderer;
import dev.wasdevv.crew.application.port.RunDispatcher;
import dev.wasdevv.crew.application.port.RunEvents;
import dev.wasdevv.crew.application.port.RunRepository;
import dev.wasdevv.crew.application.port.SourceRepository;
import dev.wasdevv.crew.application.port.Transactions;
import dev.wasdevv.crew.application.port.VentureRepository;
import dev.wasdevv.crew.application.venture.DefaultVentureService;
import dev.wasdevv.crew.application.venture.VentureService;
import dev.wasdevv.crew.infrastructure.worker.RunWorker;
import java.time.Clock;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(WorkerProperties.class)
public class ExecutionConfig {

    private final Clock clock = Clock.systemUTC();

    @Bean
    VentureService ventureService(VentureRepository ventures, Transactions transactions) {
        return new DefaultVentureService(ventures, transactions, clock);
    }

    @Bean
    CostService costService(
            VentureRepository ventures, CostLedger ledger, RunEvents events, Transactions transactions) {
        return new DefaultCostService(ventures, ledger, events, transactions, clock);
    }

    @Bean
    CrewService crewService(
            AgentCatalogSource catalogs,
            VentureRepository ventures,
            RunRepository runs,
            DeliverableRepository deliverables,
            SourceRepository sources,
            RunEvents events,
            CostLedger ledger,
            KnowledgeService knowledge,
            RunDispatcher dispatcher,
            Transactions transactions) {
        return new DefaultCrewService(
                catalogs, ventures, runs, deliverables, sources, events, ledger, knowledge, dispatcher, transactions,
                clock);
    }

    @Bean
    RunExecutor runExecutor(
            AgentCatalogSource catalogs,
            VentureRepository ventures,
            RunRepository runs,
            DeliverableRepository deliverables,
            SourceRepository sources,
            RunEvents events,
            CostLedger ledger,
            KnowledgeService knowledge,
            PromptRenderer prompts,
            AgentModel model,
            Transactions transactions,
            WorkerProperties properties) {
        return new DefaultRunExecutor(
                catalogs, ventures, runs, deliverables, sources, events, ledger, knowledge, prompts, model,
                transactions, clock, properties.lease());
    }

    @Bean
    RunWorker runWorker(RunRepository runs, RunExecutor executor, WorkerProperties properties) {
        return new RunWorker(runs, executor, properties.settings(), clock);
    }

    @Bean
    RunWorkerLifecycle runWorkerLifecycle(RunWorker worker, WorkerProperties properties) {
        return new RunWorkerLifecycle(worker, properties.enabled());
    }
}
