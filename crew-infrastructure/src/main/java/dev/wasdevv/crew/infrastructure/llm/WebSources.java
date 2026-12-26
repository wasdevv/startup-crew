package dev.wasdevv.crew.infrastructure.llm;

import com.anthropic.models.beta.messages.BetaContentBlock;
import com.anthropic.models.beta.messages.BetaDocumentBlock;
import com.anthropic.models.beta.messages.BetaPlainTextSource;
import com.anthropic.models.beta.messages.BetaServerToolUseBlock;
import com.anthropic.models.beta.messages.BetaWebFetchBlock;
import com.anthropic.models.beta.messages.BetaWebFetchToolResultBlock;
import com.anthropic.models.beta.messages.BetaWebSearchToolResultBlock;
import dev.wasdevv.crew.application.port.AgentModel.Session;
import dev.wasdevv.crew.domain.catalog.AgentTool;
import dev.wasdevv.crew.domain.source.SourceType;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class WebSources {

    private final Session session;
    private final Map<String, String> refsByUrl = new HashMap<>();
    private final Map<String, String> requestedUrls = new HashMap<>();
    private final Set<String> unanswered = new HashSet<>();

    WebSources(Session session) {
        this.session = session;
    }

    void collect(List<BetaContentBlock> blocks) {
        for (BetaContentBlock block : blocks) {
            block.serverToolUse().ifPresent(this::called);
            block.webSearchToolResult().ifPresent(this::searched);
            block.webFetchToolResult().ifPresent(this::fetched);
        }
    }

    boolean hasUnansweredCall() {
        return !unanswered.isEmpty();
    }

    String refFor(String sourceRef) {
        String cited = sourceRef.strip();
        return refsByUrl.getOrDefault(normalized(cited), cited);
    }

    private void called(BetaServerToolUseBlock call) {
        unanswered.add(call.id());
        Map<?, ?> input = ToolInput.of(call._input());
        switch (call.name().asString()) {
            case "web_search" -> session.toolCalled(AgentTool.WEB_SEARCH, ToolInput.text(input, "query"));
            case "web_fetch" -> {
                String url = ToolInput.text(input, "url");
                requestedUrls.put(call.id(), url);
                session.toolCalled(AgentTool.WEB_FETCH, url);
            }
            default -> {}
        }
    }

    private void searched(BetaWebSearchToolResultBlock result) {
        unanswered.remove(result.toolUseId());
        result.content().error().ifPresent(error ->
                session.toolCalled(AgentTool.WEB_SEARCH, "Falhou: " + error.errorCode().asString()));
        result.content().resultBlocks().ifPresent(found -> found.forEach(item -> refsByUrl.putIfAbsent(
                normalized(item.url()),
                session.registerSource(SourceType.WEB_RESULT, item.title(), item.url(), ""))));
    }

    private void fetched(BetaWebFetchToolResultBlock result) {
        unanswered.remove(result.toolUseId());
        result.content().betaWebFetchToolResultErrorBlock().ifPresent(error ->
                session.toolCalled(AgentTool.WEB_FETCH, "Falhou: " + error.errorCode().asString()));
        result.content().betaWebFetchBlock().ifPresent(page -> {
            String ref = registerPage(page);
            refsByUrl.put(normalized(page.url()), ref);
            String requested = requestedUrls.getOrDefault(result.toolUseId(), "");
            if (!requested.isEmpty()) {
                refsByUrl.put(normalized(requested), ref);
            }
        });
    }

    private String registerPage(BetaWebFetchBlock page) {
        BetaDocumentBlock document = page.content();
        String text = document.source().text().map(BetaPlainTextSource::data).orElse("");
        String title = document.title().filter(value -> !value.isBlank()).orElse(page.url());
        return session.registerSource(SourceType.WEB_PAGE, title, page.url(), text);
    }

    private static String normalized(String url) {
        int fragment = url.indexOf('#');
        String address = fragment < 0 ? url : url.substring(0, fragment);
        return address.endsWith("/") ? address.substring(0, address.length() - 1) : address;
    }
}
