package dev.wasdevv.crew.domain.catalog;

import dev.wasdevv.crew.domain.DomainException;
import java.util.Set;

public record AgentDefinition(
        String id,
        String department,
        int position,
        String name,
        String mission,
        Set<String> dependsOn,
        Set<AgentTool> tools,
        String promptVersion,
        Effort effort,
        int maxTurns,
        boolean decides) {

    public AgentDefinition {
        if (id == null || !id.matches("[a-z][a-z0-9-]{1,62}")) {
            throw new DomainException("agent.invalid_id", "Identificador de agente inválido: " + id);
        }
        if (maxTurns < 1) {
            throw new DomainException("agent.invalid_turns", "O agente precisa de ao menos uma rodada: " + id);
        }
        dependsOn = Set.copyOf(dependsOn);
        tools = Set.copyOf(tools);
    }
}
