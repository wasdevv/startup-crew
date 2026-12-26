package dev.wasdevv.crew.web.view;

import dev.wasdevv.crew.domain.catalog.AgentCatalog;
import dev.wasdevv.crew.domain.catalog.AgentDefinition;
import java.util.List;
import java.util.stream.IntStream;

public record AgentView(
        String id,
        String name,
        String department,
        String mission,
        int color,
        List<String> dependsOn,
        List<String> tools,
        String promptVersion,
        String effort,
        int maxTurns,
        boolean decides) {

    private static final int COLORS = 10;

    public static List<AgentView> all(AgentCatalog catalog) {
        List<AgentDefinition> agents = catalog.all();
        return IntStream.range(0, agents.size()).mapToObj(index -> {
            AgentDefinition agent = agents.get(index);
            return new AgentView(
                    agent.id(),
                    agent.name(),
                    agent.department(),
                    agent.mission(),
                    index % COLORS,
                    agents.stream()
                            .filter(other -> agent.dependsOn().contains(other.id()))
                            .map(AgentDefinition::name)
                            .toList(),
                    agent.tools().stream().sorted().map(Enum::name).toList(),
                    RunView.version(agent.promptVersion()),
                    agent.effort().name(),
                    agent.maxTurns(),
                    agent.decides());
        }).toList();
    }
}
