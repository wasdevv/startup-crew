package dev.wasdevv.crew.infrastructure.knowledge;

import static org.assertj.core.api.Assertions.assertThat;

import dev.wasdevv.crew.application.knowledge.DefaultKnowledgeService;
import dev.wasdevv.crew.application.knowledge.KnowledgeSettings;
import dev.wasdevv.crew.application.port.EmbeddingProvider;
import dev.wasdevv.crew.application.port.KnowledgeRepository.ChunkHit;
import dev.wasdevv.crew.application.port.KnowledgeRepository.EmbeddedChunk;
import dev.wasdevv.crew.application.port.Page;
import dev.wasdevv.crew.application.port.Transactions;
import dev.wasdevv.crew.application.port.VentureOverview;
import dev.wasdevv.crew.application.port.VentureRepository;
import dev.wasdevv.crew.domain.cost.Money;
import dev.wasdevv.crew.domain.deliverable.Deliverable;
import dev.wasdevv.crew.domain.knowledge.Chunk;
import dev.wasdevv.crew.domain.knowledge.DocumentOrigin;
import dev.wasdevv.crew.domain.knowledge.KnowledgeDocument;
import dev.wasdevv.crew.domain.venture.Venture;
import dev.wasdevv.crew.infrastructure.testing.TestDatabase;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.IntFunction;
import java.util.function.Supplier;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

@EnabledIfEnvironmentVariable(named = TestDatabase.URL_VARIABLE, matches = ".+")
class JdbcKnowledgeRepositoryIT {

    private static final int THREADS = 8;

    private final EmbeddingProvider embeddings = new HashingEmbeddingProvider();
    private Transactions transactions;
    private TestDatabase database;
    private JdbcKnowledgeRepository repository;
    private DefaultKnowledgeService service;
    private UUID owner;
    private UUID venture;

    @BeforeEach
    void prepare() {
        database = TestDatabase.clean();
        repository = new JdbcKnowledgeRepository(
                new JdbcTemplate(database.dataSource()), new SearchThresholds(0.12, 0.6));
        transactions = new TestTransactions(new TransactionTemplate(database.transactionManager()));
        service = new DefaultKnowledgeService(
                new AnyVenture(),
                repository,
                new DocumentTextExtractor(10, 1_000_000),
                embeddings,
                transactions,
                Clock.systemUTC(),
                new KnowledgeSettings(1_000_000, 300, 50, 1000, 5));
        owner = database.seedUser();
        venture = database.seedVenture(owner);
    }

    @Test
    void storesAndReadsBackTheDocument() {
        KnowledgeDocument saved = upload(venture, "plano.md", "# Mercado\nO mercado de padarias cresce.");

        assertThat(service.list(venture, owner)).containsExactly(saved);
        ChunkHit hit = service.search(venture, "mercado de padarias").getFirst();
        assertThat(hit.document()).isEqualTo(saved);
        assertThat(hit.chunk()).isEqualTo(new Chunk(0, "Mercado", "Mercado\n\nO mercado de padarias cresce."));
        assertThat(hit.similarity()).isBetween(0.12, 1.0);
    }

    @Test
    void ranksTheTextFoundByBothSearchesFirst() {
        upload(venture, "a.txt", "O preço da assinatura mensal é de quinze reais para retirar pão sem fila.");
        upload(venture, "b.txt", "A assinatura do contrato de aluguel vence em março.");
        upload(venture, "c.txt", "Férias coletivas do gestor em janeiro.");

        List<ChunkHit> hits = service.search(venture, "preço da assinatura mensal");

        assertThat(hits.getFirst().document().name()).isEqualTo("a.txt");
        assertThat(hits).extracting(hit -> hit.document().name()).doesNotContain("c.txt");
    }

    @Test
    void findsInflectedWordsThatTheVectorMisses() {
        upload(venture, "a.txt", "Entrevistamos clientes que reclamaram bastante da demora.");

        List<ChunkHit> hits = service.search(venture, "entrevistar reclamar");

        assertThat(hits).hasSize(1);
        assertThat(hits.getFirst().similarity()).isLessThan(0.12);
    }

