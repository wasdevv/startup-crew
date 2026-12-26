package dev.wasdevv.crew.application;

import dev.wasdevv.crew.application.knowledge.KnowledgeService;
import dev.wasdevv.crew.application.port.CostLedger;
import dev.wasdevv.crew.application.port.DeliverableRepository;
import dev.wasdevv.crew.application.port.KnowledgeRepository.ChunkHit;
import dev.wasdevv.crew.application.port.LlmCall;
import dev.wasdevv.crew.application.port.Page;
import dev.wasdevv.crew.application.port.ReportedCost;
import dev.wasdevv.crew.application.port.RunEvent;
import dev.wasdevv.crew.application.port.RunEvents;
import dev.wasdevv.crew.application.port.RunRepository;
import dev.wasdevv.crew.application.port.RunSummary;
import dev.wasdevv.crew.application.port.SourceRepository;
import dev.wasdevv.crew.application.port.Transactions;
import dev.wasdevv.crew.application.port.UncostedCall;
import dev.wasdevv.crew.application.port.VentureOverview;
import dev.wasdevv.crew.application.port.VentureRepository;
import dev.wasdevv.crew.domain.cost.Money;
import dev.wasdevv.crew.domain.deliverable.Deliverable;
import dev.wasdevv.crew.domain.knowledge.KnowledgeDocument;
import dev.wasdevv.crew.domain.run.AgentRun;
import dev.wasdevv.crew.domain.run.RunStatus;
import dev.wasdevv.crew.domain.source.Source;
import dev.wasdevv.crew.domain.venture.Venture;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.IntStream;

public final class InMemoryCrew {

    public final Map<UUID, Venture> venturesById = new ConcurrentHashMap<>();
    public final Map<UUID, AgentRun> runsById = new ConcurrentHashMap<>();
    public final Map<UUID, Lease> leases = new ConcurrentHashMap<>();
    public final Map<UUID, Deliverable> deliverablesByRun = new ConcurrentHashMap<>();
    public final Map<UUID, List<Source>> sourcesByRun = new ConcurrentHashMap<>();
    public final Map<UUID, Deliverable> indexed = new ConcurrentHashMap<>();
    public final List<RunEvent> published = new CopyOnWriteArrayList<>();
    public final List<LlmCall> calls = new CopyOnWriteArrayList<>();
    public final Map<Long, ReportedCost> reports = new ConcurrentHashMap<>();
    public final AtomicInteger reads = new AtomicInteger();
    public volatile Runnable whileIndexing = () -> {};
    public volatile List<ChunkHit> hits = List.of();
    public volatile int overviewPage;
    public volatile int overviewSize;

    private final ReentrantLock lock = new ReentrantLock();

    public record Lease(String owner, Instant until) {}

    public final Transactions transactions = new Transactions() {
        @Override
        public <T> T inTransaction(Supplier<T> work) {
            lock.lock();
            Runnable rollback = lock.getHoldCount() == 1 ? snapshot() : () -> {};
            try {
                return work.get();
            } catch (RuntimeException | Error failure) {
                rollback.run();
                throw failure;
            } finally {
                lock.unlock();
            }
        }
    };

    public final VentureRepository ventures = new VentureRepository() {
        @Override
        public void insert(Venture venture) {
            venturesById.put(venture.id(), venture);
        }

        @Override
        public void update(Venture venture) {
            venturesById.put(venture.id(), venture);
        }

        @Override
        public Optional<Venture> find(UUID id) {
            reads.incrementAndGet();
            return Optional.ofNullable(venturesById.get(id));
        }

        @Override
        public Optional<Venture> findOwned(UUID id, UUID ownerId) {
            return find(id).filter(venture -> venture.ownerId().equals(ownerId));
        }

        @Override
        public Optional<Venture> lockOwned(UUID id, UUID ownerId) {
            requireTransaction();
            return findOwned(id, ownerId);
        }

        @Override
        public Page<VentureOverview> overview(UUID ownerId, int page, int size) {
            overviewPage = page;
            overviewSize = size;
            return new Page<>(List.of(), page, size, 0);
        }
    };

