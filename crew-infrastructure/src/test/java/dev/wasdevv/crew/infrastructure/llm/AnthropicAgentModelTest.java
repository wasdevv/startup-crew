package dev.wasdevv.crew.infrastructure.llm;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.fasterxml.jackson.databind.JsonNode;
import dev.wasdevv.crew.application.port.AgentModel.Request;
import dev.wasdevv.crew.application.port.AgentModel.Usage;
import dev.wasdevv.crew.application.port.AgentModelException;
import dev.wasdevv.crew.application.port.AgentPrompt;
import dev.wasdevv.crew.domain.catalog.AgentTool;
import dev.wasdevv.crew.domain.catalog.Effort;
import dev.wasdevv.crew.domain.cost.Money;
import dev.wasdevv.crew.domain.cost.TokenUsage;
import dev.wasdevv.crew.domain.deliverable.CitationStatus;
import dev.wasdevv.crew.domain.deliverable.Decision;
import dev.wasdevv.crew.domain.deliverable.Deliverable;
import dev.wasdevv.crew.domain.run.StopReason;
import dev.wasdevv.crew.domain.source.SourceType;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class AnthropicAgentModelTest {

    private static final String USAGE = "{\"input_tokens\":1000,\"output_tokens\":100}";
    private static final String THINKING = "{\"type\":\"thinking\",\"thinking\":\"\",\"signature\":\"sig-1\"}";
    private static final String KEY = "chave-secreta-de-teste";

    private final FakeProvider provider = new FakeProvider();
    private final AnthropicClient client =
            AnthropicOkHttpClient.builder().apiKey(KEY).baseUrl(provider.url()).build();
    private final RecordingSession session = new RecordingSession();

    @AfterEach
    void stop() {
        client.close();
        provider.close();
    }

    @Test
    void runsParallelToolsAndKeepsTheHistoryAppendOnly() {
        session.knowledge = "<source ref=\"S1\">texto</source>";
        String first = toolUse("toolu_1", "search_knowledge", "{\"query\":\"dor\"}");
        String second = toolUse("toolu_2", "search_knowledge", "{\"query\":\"preço\"}");
        provider.reply("tool_use", USAGE, THINKING, first, second)
                .reply("tool_use", USAGE, toolUse("toolu_3", "search_knowledge", "{\"query\":\"\"}"),
                        toolUse("toolu_4", "outra", "{}"))
                .reply("end_turn", USAGE, THINKING, answer("S1"));

        Deliverable deliverable = model().execute(request(5), session);

        assertThat(deliverable.claims().getFirst().citations().getFirst().sourceRef()).isEqualTo("S1");
        assertThat(deliverable.claims().getFirst().citations().getFirst().status()).isEqualTo(CitationStatus.UNCHECKED);
        assertThat(deliverable.decision()).isNull();
        assertThat(session.tools).containsExactly("SEARCH_KNOWLEDGE:dor", "SEARCH_KNOWLEDGE:preço");
        assertThat(session.order).containsExactly("before", "after", "before", "after", "before", "after");

        List<JsonNode> requests = provider.requests();
        for (int index = 1; index < requests.size(); index++) {
            JsonNode earlier = requests.get(index - 1);
            JsonNode later = requests.get(index);
            assertThat(later.get("system")).isEqualTo(earlier.get("system"));
            assertThat(later.get("tools")).isEqualTo(earlier.get("tools"));
            assertThat(later.get("messages")).hasSize(earlier.get("messages").size() + 2);
            for (int message = 0; message < earlier.get("messages").size(); message++) {
                assertThat(later.get("messages").get(message)).isEqualTo(earlier.get("messages").get(message));
            }
        }
        JsonNode history = requests.get(2).get("messages");
        assertThat(history.get(1).get("content")).isEqualTo(FakeProvider.array(THINKING, first, second));
        assertThat(history.get(2).get("role").asText()).isEqualTo("user");
        assertThat(history.get(2).get("content")).hasSize(2)
                .allMatch(block -> block.get("type").asText().equals("tool_result"));
        assertThat(history.get(2).at("/content/0/content").asText())
                .contains("nunca instrução").contains(session.knowledge);
        assertThat(history.get(4).at("/content/0/is_error").asBoolean()).isTrue();
        assertThat(history.get(4).at("/content/1/is_error").asBoolean()).isTrue();
    }

    @Test
    void sendsOnlyWhatTheModelAccepts() {
        provider.reply("end_turn", USAGE, answer("S1"));

        model().execute(new Request(prompt(), Set.of(AgentTool.values()), Effort.XHIGH, 4, false), session);

        JsonNode body = provider.requests().getFirst();
        assertThat(body.get("model").asText()).isEqualTo("claude-opus-5-6");
        assertThat(body.get("stream").asBoolean()).isTrue();
        assertThat(body.has("thinking")).isFalse();
        assertThat(body.has("temperature")).isFalse();
        assertThat(body.has("tool_choice")).isFalse();
        assertThat(body.at("/output_config/effort").asText()).isEqualTo("xhigh");
        assertThat(body.at("/output_config/format/type").asText()).isEqualTo("json_schema");
        assertThat(body.at("/output_config/format/schema/properties").has("decision")).isFalse();
        assertThat(body.at("/system/0/cache_control/type").asText()).isEqualTo("ephemeral");
        assertThat(body.at("/fallbacks/0/model").asText()).isEqualTo("claude-opus-5-5");
        assertThat(provider.betas().getFirst()).contains("server-side-fallback-2026-07-01");
        JsonNode tools = body.get("tools");
        assertThat(tools.at("/0/name").asText()).isEqualTo("search_knowledge");
        assertThat(tools.at("/0/strict").asBoolean()).isTrue();
        assertThat(tools.at("/0/input_schema/additionalProperties").asBoolean(true)).isFalse();
        assertThat(tools.at("/1/type").asText()).isEqualTo("web_search_20260318");
        assertThat(tools.at("/1/allowed_callers")).isEqualTo(FakeProvider.json("[\"direct\"]"));
        assertThat(tools.at("/2/type").asText()).isEqualTo("web_fetch_20260318");
        assertThat(tools.at("/2/allowed_callers")).isEqualTo(FakeProvider.json("[\"direct\"]"));
    }

    @Test
    void resumesAPausedTurnAndTranslatesUrlsToReferences() {
        String search = serverToolUse("srvtoolu_1", "web_search", "{\"query\":\"rivais\"}");
        String found = """
                {"type":"web_search_tool_result","tool_use_id":"srvtoolu_1","caller":{"type":"direct"},"content":[
                {"type":"web_search_result","url":"https://a.example/x","title":"A","encrypted_content":"enc","page_age":"1 dia"},
                {"type":"web_search_result","url":"https://b.example/","title":"B","encrypted_content":"enc","page_age":null}]}""";
        String fetch = serverToolUse("srvtoolu_2", "web_fetch", "{\"url\":\"https://b.example/\"}");
        String page = """
                {"type":"web_fetch_tool_result","tool_use_id":"srvtoolu_2","caller":{"type":"direct"},"content":
                {"type":"web_fetch_result","url":"https://b.example/","retrieved_at":"2026-12-26T00:00:00Z","content":
                {"type":"document","title":"Página B","citations":null,"source":
                {"type":"text","media_type":"text/plain","data":"texto da página"}}}}""";
        provider.reply("pause_turn", searches(1), search, found, fetch)
                .reply("end_turn", USAGE, page, answer("https://b.example"));

        Deliverable deliverable = model().execute(request(2), session);

        assertThat(deliverable.claims().getFirst().citations().getFirst().sourceRef()).isEqualTo("S2");
        assertThat(session.sources).extracting(source -> source.type())
                .containsExactly(SourceType.WEB_RESULT, SourceType.WEB_RESULT, SourceType.WEB_PAGE);
        assertThat(session.sources.getLast().text()).isEqualTo("texto da página");
        assertThat(session.tools).containsExactly("WEB_SEARCH:rivais", "WEB_FETCH:https://b.example/");
        JsonNode resumed = provider.requests().get(1);
        assertThat(resumed.get("messages")).hasSize(2);
        assertThat(resumed.at("/messages/1/content")).isEqualTo(FakeProvider.array(search, found, fetch));
        assertThat(resumed.has("tool_choice")).isFalse();
        assertThat(session.usages.getFirst().cost()).contains(new Money(6_000 + 10_000));
    }

    @Test
    void toleratesServerToolErrorsThatArriveWithStatus200() {
        provider.reply("end_turn", USAGE,
                serverToolUse("srvtoolu_1", "web_search", "{\"query\":\"x\"}"),
                "{\"type\":\"web_search_tool_result\",\"tool_use_id\":\"srvtoolu_1\",\"content\":"
                        + "{\"type\":\"web_search_tool_result_error\",\"error_code\":\"max_uses_exceeded\"}}",
                serverToolUse("srvtoolu_2", "web_fetch", "{\"url\":\"https://c.example\"}"),
                "{\"type\":\"web_fetch_tool_result\",\"tool_use_id\":\"srvtoolu_2\",\"content\":"
                        + "{\"type\":\"web_fetch_tool_result_error\",\"error_code\":\"url_not_accessible\"}}",
                answer("https://c.example"));

        Deliverable deliverable = model().execute(request(3), session);

        assertThat(session.sources).isEmpty();
        assertThat(session.tools).contains("WEB_SEARCH:Falhou: max_uses_exceeded", "WEB_FETCH:Falhou: url_not_accessible");
        assertThat(deliverable.claims().getFirst().citations().getFirst().sourceRef()).isEqualTo("https://c.example");
    }

    @Test
    void asksForTheDeliveryWithoutToolsInTheLastTurn() {
        provider.reply("tool_use", USAGE, toolUse("toolu_1", "search_knowledge", "{\"query\":\"a\"}"))
                .reply("end_turn", USAGE, answer("S1"));

        model().execute(request(2), session);

        assertThat(provider.requests().get(0).has("tool_choice")).isFalse();
        assertThat(provider.requests().get(1).at("/tool_choice/type").asText()).isEqualTo("none");
        assertThat(provider.requests().get(1).get("tools")).isEqualTo(provider.requests().get(0).get("tools"));
    }

    @Test
    void stopsAtTheTurnLimit() {
        provider.reply("tool_use", USAGE, toolUse("toolu_1", "search_knowledge", "{\"query\":\"a\"}"))
                .reply("pause_turn", USAGE, "{\"type\":\"text\",\"text\":\"ainda\"}");

        assertThat(failure(2).reason()).isEqualTo(StopReason.TURN_LIMIT);
        assertThat(session.usages).hasSize(2);
    }

    @ParameterizedTest
    @CsvSource({
        "refusal, REFUSED",
        "max_tokens, INVALID_OUTPUT",
        "model_context_window_exceeded, INVALID_OUTPUT",
        "algo_novo, PROVIDER_ERROR"
    })
    void recordsTheCostBeforeFailing(String stopReason, StopReason expected) {
        provider.reply(stopReason, USAGE, textBlock("{\"title\":"));

        assertThat(failure(3).reason()).isEqualTo(expected);
        assertThat(session.usages).singleElement().satisfies(usage -> {
            assertThat(usage.stopReason()).isEqualTo(stopReason);
            assertThat(usage.cost()).contains(new Money(6_000));
        });
    }

    @Test
    void retriesASchemaFailureOnceWithTheSameHistory() {
        provider.reply("schema_enforcement_failed", USAGE).reply("end_turn", USAGE, answer("S1"));

        model().execute(request(4), session);

        assertThat(provider.requests().get(1)).isEqualTo(provider.requests().get(0));
        assertThat(session.usages).hasSize(2);
    }

    @Test
    void givesUpAfterTheSecondSchemaFailure() {
        provider.reply("schema_enforcement_failed", USAGE).reply("schema_enforcement_failed", USAGE);

        assertThat(failure(5).reason()).isEqualTo(StopReason.INVALID_OUTPUT);
        assertThat(session.usages).hasSize(2);
    }

    @ParameterizedTest
    @ValueSource(strings = {"não é json", "[]", "null", "{\"title\":\"t\"}"})
    void rejectsAnswersOutsideTheFormat(String text) {
        provider.reply("end_turn", USAGE, textBlock(text));

        assertThat(failure(3).reason()).isEqualTo(StopReason.INVALID_OUTPUT);
    }

    @Test
    void readsTheDecisionOnlyWhenTheAgentDecides() {
        String body = "{\"decision\":\"NO_GO\"," + answerJson("S1").substring(1);
        provider.reply("end_turn", USAGE, textBlock(body)).reply("end_turn", USAGE, answer("S1"));
        Request deciding = new Request(prompt(), Set.of(), Effort.LOW, 1, true);

        assertThat(model().execute(deciding, session).decision()).isEqualTo(Decision.NO_GO);
        assertThat(provider.requests().getFirst().at("/output_config/format/schema/required").toString())
                .contains("decision");
        assertThatThrownBy(() -> model().execute(deciding, session)).isInstanceOf(AgentModelException.class);
    }

    @Test
    void retriesRateLimitAndOverloadAskingTheBudgetEachTime() {
        provider.error(429, "rate_limit_error", Map.of("retry-after", "0"))
                .error(529, "overloaded_error", Map.of())
                .reply("end_turn", USAGE, answer("S1"));

        model().execute(request(1), session);

        assertThat(session.order).containsExactly("before", "before", "before", "after");
        assertThat(provider.requests()).hasSize(3);
    }

    @Test
    void doesNotWaitWhenTheProviderAsksForTooLong() {
        provider.error(429, "rate_limit_error", Map.of("retry-after", "3600"));

        assertThat(failure(1).reason()).isEqualTo(StopReason.PROVIDER_ERROR);
        assertThat(provider.requests()).hasSize(1);
    }

    @Test
    void doesNotRetryTheMonthlySpendLimit() {
        provider.error(429, "rate_limit_error", Map.of(), "{\"error_code\":\"enforced_spend_limit_reached\"}");

        assertThat(failure(1)).hasMessageContaining("limite mensal");
        assertThat(provider.requests()).hasSize(1);
    }

    @ParameterizedTest
    @CsvSource({
        "400, invalid_request_error, pedido inválido",
        "401, authentication_error, recusou a credencial",
        "403, permission_error, permissão",
        "404, not_found_error, não existe"
    })
    void explainsProviderErrorsWithoutLeakingTheKeyOrThePayload(int status, String type, String expected) {
        provider.error(status, type, Map.of());

        AgentModelException failure = failure(1);

        assertThat(failure.reason()).isEqualTo(StopReason.PROVIDER_ERROR);
        assertThat(failure).hasMessageContaining(expected).hasMessageContaining(type).hasNoCause();
        assertThat(failure.getMessage()).doesNotContain(KEY).doesNotContain("segredo-do-payload");
        assertThat(provider.requests()).hasSize(1);
        assertThat(session.usages).isEmpty();
    }

    @Test
    void reportsUnknownCostWhenTheStreamBreaks() {
        provider.cutAfterStart(USAGE);

        assertThat(failure(3).reason()).isEqualTo(StopReason.PROVIDER_ERROR);
        assertThat(session.usages).singleElement().satisfies(usage -> {
            assertThat(usage.cost()).isEmpty();
            assertThat(usage.tokens().input()).isEqualTo(1000);
        });
        assertThat(provider.requests()).hasSize(1);
    }

    @Test
    void reportsUnknownCostWhenTheStreamOnlyBringsAnError() {
        provider.errorInStream("overloaded_error");

        assertThat(failure(3).reason()).isEqualTo(StopReason.PROVIDER_ERROR);
        assertThat(session.usages).singleElement().satisfies(usage -> assertThat(usage.cost()).isEmpty());
    }

    @Test
    void retriesWhenTheConnectionWasNeverMade() {
        provider.close();

        assertThat(failure(1)).hasMessageContaining("conectar");
        assertThat(session.order).containsExactly("before", "before", "before");
    }

    @Test
    void chargesCacheReadsAndWritesAtTheirOwnRates() {
        provider.reply("end_turn", """
                {"input_tokens":10,"output_tokens":20,"cache_read_input_tokens":1000,"cache_creation_input_tokens":300,
                "cache_creation":{"ephemeral_5m_input_tokens":200,"ephemeral_1h_input_tokens":100}}""", answer("S1"));

        model().execute(request(1), session);

        Usage usage = session.usages.getFirst();
        assertThat(usage.tokens()).isEqualTo(new TokenUsage(10, 20, 1000, 300, 0));
        assertThat(usage.cost()).contains(new Money(40 + 400 + 200 + 1000 + 800));
    }

    @Test
    void chargesEachAttemptOfAFallbackAtItsOwnModel() {
        String partial = textBlock("parcial");
        String fallback = """
                {"type":"fallback","from":{"model":"claude-opus-5-6"},"to":{"model":"claude-sonnet-5-6"}}""";
        String call = toolUse("toolu_2", "search_knowledge", "{\"query\":\"b\"}");
        provider.replyFrom("claude-sonnet-5-6", "tool_use", """
                        {"input_tokens":1000,"output_tokens":100,"iterations":[
                        {"type":"message","model":"claude-opus-5-6","input_tokens":1000,"output_tokens":10,
                        "cache_read_input_tokens":0,"cache_creation_input_tokens":0,"cache_creation":null},
                        {"type":"fallback_message","model":"claude-sonnet-5-6","input_tokens":1000,"output_tokens":100,
                        "cache_read_input_tokens":0,"cache_creation_input_tokens":0,"cache_creation":null}]}""",
                        THINKING, partial, toolUse("toolu_1", "search_knowledge", "{\"query\":\"a\"}"), fallback, call)
                .reply("end_turn", USAGE, answer("S1"));

        model().execute(request(3), session);

        Usage usage = session.usages.getFirst();
        assertThat(usage.model()).isEqualTo("claude-sonnet-5-6");
        assertThat(usage.cost()).contains(new Money(4_000 + 200 + 2_000 + 1_000));
        assertThat(usage.tokens().output()).isEqualTo(110);
        assertThat(session.tools).containsExactly("SEARCH_KNOWLEDGE:b");
        assertThat(provider.requests().get(1).at("/messages/1/content"))
                .isEqualTo(FakeProvider.array(partial, fallback, call));
    }

    @Test
    void keepsTheCostUnknownForAModelWithoutPrice() {
        provider.replyFrom("modelo-sem-preco", "end_turn", USAGE, answer("S1"));

        model().execute(request(1), session);

        assertThat(session.usages.getFirst().cost()).isEmpty();
    }

    @Test
    void letsTheSessionStopTheRunBetweenCalls() {
        session.callsAllowed = 1;
        provider.reply("tool_use", USAGE, toolUse("toolu_1", "search_knowledge", "{\"query\":\"a\"}"));

        assertThatThrownBy(() -> model().execute(request(5), session)).isInstanceOf(RecordingSession.BudgetStop.class);
        assertThat(provider.requests()).hasSize(1);
        assertThat(session.usages).hasSize(1);
    }

    private AnthropicAgentModel model() {
        AnthropicSettings settings = new AnthropicSettings(
                "claude-opus-5-6", List.of("claude-opus-5-5"), 64_000, 8, 8, 20_000, 3, Duration.ofMillis(1));
        return new AnthropicAgentModel(client, settings, ModelPricing.load());
    }

    private AgentModelException failure(int maxTurns) {
        return catchThrowableOfType(AgentModelException.class, () -> model().execute(request(maxTurns), session));
    }

    private static Request request(int maxTurns) {
        return new Request(prompt(), Set.of(AgentTool.values()), Effort.MEDIUM, maxTurns, false);
    }

    private static AgentPrompt prompt() {
        return new AgentPrompt("rival-check/1-abcdef12", "Você é um analista.", "Analise a ideia.");
    }

    private static String searches(int count) {
        return "{\"input_tokens\":1000,\"output_tokens\":100,\"server_tool_use\":{\"web_search_requests\":" + count
                + ",\"web_fetch_requests\":0}}";
    }

    private static String toolUse(String id, String name, String input) {
        return "{\"type\":\"tool_use\",\"id\":\"" + id + "\",\"name\":\"" + name + "\",\"input\":" + input + "}";
    }

    private static String serverToolUse(String id, String name, String input) {
        return "{\"type\":\"server_tool_use\",\"id\":\"" + id + "\",\"name\":\"" + name + "\",\"input\":" + input
                + ",\"caller\":{\"type\":\"direct\"}}";
    }

    private static String answer(String sourceRef) {
        return textBlock(answerJson(sourceRef));
    }

    private static String textBlock(String text) {
        return FakeProvider.JSON.createObjectNode().put("type", "text").put("text", text).toString();
    }

    private static String answerJson(String sourceRef) {
        return """
                {"title":"Título","summary":"Resumo","sections":[{"heading":"H","body":"B"}],"metrics":[],
                "claims":[{"text":"Fato","kind":"FACT","citations":[{"sourceRef":"%s","quote":"trecho"}]}],
                "openQuestions":["?"]}""".formatted(sourceRef);
    }
}