    @Test
    void returnsNothingWhenNothingIsRelevant() {
        upload(venture, "a.txt", "A receita da padaria cresceu no trimestre, segundo o relatório interno de vendas.");

        assertThat(service.search(venture, "receita de bolo de chocolate com cobertura")).isEmpty();
        assertThat(service.search(venture, "servidor kubernetes")).isEmpty();
        assertThat(service.search(venture, "de para com")).isEmpty();
        assertThat(service.search(venture, "???")).isEmpty();
    }

    @Test
    void acceptsQueriesWithOperatorsAndQuotes() {
        upload(venture, "a.txt", "O preço do pão subiu.");

        for (String query : List.of("preço' | !('pão", "\\'preço\\ & pão:*", "a/b?x=1&y='2' <-> pão", "\"preço pão")) {
            assertThat(service.search(venture, query)).as(query).isNotNull();
        }
    }

    @Test
    void neverCrossesVentures() {
        UUID other = database.seedVenture(owner);
        for (int index = 0; index < 60; index++) {
            upload(other, "n" + index + ".txt", "mercado de padarias número " + index);
        }
        KnowledgeDocument own = upload(venture, "meu.txt", "Notas gerais sobre o mercado e as padarias do bairro.");

        assertThat(service.search(venture, "mercado de padarias"))
                .extracting(hit -> hit.document().id())
                .containsExactly(own.id());
        assertThat(repository.delete(other, own.id())).isFalse();
        assertThat(repository.delete(venture, own.id())).isTrue();
    }

    @Test
    void neverComparesVectorsOfDifferentModels() {
        upload(venture, "a.txt", "O mercado de padarias cresce.");
        float[] query = embeddings.embedQuery("mercado de padarias");

        assertThat(repository.search(venture, "outro-modelo", query, "mercado de padarias", 5)).isEmpty();
        assertThat(repository.search(venture, embeddings.model(), query, "mercado de padarias", 5)).hasSize(1);
    }

    @Test
    void showsADeliverableOnlyWhileItsRunIsApproved() {
        UUID run = database.seedRun(venture, "market", 1, "AWAITING_REVIEW");
        service.indexDeliverable(venture, run, "Mercado", deliverable("O mercado de padarias cresce."));
        assertThat(service.search(venture, "mercado de padarias")).isEmpty();

        changeStatus(run, "APPROVED");
        assertThat(service.search(venture, "mercado de padarias")).hasSize(1);

        changeStatus(run, "CHANGES_REQUESTED");
        assertThat(service.search(venture, "mercado de padarias")).isEmpty();

        service.removeDeliverable(run);
        service.removeDeliverable(run);
        assertThat(rows("documents")).isZero();
        assertThat(rows("document_chunks")).isZero();
    }

    @Test
    void indexesEqualContentOfDifferentRuns() {
        Deliverable same = deliverable("O mercado de padarias cresce.");
        service.indexDeliverable(venture, database.seedRun(venture, "market", 1, "CHANGES_REQUESTED"), "Mercado", same);
        service.indexDeliverable(venture, database.seedRun(venture, "market", 2, "APPROVED"), "Mercado", same);
        service.indexDeliverable(venture, database.seedRun(venture, "rival", 1, "APPROVED"), "Mercado", same);

        assertThat(rows("documents")).isEqualTo(3);
        assertThat(service.search(venture, "mercado de padarias")).hasSize(2);
    }

    @Test
    void keepsOneDocumentWhenTheSameFileArrivesTogether() throws Exception {
        List<KnowledgeDocument> results =
                together(index -> upload(venture, "copia" + index + ".txt", "O mercado de padarias cresce."));

        assertThat(results).extracting(KnowledgeDocument::id).containsOnly(results.getFirst().id());
        assertThat(rows("documents")).isEqualTo(1);
        assertThat(rows("document_chunks")).isEqualTo(1);
    }

    @Test
    void keepsOneIndexWhenTheSameRunIsIndexedTogether() throws Exception {
        UUID run = database.seedRun(venture, "market", 1, "APPROVED");

        together(index -> {
            service.indexDeliverable(venture, run, "Mercado", deliverable("Conteúdo " + index % 2));
            return index;
        });

        assertThat(rows("documents")).isEqualTo(1);
        assertThat(rows("document_chunks")).isEqualTo(1);
    }

