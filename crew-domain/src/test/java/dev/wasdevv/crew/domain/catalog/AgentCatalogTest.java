package dev.wasdevv.crew.domain.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.wasdevv.crew.domain.DomainException;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class AgentCatalogTest {

    @Test
    void anAgentIsReadyOnlyWhenEveryDependencyIsApproved() {
        AgentCatalog catalog = new AgentCatalog(List.of(agent("aa", 1), agent("bb", 2), agent("cc", 3, "aa", "bb")));

        assertThat(catalog.isReady("aa", Set.of())).isTrue();
        assertThat(catalog.isReady("cc", Set.of("aa"))).isFalse();
        assertThat(catalog.isReady("cc", Set.of("aa", "bb"))).isTrue();
    }

    @Test
    void rejectsCyclesUnknownDependenciesAndDuplicates() {
        assertCode("catalog.cycle", agent("aa", 1, "bb"), agent("bb", 2, "aa"));
        assertCode("catalog.unknown_dependency", agent("aa", 1, "ghost"));
        assertCode("catalog.duplicate", agent("aa", 1), agent("aa", 2));
    }

    private static void assertCode(String code, AgentDefinition... agents) {
        assertThatThrownBy(() -> new AgentCatalog(List.of(agents)))
                .isInstanceOfSatisfying(DomainException.class, error -> assertThat(error.code()).isEqualTo(code));
    }

    private static AgentDefinition agent(String id, int position, String... dependsOn) {
        return new AgentDefinition(
                id, "idea", position, id, "", Set.of(dependsOn), Set.of(), "1", Effort.MEDIUM, 5, false);
    }
}
