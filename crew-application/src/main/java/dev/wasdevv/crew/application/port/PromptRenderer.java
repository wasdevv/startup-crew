package dev.wasdevv.crew.application.port;

import dev.wasdevv.crew.domain.catalog.AgentDefinition;
import dev.wasdevv.crew.domain.deliverable.Deliverable;
import dev.wasdevv.crew.domain.venture.Venture;
import java.util.Map;

public interface PromptRenderer {

    AgentPrompt render(AgentDefinition agent, PromptContext context);

    record PromptContext(Venture venture, Map<String, Deliverable> approvedInputs, String feedback, Deliverable previous) {}
}
