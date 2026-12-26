package dev.wasdevv.crew.application.crew;

import static dev.wasdevv.crew.application.Fixtures.NOW;
import static dev.wasdevv.crew.application.Fixtures.OWNER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.wasdevv.crew.application.Fixtures;
import dev.wasdevv.crew.application.InMemoryCrew;
import dev.wasdevv.crew.application.NotFoundException;
import dev.wasdevv.crew.application.crew.CrewService.Station;
import dev.wasdevv.crew.application.port.LlmCall;
import dev.wasdevv.crew.application.port.RunEvent;
import dev.wasdevv.crew.domain.DomainException;
import dev.wasdevv.crew.domain.cost.Money;
import dev.wasdevv.crew.domain.cost.TokenUsage;
import dev.wasdevv.crew.domain.run.AgentRun;
import dev.wasdevv.crew.domain.run.RunStatus;
import dev.wasdevv.crew.domain.run.StopReason;
import dev.wasdevv.crew.domain.venture.Venture;
import java.time.Clock;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

class DefaultCrewServiceTest {

    private static final String WORKER = "worker";

    private final InMemoryCrew crew = new InMemoryCrew();
    private final AtomicInteger wakeUps = new AtomicInteger();
    private final Venture venture = Fixtures.venture(500);
    private final CrewService service = new DefaultCrewService(
            Fixtures::catalog, crew.ventures, crew.runs, crew.deliverables, crew.sources, crew.events, crew.ledger,
            crew.knowledge, wakeUps::incrementAndGet, crew.transactions, Clock.fixed(NOW, ZoneOffset.UTC));

    @BeforeEach
    void insertVenture() {
        crew.ventures.insert(venture);
    }

    @Test
    void startQueuesAndWakesTheWorker() {
        AgentRun run = start("scout");
        assertThat(run.status()).isEqualTo(RunStatus.QUEUED);
        assertThat(run.revision()).isEqualTo(1);
        assertThat(crew.eventsOf(run.id())).containsExactly(RunEvent.Type.QUEUED);
        assertThat(wakeUps).hasValue(1);
    }

    @Test
    void startRecordsTheApprovedInputs() {
        AgentRun scout = approved("scout");
        assertThat(start("market").inputs()).isEqualTo(Map.of("scout", scout.id()));
    }

    @Test
    void startRejectsMissingDependenciesActiveRunAndStranger() {
        assertCode("run.dependencies_missing", () -> start("market"));
        start("scout");
        assertCode("run.already_active", () -> start("scout"));
        assertCode("catalog.unknown_agent", () -> start("nobody"));
        assertThatThrownBy(() -> service.start(venture.id(), "scout", UUID.randomUUID()))
                .isInstanceOf(NotFoundException.class);
        assertThat(crew.runsById).hasSize(1);
        assertThat(wakeUps).hasValue(1);
    }

    @Test
    void startRejectsSpentBudgetAndUnknownCost() {
        spend(Optional.of(Money.ofCents(500)));
        assertCode("budget.exhausted", () -> start("scout"));
        spend(Optional.empty());
        assertCode("budget.cost_unknown", () -> start("scout"));
        assertCode("budget.cost_unknown", () -> service.startReady(venture.id(), OWNER));
        assertThat(crew.runsById).isEmpty();
    }

    @Test
    void startReadySkipsApprovedAndActive() {
        assertThat(agents(service.startReady(venture.id(), OWNER))).containsExactly("scout");
        assertThat(service.startReady(venture.id(), OWNER)).isEmpty();
        service.approve(venture.id(), deliver("scout").id(), OWNER);
        assertThat(agents(service.startReady(venture.id(), OWNER))).containsExactly("market", "rivals");
        assertThat(wakeUps).hasValue(2);
    }

    @Test
    void approvalIndexesTheDeliverable() {
        AgentRun scout = approved("scout");
        assertThat(status(scout)).isEqualTo(RunStatus.APPROVED);
        assertThat(crew.indexed).containsOnlyKeys(scout.id());
        service.approve(venture.id(), scout.id(), OWNER);
        assertThat(crew.eventsOf(scout.id())).containsOnlyOnce(RunEvent.Type.APPROVED);
    }

    @Test
    void indexingFailureKeepsTheRunWaitingForReview() {
        AgentRun scout = submitted("scout");
        crew.whileIndexing = () -> {
            throw new IllegalStateException("embeddings fora do ar");
        };
        assertCode("approval.index_failed", () -> service.approve(venture.id(), scout.id(), OWNER));
        assertThat(status(scout)).isEqualTo(RunStatus.AWAITING_REVIEW);
        assertThat(crew.indexed).isEmpty();

        crew.whileIndexing = () -> {};
        service.approve(venture.id(), scout.id(), OWNER);
        assertThat(status(scout)).isEqualTo(RunStatus.APPROVED);
    }

