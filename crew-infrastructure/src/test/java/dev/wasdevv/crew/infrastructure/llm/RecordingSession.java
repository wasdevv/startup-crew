package dev.wasdevv.crew.infrastructure.llm;

import dev.wasdevv.crew.application.port.AgentModel.Session;
import dev.wasdevv.crew.application.port.AgentModel.Usage;
import dev.wasdevv.crew.domain.catalog.AgentTool;
import dev.wasdevv.crew.domain.source.Source;
import dev.wasdevv.crew.domain.source.SourceType;
import java.util.ArrayList;
import java.util.List;

final class RecordingSession implements Session {

    final List<String> order = new ArrayList<>();
    final List<Usage> usages = new ArrayList<>();
    final List<Source> sources = new ArrayList<>();
    final List<String> tools = new ArrayList<>();
    String knowledge = "";
    int callsAllowed = Integer.MAX_VALUE;

    @Override
    public void beforeCall() {
        if (callsAllowed-- == 0) {
            throw new BudgetStop();
        }
        order.add("before");
    }

    @Override
    public void afterCall(Usage usage) {
        order.add("after");
        usages.add(usage);
    }

    @Override
    public String searchKnowledge(String query) {
        return knowledge;
    }

    @Override
    public String registerSource(SourceType type, String title, String location, String text) {
        String ref = sources.stream()
                .filter(source -> source.location().equals(location))
                .map(Source::ref)
                .findFirst()
                .orElse("S" + (sources.size() + 1));
        sources.add(new Source(ref, type, title, location, text));
        return ref;
    }

    @Override
    public void toolCalled(AgentTool tool, String detail) {
        tools.add(tool + ":" + detail);
    }

    static final class BudgetStop extends RuntimeException {}
}
