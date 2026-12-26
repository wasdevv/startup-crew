package dev.wasdevv.crew.web.config;

import static org.assertj.core.api.Assertions.assertThat;

import dev.wasdevv.crew.application.cost.CostService;
import dev.wasdevv.crew.application.crew.CrewService;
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
import dev.wasdevv.crew.application.venture.VentureService;
import dev.wasdevv.crew.infrastructure.worker.RunWorker;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

class ExecutionConfigTest {

    private static final List<Class<?>> PORTS = List.of(
            AgentCatalogSource.class, VentureRepository.class, RunRepository.class, DeliverableRepository.class,
            SourceRepository.class, RunEvents.class, CostLedger.class, KnowledgeService.class, PromptRenderer.class,
            AgentModel.class, Transactions.class);

    private final ApplicationContextRunner context = PORTS.stream()
            .reduce(
                    new ApplicationContextRunner().withUserConfiguration(ExecutionConfig.class),
                    ExecutionConfigTest::withPort,
                    (left, right) -> right);

    @Test
    void createsServicesAndStopsTheWorkerWithTheContext() {
        RunWorker[] worker = new RunWorker[1];
        context.run(started -> {
            assertThat(started).hasSingleBean(VentureService.class).hasSingleBean(CrewService.class);
            assertThat(started).hasSingleBean(RunExecutor.class).hasSingleBean(CostService.class);
            assertThat(started.getBean(RunDispatcher.class)).isSameAs(started.getBean(RunWorker.class));
            worker[0] = started.getBean(RunWorker.class);
            assertThat(worker[0].isRunning()).isTrue();
        });
        assertThat(worker[0].isRunning()).isFalse();
    }

    @Test
    void readsPropertiesAndCanStayOff() {
        context.withPropertyValues("crew.worker.enabled=false", "crew.worker.concurrency=7", "crew.worker.lease=45s")
                .run(started -> {
                    WorkerProperties properties = started.getBean(WorkerProperties.class);
                    assertThat(properties.concurrency()).isEqualTo(7);
                    assertThat(properties.lease()).isEqualTo(Duration.ofSeconds(45));
                    assertThat(properties.pollInterval()).isEqualTo(Duration.ofSeconds(2));
                    assertThat(started.getBean(RunWorker.class).isRunning()).isFalse();
                });
    }

    @Test
    void refusesToBootWithInvalidSettings() {
        context.withPropertyValues("crew.worker.concurrency=0")
                .run(started -> assertThat(started).hasFailed());
    }

    private static <T> ApplicationContextRunner withPort(ApplicationContextRunner runner, Class<T> port) {
        return runner.withBean(port, () -> port.cast(Proxy.newProxyInstance(
                port.getClassLoader(), new Class<?>[] {port}, (proxy, method, arguments) -> switch (method.getName()) {
                    case "claimNext" -> Optional.empty();
                    case "expired" -> List.of();
                    case "toString" -> port.getSimpleName();
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == arguments[0];
                    default -> throw new UnsupportedOperationException(method.getName());
                })));
    }
}
