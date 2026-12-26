package dev.wasdevv.crew.application.crew;

import dev.wasdevv.crew.domain.source.Source;
import dev.wasdevv.crew.domain.source.SourceType;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class SourceRegistry {

    private final Map<String, Source> byKey = new LinkedHashMap<>();

    synchronized Source register(String key, SourceType type, String title, String location, String text) {
        Source incoming = new Source("S" + (byKey.size() + 1), type, clean(title), clean(location), clean(text));
        return byKey.merge(key, incoming, SourceRegistry::merge);
    }

    synchronized List<Source> all() {
        return List.copyOf(byKey.values());
    }

    private static Source merge(Source known, Source incoming) {
        if (!incoming.hasText() || known.text().contains(incoming.text())) {
            return known;
        }
        String text = known.hasText() ? known.text() + "\n\n" + incoming.text() : incoming.text();
        String title = incoming.title().isBlank() ? known.title() : incoming.title();
        return new Source(known.ref(), incoming.type(), title, known.location(), text);
    }

    private static String clean(String value) {
        return value == null ? "" : value.replace("\0", "").strip();
    }
}
