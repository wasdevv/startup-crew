package dev.wasdevv.crew.application.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import dev.wasdevv.crew.application.NotFoundException;
import dev.wasdevv.crew.application.port.EmbeddingProvider;
import dev.wasdevv.crew.application.port.KnowledgeRepository;
import dev.wasdevv.crew.application.port.Page;
import dev.wasdevv.crew.application.port.TextExtractor.ExtractedSection;
import dev.wasdevv.crew.application.port.Transactions;
import dev.wasdevv.crew.application.port.VentureOverview;
import dev.wasdevv.crew.application.port.VentureRepository;
import dev.wasdevv.crew.domain.DomainException;
import dev.wasdevv.crew.domain.cost.Money;
import dev.wasdevv.crew.domain.deliverable.Claim;
import dev.wasdevv.crew.domain.deliverable.ClaimKind;
import dev.wasdevv.crew.domain.deliverable.Decision;
import dev.wasdevv.crew.domain.deliverable.Deliverable;
import dev.wasdevv.crew.domain.deliverable.Metric;
import dev.wasdevv.crew.domain.deliverable.Section;
import dev.wasdevv.crew.domain.knowledge.DocumentOrigin;
import dev.wasdevv.crew.domain.knowledge.KnowledgeDocument;
import dev.wasdevv.crew.domain.venture.Venture;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

class DefaultKnowledgeServiceTest {

    private static final UUID VENTURE = UUID.randomUUID();
    private static final UUID OWNER = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2026-12-26T12:00:00Z");
    private static final byte[] TEXT = bytes("O mercado cresceu. A padaria vende mais.");

    private final FakeDocuments documents = new FakeDocuments();
    private final FakeTransactions transactions = new FakeTransactions();
    private final FakeEmbeddings embeddings = new FakeEmbeddings();
    private final DefaultKnowledgeService service = new DefaultKnowledgeService(
            new FakeVentures(),
            documents,
            (name, content) -> List.of(new ExtractedSection("texto", new String(content, StandardCharsets.UTF_8))),
            embeddings,
            transactions,
            Clock.fixed(NOW, ZoneOffset.UTC),
            new KnowledgeSettings(1000, 100, 20, 5, 4));

    @Test
    void indexesAnUploadedFile() {
        KnowledgeDocument document = service.upload(VENTURE, OWNER, "C:\\docs\\Plano de negócio.TXT", TEXT);

        assertThat(document.name()).isEqualTo("Plano de negócio.txt");
        assertThat(document.origin()).isEqualTo(DocumentOrigin.UPLOAD);
        assertThat(document.chunkCount()).isEqualTo(1);
        assertThat(document.createdAt()).isEqualTo(NOW);
        assertThat(service.list(VENTURE, OWNER)).containsExactly(document);
    }

    @Test
    void returnsTheExistingDocumentForTheSameContent() {
        KnowledgeDocument first = service.upload(VENTURE, OWNER, "a.txt", TEXT);

        assertThat(service.upload(VENTURE, OWNER, "b.txt", TEXT)).isEqualTo(first);
        assertThat(embeddings.calls).isEqualTo(1);
    }

    @Test
    void returnsTheWinnerWhenAnotherUploadSavesFirst() {
        KnowledgeDocument[] winner = new KnowledgeDocument[1];
        embeddings.afterEmbedding = () -> {
            embeddings.afterEmbedding = () -> {};
            winner[0] = service.upload(VENTURE, OWNER, "a.txt", TEXT);
        };

        assertThat(service.upload(VENTURE, OWNER, "b.txt", TEXT)).isEqualTo(winner[0]);
        assertThat(documents.saved).hasSize(1);
    }

    @Test
    void indexesAgainAfterTheEmbeddingModelChanges() {
        service.upload(VENTURE, OWNER, "a.txt", TEXT);
        embeddings.model = "other";

        service.upload(VENTURE, OWNER, "a.txt", TEXT);

        assertThat(documents.saved).hasSize(2);
    }