    @Test
    void removesAndIndexesTheSameRunTogetherWithoutDeadlock() throws Exception {
        UUID run = database.seedRun(venture, "market", 1, "APPROVED");
        service.indexDeliverable(venture, run, "Mercado", deliverable("Conteúdo inicial"));

        for (int round = 0; round < 10; round++) {
            int current = round;
            together(index -> {
                if (index % 2 == 0) {
                    service.indexDeliverable(venture, run, "Mercado", deliverable("Conteúdo " + current + index));
                } else {
                    transactions.run(() -> {
                        database.jdbc().sql("SELECT id FROM ventures WHERE id = :id FOR UPDATE")
                                .param("id", venture)
                                .query(UUID.class)
                                .single();
                        service.removeDeliverable(run);
                    });
                }
                return index;
            });
        }

        assertThat(rows("documents")).isLessThanOrEqualTo(1);
    }

    @Test
    void theNumberOfQueriesDoesNotGrowWithTheData() {
        save(1);
        assertThat(count(() -> repository.list(venture))).isEqualTo(1);
        assertThat(count(() -> service.search(venture, "mercado de padarias"))).isEqualTo(1);
        assertThat(count(() -> save(1))).isEqualTo(2);
        for (int index = 0; index < 30; index++) {
            save(5);
        }

        assertThat(count(() -> repository.list(venture))).isEqualTo(1);
        assertThat(count(() -> service.search(venture, "mercado de padarias"))).isEqualTo(1);
        assertThat(count(() -> save(150))).isEqualTo(2);
    }

    private void save(int chunks) {
        float[] vector = embeddings.embedQuery("mercado de padarias");
        List<EmbeddedChunk> embedded = IntStream.range(0, chunks)
                .mapToObj(index -> new EmbeddedChunk(
                        new Chunk(index, "texto", "mercado de padarias " + index), embeddings.model(), vector))
                .toList();
        UUID id = UUID.randomUUID();
        KnowledgeDocument document = new KnowledgeDocument(
                id, venture, null, DocumentOrigin.UPLOAD, "a.txt", id.toString(), chunks, Instant.now());
        assertThat(repository.save(document, embedded)).isTrue();
    }

    private int count(Runnable work) {
        return database.queries().count(work);
    }

    private void changeStatus(UUID run, String status) {
        database.jdbc().sql("UPDATE agent_runs SET status = :status WHERE id = :id")
                .param("status", status)
                .param("id", run)
                .update();
    }

    private KnowledgeDocument upload(UUID target, String name, String text) {
        return service.upload(target, owner, name, text.getBytes(StandardCharsets.UTF_8));
    }

    private long rows(String table) {
        return database.jdbc().sql("SELECT count(*) FROM " + table).query(Long.class).single();
    }

    private static Deliverable deliverable(String summary) {
        return new Deliverable("Título", summary, null, List.of(), List.of(), List.of(), List.of());
    }

    private static <T> List<T> together(IntFunction<T> work) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService threads = Executors.newFixedThreadPool(THREADS)) {
            List<Future<T>> pending = new ArrayList<>();
            for (int index = 0; index < THREADS; index++) {
                int current = index;
                pending.add(threads.submit(() -> {
                    start.await();
                    return work.apply(current);
                }));
            }
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> result : pending) {
                results.add(result.get());
            }
            return results;
        }
    }

    private record TestTransactions(TransactionTemplate template) implements Transactions {

        @Override
        public <T> T inTransaction(Supplier<T> work) {
            return template.execute(status -> work.get());
        }
    }

    private static final class AnyVenture implements VentureRepository {

        @Override
        public Optional<Venture> findOwned(UUID id, UUID ownerId) {
            return Optional.of(new Venture(id, ownerId, "Ideia", "Descrição", "", new Money(1), "", Instant.EPOCH));
        }

        @Override
        public void insert(Venture venture) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void update(Venture venture) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<Venture> find(UUID id) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<Venture> lockOwned(UUID id, UUID ownerId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Page<VentureOverview> overview(UUID ownerId, int page, int size) {
            throw new UnsupportedOperationException();
        }
    }
}
