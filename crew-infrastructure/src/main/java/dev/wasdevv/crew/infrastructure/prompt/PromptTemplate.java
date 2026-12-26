package dev.wasdevv.crew.infrastructure.prompt;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class PromptTemplate {

    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{([a-z][a-z0-9_.-]*)}}");

    private final List<Part> parts;

    private PromptTemplate(List<Part> parts) {
        this.parts = List.copyOf(parts);
    }

    static PromptTemplate parse(String location, String text) {
        List<Part> parts = new ArrayList<>();
        Matcher matcher = PLACEHOLDER.matcher(text);
        int end = 0;
        while (matcher.find()) {
            parts.add(literal(location, text.substring(end, matcher.start())));
            parts.add(new Part(matcher.group(1), true));
            end = matcher.end();
        }
        parts.add(literal(location, text.substring(end)));
        return new PromptTemplate(parts);
    }

    Set<String> names() {
        Set<String> names = new TreeSet<>();
        parts.stream().filter(Part::placeholder).forEach(part -> names.add(part.text()));
        return names;
    }

    PromptTemplate with(Map<String, String> values) {
        return new PromptTemplate(parts.stream()
                .map(part -> part.placeholder() && values.containsKey(part.text())
                        ? new Part(values.get(part.text()), false)
                        : part)
                .toList());
    }

    String render(Map<String, String> values) {
        StringBuilder text = new StringBuilder();
        for (Part part : parts) {
            if (part.placeholder() && !values.containsKey(part.text())) {
                throw new IllegalStateException("Variável sem valor: " + part.text());
            }
            text.append(part.placeholder() ? values.get(part.text()) : part.text());
        }
        return text.toString().strip();
    }

    String source() {
        StringBuilder text = new StringBuilder();
        parts.forEach(part -> text.append(part.placeholder() ? "{{" + part.text() + "}}" : part.text()));
        return text.toString();
    }

    private static Part literal(String location, String text) {
        if (text.contains("{{") || text.contains("}}")) {
            throw new PromptConfigurationException(
                    location, "variável mal escrita; use {{nome}}, em minúsculas e sem espaços");
        }
        return new Part(text, false);
    }

    private record Part(String text, boolean placeholder) {}
}
