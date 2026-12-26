package dev.wasdevv.crew.infrastructure.llm;

import com.anthropic.core.JsonValue;
import java.util.Map;

final class ToolInput {

    private ToolInput() {}

    static Map<?, ?> of(JsonValue input) {
        return input.convert(Object.class) instanceof Map<?, ?> fields ? fields : Map.of();
    }

    static String text(Map<?, ?> input, String field) {
        return input.get(field) instanceof String value ? value.strip() : "";
    }
}
