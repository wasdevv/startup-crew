package dev.wasdevv.crew.infrastructure.llm;

import com.anthropic.core.JsonValue;
import com.anthropic.models.beta.messages.BetaJsonOutputFormat;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.wasdevv.crew.application.port.AgentModelException;
import dev.wasdevv.crew.domain.deliverable.Citation;
import dev.wasdevv.crew.domain.deliverable.CitationStatus;
import dev.wasdevv.crew.domain.deliverable.Claim;
import dev.wasdevv.crew.domain.deliverable.ClaimKind;
import dev.wasdevv.crew.domain.deliverable.Decision;
import dev.wasdevv.crew.domain.deliverable.Deliverable;
import dev.wasdevv.crew.domain.deliverable.Metric;
import dev.wasdevv.crew.domain.deliverable.Section;
import dev.wasdevv.crew.domain.run.StopReason;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.function.UnaryOperator;

final class DeliverableFormat {

    private static final String RESOURCE = "/llm/deliverable-schema.json";

    private final JsonMapper json = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(DeserializationFeature.FAIL_ON_NUMBERS_FOR_ENUMS)
            .build();
    private final BetaJsonOutputFormat plain;
    private final BetaJsonOutputFormat deciding;

    DeliverableFormat() {
        ObjectNode schema = readSchema();
        this.plain = format(schema);
        this.deciding = format(withDecision(schema));
    }

    BetaJsonOutputFormat schema(boolean decides) {
        return decides ? deciding : plain;
    }

    Deliverable read(String text, boolean decides, UnaryOperator<String> resolveRef) {
        Answer answer;
        try {
            answer = json.readValue(text, Answer.class);
        } catch (JsonProcessingException malformed) {
            throw invalid();
        }
        if (answer == null || !answer.isComplete() || (decides && answer.decision() == null)) {
            throw invalid();
        }
        return new Deliverable(
                answer.title(),
                answer.summary(),
                decides ? answer.decision() : null,
                answer.sections(),
                answer.metrics(),
                answer.claims().stream().map(claim -> claim.toDomain(resolveRef)).toList(),
                answer.openQuestions());
    }

    private static AgentModelException invalid() {
        return new AgentModelException(StopReason.INVALID_OUTPUT, "O modelo devolveu uma entrega fora do formato esperado");
    }

    private ObjectNode readSchema() {
        try (InputStream input = DeliverableFormat.class.getResourceAsStream(RESOURCE)) {
            return (ObjectNode) json.readTree(input);
        } catch (IOException failure) {
            throw new UncheckedIOException("Não foi possível ler o formato da entrega", failure);
        }
    }

    private static ObjectNode withDecision(ObjectNode schema) {
        ObjectNode copy = schema.deepCopy();
        ObjectNode decision = ((ObjectNode) copy.get("properties")).putObject("decision");
        decision.put("type", "string");
        for (Decision option : Decision.values()) {
            decision.withArray("enum").add(option.name());
        }
        copy.withArray("required").add("decision");
        return copy;
    }

    private static BetaJsonOutputFormat format(ObjectNode schema) {
        BetaJsonOutputFormat.Schema.Builder builder = BetaJsonOutputFormat.Schema.builder();
        schema.properties().forEach(field ->
                builder.putAdditionalProperty(field.getKey(), JsonValue.fromJsonNode(field.getValue())));
        return BetaJsonOutputFormat.builder().schema(builder.build()).build();
    }

    private static boolean present(String value) {
        return value != null && !value.isBlank();
    }

    private static <T> boolean allPresent(List<T> items) {
        return items != null && items.stream().allMatch(item -> item != null);
    }

    private record Answer(
            String title,
            String summary,
            Decision decision,
            List<Section> sections,
            List<Metric> metrics,
            List<AnswerClaim> claims,
            List<String> openQuestions) {

        private boolean isComplete() {
            return present(title)
                    && present(summary)
                    && allPresent(sections)
                    && allPresent(metrics)
                    && allPresent(openQuestions)
                    && allPresent(claims)
                    && claims.stream().allMatch(AnswerClaim::isComplete);
        }
    }

    private record AnswerClaim(String text, ClaimKind kind, List<AnswerCitation> citations) {

        private boolean isComplete() {
            return present(text)
                    && kind != null
                    && allPresent(citations)
                    && citations.stream().allMatch(item -> item.sourceRef() != null && item.quote() != null);
        }

        private Claim toDomain(UnaryOperator<String> resolveRef) {
            return new Claim(text, kind, citations.stream()
                    .map(item -> new Citation(
                            resolveRef.apply(item.sourceRef()), item.quote(), CitationStatus.UNCHECKED))
                    .toList());
        }
    }

    private record AnswerCitation(String sourceRef, String quote) {}
}