    public final RunRepository runs = new RunRepository() {
        @Override
        public void insert(AgentRun run) {
            requireTransaction();
            store(run);
        }

        @Override
        public boolean update(AgentRun run, String expectedStatus) {
            requireTransaction();
            if (!runsById.get(run.id()).status().name().equals(expectedStatus)) {
                return false;
            }
            store(run);
            return true;
        }

        @Override
        public Optional<AgentRun> find(UUID id) {
            reads.incrementAndGet();
            return Optional.ofNullable(runsById.get(id));
        }

        @Override
        public Optional<AgentRun> findInVenture(UUID id, UUID ventureId) {
            return find(id).filter(run -> run.ventureId().equals(ventureId));
        }

        @Override
        public List<RunSummary> latestByAgent(UUID ventureId) {
            reads.incrementAndGet();
            return runsById.values().stream()
                    .filter(run -> run.ventureId().equals(ventureId))
                    .filter(run -> run.revision() + 1 == nextRevision(ventureId, run.agentId()))
                    .map(InMemoryCrew::summary)
                    .toList();
        }

        @Override
        public List<RunSummary> history(UUID ventureId, String agentId) {
            reads.incrementAndGet();
            return runsById.values().stream()
                    .filter(run -> run.ventureId().equals(ventureId) && run.agentId().equals(agentId))
                    .sorted(Comparator.comparingInt(AgentRun::revision).reversed())
                    .map(InMemoryCrew::summary)
                    .toList();
        }

        @Override
        public List<AgentRun> approved(UUID ventureId) {
            reads.incrementAndGet();
            return runsById.values().stream()
                    .filter(run -> run.ventureId().equals(ventureId) && run.status() == RunStatus.APPROVED)
                    .toList();
        }

        @Override
        public int nextRevision(UUID ventureId, String agentId) {
            return 1 + runsById.values().stream()
                    .filter(run -> run.ventureId().equals(ventureId) && run.agentId().equals(agentId))
                    .mapToInt(AgentRun::revision)
                    .max()
                    .orElse(0);
        }

        @Override
        public Optional<AgentRun> claimNext(String workerId, Instant now, Duration lease) {
            return transactions.inTransaction(() -> runsById.values().stream()
                    .filter(run -> run.status() == RunStatus.QUEUED)
                    .min(Comparator.comparing(AgentRun::createdAt))
                    .map(run -> {
                        AgentRun claimed = run.start(now);
                        store(claimed);
                        leases.put(run.id(), new Lease(workerId, now.plus(lease)));
                        return claimed;
                    }));
        }

        @Override
        public boolean renewLease(UUID runId, String workerId, Instant now, Duration lease) {
            if (!owns(runId, workerId)) {
                return false;
            }
            leases.put(runId, new Lease(workerId, now.plus(lease)));
            return true;
        }

        @Override
        public boolean finish(AgentRun run, String workerId) {
            requireTransaction();
            if (!owns(run.id(), workerId)) {
                return false;
            }
            store(run);
            leases.remove(run.id());
            return true;
        }

        @Override
        public boolean interrupt(AgentRun run, Instant now) {
            requireTransaction();
            Lease lease = leases.get(run.id());
            if (lease == null || !lease.until().isBefore(now)) {
                return false;
            }
            store(run);
            leases.remove(run.id());
            return true;
        }

        @Override
        public List<AgentRun> expired(Instant now, int limit) {
            return leases.entrySet().stream()
                    .filter(entry -> entry.getValue().until().isBefore(now))
                    .map(entry -> runsById.get(entry.getKey()))
                    .limit(limit)
                    .toList();
        }
    };

    public final DeliverableRepository deliverables = new DeliverableRepository() {
        @Override
        public void save(UUID runId, Deliverable deliverable) {
            requireTransaction();
            deliverablesByRun.put(runId, deliverable);
        }

        @Override
        public Optional<Deliverable> find(UUID runId) {
            reads.incrementAndGet();
            return Optional.ofNullable(deliverablesByRun.get(runId));
        }

        @Override
        public Map<UUID, Deliverable> findAll(Collection<UUID> runIds) {
            reads.incrementAndGet();
            Map<UUID, Deliverable> found = new ConcurrentHashMap<>(deliverablesByRun);
            found.keySet().retainAll(runIds);
            return found;
        }
    };

    public final SourceRepository sources = new SourceRepository() {
        @Override
        public void saveAll(UUID runId, List<Source> sources) {
            requireTransaction();
            sourcesByRun.put(runId, sources);
        }

        @Override
        public List<Source> findByRun(UUID runId) {
            reads.incrementAndGet();
            return sourcesByRun.getOrDefault(runId, List.of());
        }
    };

    public final RunEvents events = new RunEvents() {
        @Override
        public void publish(UUID ventureId, UUID runId, RunEvent.Type type, String detail) {
            requireTransaction();
            published.add(new RunEvent(published.size() + 1, ventureId, runId, type, detail, Instant.EPOCH));
        }

        @Override
        public List<RunEvent> after(UUID ventureId, long sequence, int limit) {
            return List.of();
        }

        @Override
        public List<RunEvent> ofRun(UUID runId) {
            reads.incrementAndGet();
            return published.stream().filter(event -> event.runId().equals(runId)).toList();
        }

        @Override
        public AutoCloseable subscribe(UUID ventureId, Consumer<RunEvent> listener) {
            return () -> {};
        }
    };