    @Test
    void newRevisionReplacesTheApprovedOne() {
        AgentRun first = approved("scout");
        AgentRun second = submitted("scout");
        assertThat(status(first)).isEqualTo(RunStatus.APPROVED);
        service.approve(venture.id(), second.id(), OWNER);
        assertThat(status(first)).isEqualTo(RunStatus.CHANGES_REQUESTED);
        assertThat(status(second)).isEqualTo(RunStatus.APPROVED);
        assertThat(crew.indexed).containsOnlyKeys(second.id());
    }

    @Test
    void requestChangesQueuesTheNextRevisionWithTheComment() {
        AgentRun first = submitted("scout");
        AgentRun second = service.requestChanges(venture.id(), first.id(), OWNER, "  Faltou preço  ");
        assertThat(status(first)).isEqualTo(RunStatus.CHANGES_REQUESTED);
        assertThat(second.revision()).isEqualTo(2);
        assertThat(second.feedback()).isEqualTo("Faltou preço");
        assertThat(second.status()).isEqualTo(RunStatus.QUEUED);
    }

    @Test
    void requestChangesRequiresACommentAndRollsBackWhenItCannotQueue() {
        AgentRun first = submitted("scout");
        assertCode("run.feedback_required", () -> service.requestChanges(venture.id(), first.id(), OWNER, " \n "));
        assertCode("run.feedback_too_long", () -> service.requestChanges(
                venture.id(), first.id(), OWNER, "x".repeat(DefaultCrewService.MAXIMUM_FEEDBACK_LENGTH + 1)));
        spend(Optional.of(Money.ofCents(500)));
        assertCode("budget.exhausted", () -> service.requestChanges(venture.id(), first.id(), OWNER, "Refaça"));
        assertThat(status(first)).isEqualTo(RunStatus.AWAITING_REVIEW);
    }

    @Test
    void requestChangesOnApprovedRemovesItFromTheKnowledgeBase() {
        AgentRun first = approved("scout");
        service.requestChanges(venture.id(), first.id(), OWNER, "Refaça");
        assertThat(crew.indexed).isEmpty();
        assertThat(crew.runs.approved(venture.id())).isEmpty();
    }

    @Test
    void requestChangesOnApprovedIsRejectedWhileANewerRevisionIsActive() {
        AgentRun first = approved("scout");
        start("scout");
        assertCode("run.already_active", () -> service.requestChanges(venture.id(), first.id(), OWNER, "Refaça"));
        assertThat(status(first)).isEqualTo(RunStatus.APPROVED);
    }

    @Test
    void retryAfterFailureKeepsThePendingComment() {
        AgentRun first = submitted("scout");
        service.requestChanges(venture.id(), first.id(), OWNER, "Faltou preço");
        fail("scout");
        assertThat(start("scout").feedback()).isEqualTo("Faltou preço");
    }

    @Test
    void changesRequestedDuringIndexingWinAndLeaveNoIndex() {
        AgentRun scout = submitted("scout");
        crew.whileIndexing = () -> service.requestChanges(venture.id(), scout.id(), OWNER, "Refaça");
        assertCode("run.invalid_transition", () -> service.approve(venture.id(), scout.id(), OWNER));
        assertThat(status(scout)).isEqualTo(RunStatus.CHANGES_REQUESTED);
        assertThat(crew.indexed).isEmpty();
    }

    @Test
    void doubleApprovalDuringIndexingKeepsTheIndex() {
        AgentRun scout = submitted("scout");
        crew.whileIndexing = () -> {
            crew.whileIndexing = () -> {};
            service.approve(venture.id(), scout.id(), OWNER);
        };
        service.approve(venture.id(), scout.id(), OWNER);
        assertThat(status(scout)).isEqualTo(RunStatus.APPROVED);
        assertThat(crew.indexed).containsOnlyKeys(scout.id());
        assertThat(crew.eventsOf(scout.id())).containsOnlyOnce(RunEvent.Type.APPROVED);
    }

    @RepeatedTest(30)
    void simultaneousApproveAndRequestChangesEndConsistent() throws Exception {
        AgentRun scout = submitted("scout");
        CyclicBarrier barrier = new CyclicBarrier(2);
        List<Future<Boolean>> results = new ArrayList<>();
        try (ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor()) {
            results.add(pool.submit(attempt(barrier, () -> service.approve(venture.id(), scout.id(), OWNER))));
            results.add(pool.submit(
                    attempt(barrier, () -> service.requestChanges(venture.id(), scout.id(), OWNER, "Refaça"))));
        }
        assertThat(results.get(1).get()).isTrue();
        assertThat(status(scout)).isEqualTo(RunStatus.CHANGES_REQUESTED);
        assertThat(crew.indexed).isEmpty();
        assertThat(crew.runsById.values()).filteredOn(run -> run.status() == RunStatus.QUEUED).hasSize(1);
    }

