package dev.wasdevv.crew.infrastructure.persistence;

import dev.wasdevv.crew.application.port.SourceRepository;
import dev.wasdevv.crew.domain.source.Source;
import dev.wasdevv.crew.domain.source.SourceType;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.jdbc.core.simple.JdbcClient;

public final class JdbcSourceRepository implements SourceRepository {

    private final JdbcClient jdbc;

    public JdbcSourceRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void saveAll(UUID runId, List<Source> sources) {
        if (sources.isEmpty()) {
            return;
        }
        jdbc.sql("""
                        INSERT INTO sources (run_id, position, ref, type, title, location, body)
                        SELECT :runId, last.position + item.number, item.ref, item.type, item.title, item.location, item.body
                        FROM (SELECT coalesce(max(position), 0) AS position FROM sources WHERE run_id = :runId) last,
                             unnest(CAST(:refs AS text[]), CAST(:types AS text[]), CAST(:titles AS text[]),
                                    CAST(:locations AS text[]), CAST(:bodies AS text[]))
                                 WITH ORDINALITY AS item (ref, type, title, location, body, number)
                        """)
                .param("runId", runId)
                .param("refs", column(sources, Source::ref))
                .param("types", column(sources, source -> source.type().name()))
                .param("titles", column(sources, Source::title))
                .param("locations", column(sources, Source::location))
                .param("bodies", column(sources, Source::text))
                .update();
    }

    @Override
    public List<Source> findByRun(UUID runId) {
        return jdbc.sql("""
                        SELECT ref, type, title, location, body FROM sources
                        WHERE run_id = :runId ORDER BY position
                        """)
                .param("runId", runId)
                .query((row, number) -> new Source(
                        row.getString("ref"),
                        SourceType.valueOf(row.getString("type")),
                        row.getString("title"),
                        row.getString("location"),
                        row.getString("body")))
                .list();
    }

    private static String[] column(List<Source> sources, Function<Source, String> field) {
        return sources.stream()
                .map(field)
                .map(value -> value == null ? "" : SqlValues.text(value))
                .toArray(String[]::new);
    }
}
