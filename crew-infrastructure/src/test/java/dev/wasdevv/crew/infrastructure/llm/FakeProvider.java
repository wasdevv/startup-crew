package dev.wasdevv.crew.infrastructure.llm;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;

final class FakeProvider implements AutoCloseable {

    static final JsonMapper JSON = JsonMapper.builder().build();

    private final HttpServer server;
    private final Queue<Reply> replies = new ConcurrentLinkedQueue<>();
    private final List<JsonNode> requests = new CopyOnWriteArrayList<>();
    private final List<String> betas = new CopyOnWriteArrayList<>();

    FakeProvider() {
        try {
            server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
        server.createContext("/v1/messages", this::handle);
        server.start();
    }

    String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    List<JsonNode> requests() {
        return requests;
    }

    List<String> betas() {
        return betas;
    }

    FakeProvider reply(String stopReason, String usage, String... blocks) {
        return replyFrom("claude-opus-5-6", stopReason, usage, blocks);
    }

    FakeProvider replyFrom(String model, String stopReason, String usage, String... blocks) {
        replies.add(new Reply(200, Map.of(), events(model, stopReason, usage, blocks)));
        return this;
    }

    FakeProvider cutAfterStart(String usage) {
        replies.add(new Reply(200, Map.of(), start("claude-opus-5-6", usage)));
        return this;
    }

    FakeProvider errorInStream(String type) {
        replies.add(new Reply(200, Map.of(), event("error", errorBody(type, "null"))));
        return this;
    }

    FakeProvider error(int status, String type, Map<String, String> headers) {
        return error(status, type, headers, "null");
    }

    FakeProvider error(int status, String type, Map<String, String> headers, String details) {
        replies.add(new Reply(status, headers, errorBody(type, details)));
        return this;
    }

    @Override
    public void close() {
        server.stop(0);
    }

    static JsonNode json(String text) {
        try {
            return JSON.readTree(text);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    static ArrayNode array(String... blocks) {
        ArrayNode array = JSON.createArrayNode();
        for (String block : blocks) {
            array.add(json(block));
        }
        return array;
    }

    private static String errorBody(String type, String details) {
        return """
                {"type":"error","error":{"type":"%s","message":"segredo-do-payload","details":%s},"request_id":"req_1"}"""
                .formatted(type, details);
    }

    private static String start(String model, String usage) {
        ObjectNode message = (ObjectNode) json("""
                {"id":"msg_1","type":"message","role":"assistant","content":[],"stop_reason":null,"stop_sequence":null}""");
        message.put("model", model);
        ObjectNode opening = (ObjectNode) json(usage);
        opening.remove(List.of("iterations", "server_tool_use"));
        opening.put("output_tokens", 1);
        message.set("usage", opening);
        ObjectNode event = JSON.createObjectNode().put("type", "message_start");
        event.set("message", message);
        return event("message_start", event.toString());
    }

    private static String events(String model, String stopReason, String usage, String... blocks) {
        StringBuilder stream = new StringBuilder(start(model, usage));
        for (int index = 0; index < blocks.length; index++) {
            stream.append(block(index, (ObjectNode) json(blocks[index])));
        }
        ObjectNode end = JSON.createObjectNode().put("type", "message_delta");
        end.putObject("delta").put("stop_reason", stopReason).putNull("stop_sequence");
        ObjectNode closing = (ObjectNode) json(usage);
        closing.remove("cache_creation");
        end.set("usage", closing);
        return stream.append(event("message_delta", end.toString()))
                .append(event("message_stop", "{\"type\":\"message_stop\"}"))
                .toString();
    }

    private static String block(int index, ObjectNode block) {
        List<ObjectNode> deltas = new ArrayList<>();
        ObjectNode opening = block.deepCopy();
        switch (block.get("type").asText()) {
            case "text" -> {
                opening.put("text", "");
                String text = block.get("text").asText();
                int half = text.length() / 2;
                deltas.add(delta("text_delta").put("text", text.substring(0, half)));
                deltas.add(delta("text_delta").put("text", text.substring(half)));
            }
            case "thinking" -> {
                opening.put("thinking", "").put("signature", "");
                deltas.add(delta("thinking_delta").put("thinking", block.get("thinking").asText()));
                deltas.add(delta("signature_delta").put("signature", block.get("signature").asText()));
            }
            case "tool_use", "server_tool_use" -> {
                opening.putObject("input");
                deltas.add(delta("input_json_delta").put("partial_json", block.get("input").toString()));
            }
            default -> {}
        }
        ObjectNode started = JSON.createObjectNode().put("type", "content_block_start").put("index", index);
        started.set("content_block", opening);
        StringBuilder events = new StringBuilder(event("content_block_start", started.toString()));
        for (ObjectNode delta : deltas) {
            ObjectNode event = JSON.createObjectNode().put("type", "content_block_delta").put("index", index);
            event.set("delta", delta);
            events.append(event("content_block_delta", event.toString()));
        }
        ObjectNode stopped = JSON.createObjectNode().put("type", "content_block_stop").put("index", index);
        return events.append(event("content_block_stop", stopped.toString())).toString();
    }

    private static ObjectNode delta(String type) {
        return JSON.createObjectNode().put("type", type);
    }

    private static String event(String name, String data) {
        return "event: " + name + "\ndata: " + data + "\n\n";
    }

    private void handle(HttpExchange exchange) throws IOException {
        requests.add(JSON.readTree(exchange.getRequestBody().readAllBytes()));
        betas.add(String.join(",", exchange.getRequestHeaders().getOrDefault("anthropic-beta", List.of())));
        Reply reply = replies.remove();
        reply.headers().forEach(exchange.getResponseHeaders()::set);
        exchange.getResponseHeaders()
                .set("content-type", reply.status() == 200 ? "text/event-stream" : "application/json");
        byte[] body = reply.body().getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(reply.status(), body.length);
        exchange.getResponseBody().write(body);
        exchange.close();
    }

    private record Reply(int status, Map<String, String> headers, String body) {}
}
