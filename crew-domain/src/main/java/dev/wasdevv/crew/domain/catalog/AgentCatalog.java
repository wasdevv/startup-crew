package dev.wasdevv.crew.domain.catalog;

import dev.wasdevv.crew.domain.DomainException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class AgentCatalog {

    private final Map<String, AgentDefinition> agents;

    public AgentCatalog(List<AgentDefinition> definitions) {
        if (definitions.isEmpty()) {
            throw new DomainException("catalog.empty", "O catálogo não tem agentes");
        }
        Map<String, AgentDefinition> byId = new LinkedHashMap<>();
        definitions.stream()
                .sorted(Comparator.comparingInt(AgentDefinition::position))
                .forEach(agent -> {
                    if (byId.put(agent.id(), agent) != null) {
                        throw new DomainException("catalog.duplicate", "Agente repetido: " + agent.id());
                    }
                });
        byId.values().forEach(agent -> agent.dependsOn().forEach(dependency -> {
            if (!byId.containsKey(dependency)) {
                throw new DomainException(
                        "catalog.unknown_dependency", agent.id() + " depende de um agente inexistente: " + dependency);
            }
        }));
        this.agents = byId;
        rejectCycles();
    }

    public List<AgentDefinition> all() {
        return List.copyOf(agents.values());
    }

    public AgentDefinition get(String id) {
        AgentDefinition agent = agents.get(id);
        if (agent == null) {
            throw new DomainException("catalog.unknown_agent", "Agente desconhecido: " + id);
        }
        return agent;
    }

    public boolean isReady(String agentId, Set<String> approvedAgentIds) {
        return approvedAgentIds.containsAll(get(agentId).dependsOn());
    }

    private void rejectCycles() {
        Set<String> resolved = new HashSet<>();
        List<AgentDefinition> pending = new ArrayList<>(agents.values());
        while (!pending.isEmpty()) {
            List<AgentDefinition> ready = pending.stream()
                    .filter(agent -> resolved.containsAll(agent.dependsOn()))
                    .toList();
            if (ready.isEmpty()) {
                throw new DomainException("catalog.cycle", "O catálogo tem dependências em ciclo");
            }
            ready.forEach(agent -> resolved.add(agent.id()));
            pending.removeAll(ready);
        }
    }
}
