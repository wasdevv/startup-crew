package dev.wasdevv.crew.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.wasdevv.crew.application.port.CostLedger.Spending;
import dev.wasdevv.crew.application.port.LlmCall;
import dev.wasdevv.crew.application.port.UserAccount;
import dev.wasdevv.crew.domain.cost.Money;
import dev.wasdevv.crew.domain.cost.TokenUsage;
import dev.wasdevv.crew.domain.deliverable.Citation;
import dev.wasdevv.crew.domain.deliverable.CitationStatus;
import dev.wasdevv.crew.domain.deliverable.Claim;
import dev.wasdevv.crew.domain.deliverable.ClaimKind;
import dev.wasdevv.crew.domain.deliverable.Decision;
import dev.wasdevv.crew.domain.deliverable.Deliverable;
import dev.wasdevv.crew.domain.deliverable.Metric;
import dev.wasdevv.crew.domain.deliverable.Section;
import dev.wasdevv.crew.domain.source.Source;
import dev.wasdevv.crew.domain.source.SourceType;
import dev.wasdevv.crew.infrastructure.testing.TestDatabase;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

@EnabledIfEnvironmentVariable(named = TestDatabase.URL_VARIABLE, matches = ".+")
class StoredRecordsIT {

    private TestDatabase database;
    private UUID venture;
    private UUID run;

    @BeforeEach
    void prepare() {
        database = TestDatabase.clean();
        venture = database.seedVenture(database.seedUser());
        run = database.seedRun(venture, "market", 1, "RUNNING");
    }

    @Test
    void aDeliverableComesBackIdentical() {
        JdbcDeliverableRepository deliverables = new JdbcDeliverableRepository(database.jdbc());
        Deliverable complete = deliverable(Decision.NO_GO, "Aspas \" barra \\u0000 emoji 🚀\nlinha");
        Deliverable undecided = deliverable(null, "Sem decisão");
        UUID other = database.seedRun(venture, "offer", 1, "RUNNING");
        deliverables.save(run, complete);
        deliverables.save(other, undecided);

        assertThat(deliverables.find(run)).contains(complete);
        assertThat(deliverables.find(other)).contains(undecided);
        assertThat(deliverables.find(UUID.randomUUID())).isEmpty();
        assertThat(deliverables.findAll(List.of())).isEmpty();
        assertThat(database.jdbc().sql("SELECT claims, unsupported_claims FROM deliverables WHERE run_id = :id")
                .param("id", run).query((row, number) -> List.of(row.getInt(1), row.getInt(2))).single())
                .containsExactly(3, 1);
    }

    @Test
    void aNullCharacterDoesNotLoseThePaidDeliverable() {
        JdbcDeliverableRepository deliverables = new JdbcDeliverableRepository(database.jdbc());

        deliverables.save(run, deliverable(null, "an\0tes"));

        assertThat(deliverables.find(run)).contains(deliverable(null, "antes"));
    }

    @Test
    void readsManyDeliverablesInOneQuery() {
        JdbcDeliverableRepository deliverables = new JdbcDeliverableRepository(database.jdbc());
        List<UUID> ids = new ArrayList<>();
        for (int index = 0; index < 50; index++) {
            UUID id = database.seedRun(venture, "agent-" + index, 1, "APPROVED");
            deliverables.save(id, deliverable(Decision.GO, "Resumo " + index));
            ids.add(id);
        }

        assertThat(database.queries().count(() -> assertThat(deliverables.findAll(ids.subList(0, 1))).hasSize(1))).isEqualTo(1);
        assertThat(database.queries().count(() -> assertThat(deliverables.findAll(ids)).hasSize(50))).isEqualTo(1);
    }