    public final CostLedger ledger = new CostLedger() {
        @Override
        public void record(LlmCall call) {
            calls.add(call);
        }

        @Override
        public Spending ofVenture(UUID ventureId) {
            reads.incrementAndGet();
            List<LlmCall> own = calls.stream().filter(call -> call.ventureId().equals(ventureId)).toList();
            Money measured = own.stream().flatMap(call -> call.cost().stream()).reduce(Money.ZERO, Money::plus);
            List<UncostedCall> uncosted = uncosted(ventureId, Integer.MAX_VALUE);
            Money known = uncosted.stream()
                    .flatMap(call -> call.report().stream())
                    .map(ReportedCost::value)
                    .reduce(measured, Money::plus);
            return new Spending(
                    known,
                    uncosted.stream().anyMatch(call -> call.report().isEmpty()),
                    uncosted.stream().anyMatch(call -> call.report().isPresent()));
        }

        @Override
        public List<UncostedCall> uncosted(UUID ventureId, int limit) {
            return IntStream.range(0, calls.size())
                    .filter(index -> calls.get(index).ventureId().equals(ventureId))
                    .filter(index -> calls.get(index).cost().isEmpty())
                    .mapToObj(this::uncosted)
                    .limit(limit)
                    .toList();
        }

        @Override
        public Optional<UncostedCall> findUncosted(UUID ventureId, long callId) {
            return uncosted(ventureId, Integer.MAX_VALUE).stream()
                    .filter(call -> call.id() == callId)
                    .findFirst();
        }

        @Override
        public boolean report(UUID ventureId, long callId, ReportedCost cost) {
            requireTransaction();
            return reports.putIfAbsent(callId, cost) == null;
        }

        private UncostedCall uncosted(int index) {
            LlmCall call = calls.get(index);
            AgentRun run = runsById.get(call.runId());
            return new UncostedCall(
                    index,
                    call.runId(),
                    run == null ? "removed" : run.agentId(),
                    run == null ? 1 : run.revision(),
                    call.model(),
                    call.at(),
                    Optional.ofNullable(reports.get((long) index)));
        }
    };

    public final KnowledgeService knowledge = new KnowledgeService() {
        @Override
        public KnowledgeDocument upload(UUID ventureId, UUID ownerId, String fileName, byte[] content) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<KnowledgeDocument> list(UUID ventureId, UUID ownerId) {
            return List.of();
        }

        @Override
        public void delete(UUID ventureId, UUID ownerId, UUID documentId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void indexDeliverable(UUID ventureId, UUID runId, String agentName, Deliverable deliverable) {
            if (lock.isHeldByCurrentThread()) {
                throw new AssertionError("Indexação dentro de transação");
            }
            whileIndexing.run();
            indexed.put(runId, deliverable);
        }

        @Override
        public void removeDeliverable(UUID runId) {
            requireTransaction();
            indexed.remove(runId);
        }

        @Override
        public List<ChunkHit> search(UUID ventureId, String query) {
            return hits;
        }
    };

    public List<RunEvent.Type> eventsOf(UUID runId) {
        return published.stream()
                .filter(event -> event.runId().equals(runId))
                .map(RunEvent::type)
                .toList();
    }

    private boolean owns(UUID runId, String workerId) {
        Lease lease = leases.get(runId);
        return lease != null
                && lease.owner().equals(workerId)
                && runsById.get(runId).status() == RunStatus.RUNNING;
    }

    private void store(AgentRun run) {
        List<AgentRun> others = runsById.values().stream()
                .filter(other -> !other.id().equals(run.id()))
                .filter(other -> other.ventureId().equals(run.ventureId()) && other.agentId().equals(run.agentId()))
                .toList();
        if (run.status().isActive() && others.stream().anyMatch(other -> other.status().isActive())) {
            throw new AssertionError("Duas execuções ativas de " + run.agentId());
        }
        if (run.status() == RunStatus.APPROVED
                && others.stream().anyMatch(other -> other.status() == RunStatus.APPROVED)) {
            throw new AssertionError("Duas execuções aprovadas de " + run.agentId());
        }
        runsById.put(run.id(), run);
    }

    private void requireTransaction() {
        if (!lock.isHeldByCurrentThread()) {
            throw new AssertionError("Escrita fora de transação");
        }
    }

    private Runnable snapshot() {
        Map<UUID, AgentRun> runsBefore = Map.copyOf(runsById);
        Map<UUID, Lease> leasesBefore = Map.copyOf(leases);
        Map<UUID, Deliverable> deliverablesBefore = Map.copyOf(deliverablesByRun);
        Map<UUID, List<Source>> sourcesBefore = Map.copyOf(sourcesByRun);
        Map<UUID, Deliverable> indexedBefore = Map.copyOf(indexed);
        List<RunEvent> publishedBefore = new ArrayList<>(published);
        return () -> {
            restore(runsById, runsBefore);
            restore(leases, leasesBefore);
            restore(deliverablesByRun, deliverablesBefore);
            restore(sourcesByRun, sourcesBefore);
            restore(indexed, indexedBefore);
            published.clear();
            published.addAll(publishedBefore);
        };
    }

    private static <T> void restore(Map<UUID, T> target, Map<UUID, T> before) {
        target.clear();
        target.putAll(before);
    }

    private static RunSummary summary(AgentRun run) {
        return new RunSummary(run, Money.ZERO, false, false, 0, 0);
    }
}