    @Test
    void cancelOnlyAcceptsQueuedRuns() {
        AgentRun queued = start("scout");
        service.cancel(venture.id(), queued.id(), OWNER);
        assertThat(status(queued)).isEqualTo(RunStatus.CANCELLED);
        AgentRun running = start("scout");
        claim();
        assertCode("run.invalid_transition", () -> service.cancel(venture.id(), running.id(), OWNER));
    }

    @Test
    void revisedInputMakesDependentsOutdatedTransitively() {
        approved("scout");
        approved("market");
        approved("rivals");
        AgentRun verdict = approved("verdict");
        assertThat(outdated()).isEmpty();

        service.approve(venture.id(), submitted("scout").id(), OWNER);
        assertThat(outdated()).containsExactly("market", "rivals", "verdict");
        assertThat(service.run(venture.id(), verdict.id(), OWNER).outdated()).isTrue();

        approved("market");
        approved("rivals");
        assertThat(outdated()).containsExactly("verdict");
        approved("verdict");
        assertThat(outdated()).isEmpty();
    }

    @Test
    void boardTellsWhatIsReadyAndWhatIsMissing() {
        approved("scout");
        start("market");
        List<Station> stations = service.board(venture.id(), OWNER).stations();
        assertThat(stations).extracting(Station::ready).containsExactly(true, false, true, false);
        assertThat(stations.get(3).waitingFor()).containsExactly("Agente market", "Agente rivals");
    }

    @Test
    void boardAndRunReadsDoNotGrowWithTheNumberOfRuns() {
        approved("scout");
        int board = readsOf(() -> service.board(venture.id(), OWNER));
        AgentRun scout = crew.runs.approved(venture.id()).getFirst();
        int detail = readsOf(() -> service.run(venture.id(), scout.id(), OWNER));
        approved("market");
        approved("rivals");
        approved("verdict");
        approved("scout");
        assertThat(readsOf(() -> service.board(venture.id(), OWNER))).isEqualTo(board).isEqualTo(4);
        assertThat(readsOf(() -> service.run(venture.id(), scout.id(), OWNER))).isEqualTo(detail);
    }

    @Test
    void runOfAnotherOwnerOrVentureIsNotFound() {
        AgentRun scout = submitted("scout");
        Venture other = Fixtures.venture(500);
        crew.ventures.insert(other);
        assertThatThrownBy(() -> service.run(venture.id(), scout.id(), UUID.randomUUID()))
                .isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> service.approve(other.id(), scout.id(), OWNER))
                .isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> service.board(venture.id(), UUID.randomUUID()))
                .isInstanceOf(NotFoundException.class);
    }

    private static Callable<Boolean> attempt(CyclicBarrier barrier, Runnable action) {
        return () -> {
            barrier.await();
            try {
                action.run();
                return true;
            } catch (DomainException rejected) {
                return false;
            }
        };
    }

    private AgentRun start(String agentId) {
        return service.start(venture.id(), agentId, OWNER);
    }

    private AgentRun submitted(String agentId) {
        start(agentId);
        return deliver(agentId);
    }

    private AgentRun approved(String agentId) {
        AgentRun run = submitted(agentId);
        service.approve(venture.id(), run.id(), OWNER);
        return run;
    }

    private AgentRun deliver(String agentId) {
        AgentRun claimed = claim();
        assertThat(claimed.agentId()).isEqualTo(agentId);
        crew.transactions.run(() -> {
            crew.runs.finish(claimed.submit(NOW), WORKER);
            crew.deliverables.save(claimed.id(), Fixtures.deliverable(agentId));
        });
        return claimed;
    }

    private void fail(String agentId) {
        AgentRun claimed = claim();
        assertThat(claimed.agentId()).isEqualTo(agentId);
        crew.transactions.run(() -> crew.runs.finish(claimed.fail(StopReason.PROVIDER_ERROR, "x", NOW), WORKER));
    }

    private AgentRun claim() {
        return crew.runs.claimNext(WORKER, NOW, Duration.ofMinutes(1)).orElseThrow();
    }

    private void spend(Optional<Money> cost) {
        crew.ledger.record(
                new LlmCall(venture.id(), UUID.randomUUID(), "modelo", TokenUsage.NONE, cost, "end_turn", NOW));
    }

    private RunStatus status(AgentRun run) {
        return crew.runsById.get(run.id()).status();
    }

    private List<String> outdated() {
        return service.board(venture.id(), OWNER).stations().stream()
                .filter(Station::outdated)
                .map(station -> station.agent().id())
                .toList();
    }

    private int readsOf(Runnable action) {
        int before = crew.reads.get();
        action.run();
        return crew.reads.get() - before;
    }

    private static List<String> agents(List<AgentRun> runs) {
        return runs.stream().map(AgentRun::agentId).toList();
    }

    private static void assertCode(String code, ThrowingCallable action) {
        assertThatThrownBy(action)
                .isInstanceOfSatisfying(DomainException.class, e -> assertThat(e.code()).isEqualTo(code));
    }
}
