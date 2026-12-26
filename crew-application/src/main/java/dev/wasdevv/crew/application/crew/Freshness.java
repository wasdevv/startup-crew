package dev.wasdevv.crew.application.crew;

import dev.wasdevv.crew.domain.run.AgentRun;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

final class Freshness {

    private final Map<String, AgentRun> approvedByAgent;
    private final Map<String, Boolean> outdatedByAgent = new HashMap<>();

    Freshness(Collection<AgentRun> approved) {
        approvedByAgent = approved.stream().collect(Collectors.toMap(AgentRun::agentId, Function.identity()));
    }

    Set<String> approvedAgents() {
        return approvedByAgent.keySet();
    }

    AgentRun approved(String agentId) {
        return approvedByAgent.get(agentId);
    }

    Map<String, UUID> inputsFor(Set<String> dependencies) {
        return dependencies.stream()
                .collect(Collectors.toMap(Function.identity(), id -> approvedByAgent.get(id).id()));
    }

    boolean isOutdated(AgentRun run) {
        return run.inputs().entrySet().stream().anyMatch(input -> {
            AgentRun current = approvedByAgent.get(input.getKey());
            return current == null || !current.id().equals(input.getValue()) || isApprovedOutdated(current);
        });
    }

    private boolean isApprovedOutdated(AgentRun approved) {
        Boolean known = outdatedByAgent.putIfAbsent(approved.agentId(), false);
        if (known != null) {
            return known;
        }
        boolean outdated = isOutdated(approved);
        outdatedByAgent.put(approved.agentId(), outdated);
        return outdated;
    }
}
