package dev.wasdevv.crew.application.port;

import dev.wasdevv.crew.domain.catalog.AgentTool;
import dev.wasdevv.crew.domain.catalog.Effort;
import dev.wasdevv.crew.domain.cost.Money;
import dev.wasdevv.crew.domain.cost.TokenUsage;
import dev.wasdevv.crew.domain.deliverable.Deliverable;
import dev.wasdevv.crew.domain.source.SourceType;
import java.util.Optional;
import java.util.Set;

public interface AgentModel {

    Deliverable execute(Request request, Session session);

    record Request(AgentPrompt prompt, Set<AgentTool> tools, Effort effort, int maxTurns, boolean decides) {}

    record Usage(String model, TokenUsage tokens, Optional<Money> cost, String stopReason) {}

    interface Session {

        void beforeCall();

        void afterCall(Usage usage);

        String searchKnowledge(String query);

        String registerSource(SourceType type, String title, String location, String text);

        void toolCalled(AgentTool tool, String detail);
    }
}
