package dev.wasdevv.crew.web.evaluation;

import static org.assertj.core.api.Assertions.assertThat;

import dev.wasdevv.crew.domain.catalog.AgentCatalog;
import dev.wasdevv.crew.domain.deliverable.Deliverable;
import dev.wasdevv.crew.domain.source.Source;
import dev.wasdevv.crew.infrastructure.prompt.FileAgentCatalogSource;
import dev.wasdevv.crew.web.evaluation.DeliverableEvaluator.Violation;
import java.util.List;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class DeliverableEvaluatorTest {

    private static final AgentCatalog CATALOG = FileAgentCatalogSource.embedded().catalog();

    static List<Case> cases() {
        return EvaluationFiles.read("deliverables", Case.class);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("cases")
    void findsExactlyTheExpectedProblems(Case example) {
        List<Violation> violations = DeliverableEvaluator.evaluate(
                CATALOG.get(example.agent()), example.deliverable(), example.sources(), example.transcripts());

        assertThat(violations).extracting(Violation::code).containsExactlyInAnyOrderElementsOf(example.expected());
    }

    record Case(
            String name,
            String agent,
            boolean transcripts,
            List<Source> sources,
            Deliverable deliverable,
            List<String> expected) {

        @Override
        public String toString() {
            return name;
        }
    }
}