    @Test
    void sourcesKeepTheirOrderInOneStatement() {
        JdbcSourceRepository repository = new JdbcSourceRepository(database.jdbc());
        List<Source> first = sources(1, 50);
        List<Source> second = sources(51, 60);

        assertThat(database.queries().count(() -> repository.saveAll(run, first))).isEqualTo(1);
        repository.saveAll(run, second);
        repository.saveAll(run, List.of());

        assertThat(repository.findByRun(run)).startsWith(first.toArray(Source[]::new)).endsWith(second.toArray(Source[]::new))
                .hasSize(60);
        assertThat(repository.findByRun(UUID.randomUUID())).isEmpty();
    }

    @Test
    void aSourceWithoutTextStaysWithoutText() {
        JdbcSourceRepository repository = new JdbcSourceRepository(database.jdbc());

        repository.saveAll(run, List.of(new Source("S1", SourceType.WEB_RESULT, "Título", "https://example.test", null)));

        assertThat(repository.findByRun(run)).singleElement().matches(source -> !source.hasText());
    }

    @Test
    void unknownCostMakesTheSpendingPartial() {
        JdbcCostLedger ledger = new JdbcCostLedger(database.jdbc());
        assertThat(ledger.ofVenture(venture)).isEqualTo(new Spending(Money.ZERO, false, false));

        ledger.record(call(Optional.of(new Money(70))));
        assertThat(ledger.ofVenture(venture)).isEqualTo(new Spending(new Money(70), false, false));

        ledger.record(call(Optional.empty()));
        assertThat(ledger.ofVenture(venture)).isEqualTo(new Spending(new Money(70), true, false));
        assertThat(ledger.ofVenture(UUID.randomUUID())).isEqualTo(new Spending(Money.ZERO, false, false));
    }

    @Test
    void emailIsUniqueRegardlessOfCase() {
        JdbcUserRepository users = new JdbcUserRepository(database.jdbc());
        UserAccount account = new UserAccount(UUID.randomUUID(), "Ana@example.test", "hash");

        assertThat(users.insert(account)).isTrue();
        assertThat(users.insert(new UserAccount(UUID.randomUUID(), "ana@EXAMPLE.test", "outro"))).isFalse();
        assertThat(users.findByEmail("ANA@example.test")).contains(account);
        assertThat(users.findByEmail("bia@example.test")).isEmpty();
    }

    @Test
    void aNestedTransactionJoinsTheOuterOne() {
        SpringTransactions transactions = new SpringTransactions(database.transactionManager());
        JdbcCostLedger ledger = new JdbcCostLedger(database.jdbc());

        assertThatThrownBy(() -> transactions.run(() -> {
            transactions.run(() -> ledger.record(call(Optional.of(new Money(1)))));
            throw new IllegalStateException("desfaz");
        })).hasMessage("desfaz");

        assertThat(ledger.ofVenture(venture).known()).isEqualTo(Money.ZERO);
    }

    private LlmCall call(Optional<Money> cost) {
        return new LlmCall(venture, run, "model", new TokenUsage(1, 2, 3, 4, 5), cost, "end_turn", Instant.now());
    }

    private static List<Source> sources(int from, int to) {
        return IntStream.rangeClosed(from, to)
                .mapToObj(index -> new Source("S" + index, SourceType.DOCUMENT, "Título", "p. " + index, "Texto, {\"a\"} " + index))
                .toList();
    }

    private static Deliverable deliverable(Decision decision, String summary) {
        return new Deliverable(
                "Título",
                summary,
                decision,
                List.of(new Section("Mercado", "Corpo")),
                List.of(new Metric("TAM", "R$ 10", null)),
                List.of(
                        new Claim("com prova", ClaimKind.FACT, List.of(new Citation("S1", "trecho", CitationStatus.VERIFIED))),
                        new Claim("sem prova", ClaimKind.FACT, List.of(new Citation("S9", "x", CitationStatus.SOURCE_NOT_FOUND))),
                        new Claim("não sei", ClaimKind.UNKNOWN, List.of())),
                List.of("Quem paga?"));
    }
}