    @Test
    void hidesVenturesOfOtherPeople() {
        UUID stranger = UUID.randomUUID();
        UUID document = UUID.randomUUID();

        assertThatThrownBy(() -> service.upload(VENTURE, stranger, "a.txt", TEXT))
                .isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> service.list(VENTURE, stranger)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> service.delete(VENTURE, stranger, document)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> service.delete(VENTURE, OWNER, document)).isInstanceOf(NotFoundException.class);
        assertThat(embeddings.calls).isZero();
    }

    @Test
    void checksTheContentAndNotOnlyTheExtension() {
        assertRefused("programa.exe", TEXT, "knowledge.unsupported_type");
        assertRefused("sem-extensao", TEXT, "knowledge.unsupported_type");
        assertRefused("falso.pdf", TEXT, "knowledge.content_mismatch");
        assertRefused("falso.txt", bytes("%PDF-1.7 conteúdo"), "knowledge.content_mismatch");
        assertRefused("binario.md", new byte[] {'P', 'K', 3, 4, 0, 0}, "knowledge.content_mismatch");
        assertRefused("vazio.txt", new byte[0], "knowledge.empty_file");
        assertRefused("grande.txt", new byte[1001], "knowledge.file_too_large");
        assertRefused("espacos.txt", bytes(" \n "), "knowledge.no_text");
        assertRefused("longo.txt", bytes("palavra ".repeat(120)), "knowledge.too_long");
    }

    @Test
    void sanitizesNames() {
        assertThat(service.upload(VENTURE, OWNER, "../../etc/a\u202Eb\r\n<c>.md", bytes("um")).name())
                .isEqualTo("a b _c_.md");
        assertThat(service.upload(VENTURE, OWNER, ".txt", bytes("dois")).name()).isEqualTo("documento.txt");
        assertThat(service.upload(VENTURE, OWNER, "x".repeat(500) + ".txt", bytes("três")).name())
                .hasSize(120)
                .endsWith(".txt");
    }

    @Test
    void replacesTheIndexOfTheSameRunOnly() {
        UUID run = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        service.indexDeliverable(VENTURE, run, "Mercado", deliverable("Versão um"));
        service.indexDeliverable(VENTURE, other, "Mercado", deliverable("Versão um"));
        service.indexDeliverable(VENTURE, run, "Mercado", deliverable("Versão um"));
        assertThat(embeddings.calls).isEqualTo(2);

        service.indexDeliverable(VENTURE, run, "Mercado", deliverable("Versão dois"));

        assertThat(documents.saved.keySet())
                .extracting(KnowledgeDocument::runId, KnowledgeDocument::name)
                .containsExactlyInAnyOrder(tuple(other, "Mercado: Versão um"), tuple(run, "Mercado: Versão dois"));

        service.removeDeliverable(run);
        service.removeDeliverable(run);
        assertThat(documents.saved.keySet()).extracting(KnowledgeDocument::runId).containsExactly(other);
    }

    @Test
    void keepsUnprovenFactsLabelled() {
        service.indexDeliverable(VENTURE, UUID.randomUUID(), "Mercado", deliverable("Tamanho"));

        List<String> texts = documents.saved.values().iterator().next().stream()
                .map(embedded -> embedded.chunk().location() + " | " + embedded.chunk().text())
                .toList();

        assertThat(texts).containsExactly(
                "Resumo | Tamanho\n\nResumo curto.\n\nDecisão: não seguir.",
                "Público | Padarias de bairro.",
                "Métricas | Mercado: R$ 10 mi (estimativa)",
                "Afirmações | Não comprovado: O setor cresce 10%.",
                "Perguntas em aberto | Quem paga?");
    }

    @Test
    void searchesWithTheCurrentModelAndSkipsBlankQueries() {
        assertThat(service.search(VENTURE, " \n ")).isEmpty();
        assertThat(service.search(VENTURE, null)).isEmpty();
        assertThat(documents.lastSearch).isNull();

        service.search(VENTURE, "a".repeat(5000));

        assertThat(documents.lastSearch).isEqualTo("fake|1000|4");
    }

    private void assertRefused(String name, byte[] content, String code) {
        assertThatThrownBy(() -> service.upload(VENTURE, OWNER, name, content))
                .isInstanceOfSatisfying(DomainException.class, error -> assertThat(error.code()).isEqualTo(code));
        assertThat(documents.saved).isEmpty();
    }

    private static Deliverable deliverable(String title) {
        return new Deliverable(
                title,
                "Resumo curto.",
                Decision.NO_GO,
                List.of(new Section("Público", "Padarias de bairro.")),
                List.of(new Metric("Mercado", "R$ 10 mi", "estimativa")),
                List.of(new Claim("O setor cresce 10%.", ClaimKind.FACT, List.of())),
                List.of("Quem paga?"));
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private final class FakeEmbeddings implements EmbeddingProvider {

        private String model = "fake";
        private Runnable afterEmbedding = () -> {};
        private int calls;

        @Override
        public String model() {
            return model;
        }

        @Override
        public List<float[]> embedDocuments(List<String> texts) {
            assertThat(transactions.open).isFalse();
            calls++;
            afterEmbedding.run();
            return texts.stream().map(text -> new float[DIMENSIONS]).toList();
        }

        @Override
        public float[] embedQuery(String text) {
            return new float[DIMENSIONS];
        }
    }

    private static final class FakeTransactions implements Transactions {

        private boolean open;

        @Override
        public <T> T inTransaction(Supplier<T> work) {
            open = true;
            try {
                return work.get();
            } finally {
                open = false;
            }
        }
    }

    private final class FakeDocuments implements KnowledgeRepository {

        private final Map<KnowledgeDocument, List<EmbeddedChunk>> saved = new LinkedHashMap<>();
        private String lastSearch;

        @Override
        public boolean save(KnowledgeDocument document, List<EmbeddedChunk> chunks) {
            assertThat(transactions.open).isTrue();
            boolean taken = saved.keySet().stream().anyMatch(existing ->
                    existing.contentHash().equals(document.contentHash())
                            || existing.runId() != null && existing.runId().equals(document.runId()));
            if (!taken) {
                saved.put(document, chunks);
            }
            return !taken;
        }

        @Override
        public void replaceByRun(KnowledgeDocument document, List<EmbeddedChunk> chunks) {
            deleteByRun(document.runId());
            assertThat(save(document, chunks)).isTrue();
        }

        @Override
        public Optional<KnowledgeDocument> findByHash(UUID ventureId, String contentHash) {
            return saved.keySet().stream().filter(document -> document.contentHash().equals(contentHash)).findFirst();
        }

        @Override
        public List<KnowledgeDocument> list(UUID ventureId) {
            return List.copyOf(saved.keySet());
        }

        @Override
        public boolean delete(UUID ventureId, UUID documentId) {
            return saved.keySet().removeIf(document -> document.id().equals(documentId));
        }

        @Override
        public void deleteByRun(UUID runId) {
            saved.keySet().removeIf(document -> runId.equals(document.runId()));
        }

        @Override
        public List<ChunkHit> search(UUID ventureId, String embeddingModel, float[] query, String text, int limit) {
            lastSearch = embeddingModel + "|" + text.length() + "|" + limit;
            return List.of();
        }
    }

    private static final class FakeVentures implements VentureRepository {

        @Override
        public Optional<Venture> findOwned(UUID id, UUID ownerId) {
            return id.equals(VENTURE) && ownerId.equals(OWNER)
                    ? Optional.of(new Venture(id, ownerId, "Ideia", "Descrição", "", new Money(1), "", NOW))
                    : Optional.empty();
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
