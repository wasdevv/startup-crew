package dev.wasdevv.crew.infrastructure.prompt;

import dev.wasdevv.crew.domain.catalog.AgentDefinition;
import dev.wasdevv.crew.domain.catalog.AgentTool;
import dev.wasdevv.crew.domain.catalog.Effort;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.error.YAMLException;

final class AgentSettings {

    private static final Set<String> FIELDS = Set.of(
            "department", "position", "name", "mission", "dependsOn", "tools", "effort", "maxTurns", "promptVersion",
            "decides");

    private final String location;
    private final Map<?, ?> values;

    private AgentSettings(String location, Map<?, ?> values) {
        this.location = location;
        this.values = values;
    }

    static AgentSettings parse(String location, String yaml) {
        LoaderOptions options = new LoaderOptions();
        options.setAllowDuplicateKeys(false);
        options.setMaxAliasesForCollections(0);
        Object content;
        try {
            content = new Yaml(new SafeConstructor(options)).load(yaml);
        } catch (YAMLException error) {
            throw new PromptConfigurationException(location, "YAML inválido: " + error.getMessage(), error);
        }
        if (!(content instanceof Map<?, ?> values)) {
            throw new PromptConfigurationException(location, "o arquivo precisa ser uma lista de campos");
        }
        AgentSettings settings = new AgentSettings(location, values);
        Set<String> unknown = new TreeSet<>();
        values.keySet().stream().map(String::valueOf).filter(key -> !FIELDS.contains(key)).forEach(unknown::add);
        if (!unknown.isEmpty()) {
            throw settings.invalid(unknown.iterator().next(), "não existe; os campos são " + new TreeSet<>(FIELDS));
        }
        return settings;
    }

    AgentDefinition toDefinition(String id) {
        return new AgentDefinition(
                id,
                text("department"),
                positive("position"),
                text("name"),
                text("mission"),
                Set.copyOf(texts("dependsOn")),
                texts("tools").stream()
                        .map(tool -> option("tools", tool, AgentTool.class))
                        .collect(Collectors.toUnmodifiableSet()),
                String.valueOf(positive("promptVersion")),
                option("effort", text("effort"), Effort.class),
                positive("maxTurns"),
                flag("decides"));
    }

    PromptConfigurationException invalid(String field, String problem) {
        return new PromptConfigurationException(location, "campo '" + field + "' " + problem);
    }

    private String text(String field) {
        if (value(field) instanceof String text && !text.isBlank()) {
            return text.strip();
        }
        throw invalid(field, "precisa ser um texto não vazio");
    }

    private int positive(String field) {
        if (value(field) instanceof Integer number && number > 0) {
            return number;
        }
        throw invalid(field, "precisa ser um número inteiro maior que zero");
    }

    private boolean flag(String field) {
        if (value(field) instanceof Boolean flag) {
            return flag;
        }
        throw invalid(field, "precisa ser true ou false");
    }

    private List<String> texts(String field) {
        if (!(value(field) instanceof List<?> items)
                || !items.stream().allMatch(item -> item instanceof String text && !text.isBlank())) {
            throw invalid(field, "precisa ser uma lista de textos; use [] para nenhum");
        }
        List<String> texts = items.stream().map(item -> ((String) item).strip()).toList();
        if (new HashSet<>(texts).size() != texts.size()) {
            throw invalid(field, "tem item repetido");
        }
        return texts;
    }

    private Object value(String field) {
        Object value = values.get(field);
        if (value == null) {
            throw invalid(field, "é obrigatório");
        }
        return value;
    }

    private <E extends Enum<E>> E option(String field, String value, Class<E> type) {
        String options = Arrays.stream(type.getEnumConstants())
                .map(option -> option.name().toLowerCase(Locale.ROOT))
                .collect(Collectors.joining(", "));
        return Arrays.stream(type.getEnumConstants())
                .filter(option -> option.name().toLowerCase(Locale.ROOT).equals(value))
                .findFirst()
                .orElseThrow(() -> invalid(field, "tem o valor desconhecido '" + value + "'; use " + options));
    }
}
