package dev.wasdevv.crew.infrastructure.persistence;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.databind.ser.std.StdSerializer;
import dev.wasdevv.crew.application.port.DeliverableRepository;
import dev.wasdevv.crew.domain.deliverable.Deliverable;
import java.io.IOException;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;

public final class JdbcDeliverableRepository implements DeliverableRepository {

    private final JdbcClient jdbc;
    private final JsonMapper json = JsonMapper.builder()
            .disable(MapperFeature.AUTO_DETECT_IS_GETTERS)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .addModule(new SimpleModule().addSerializer(new StorableText()))
            .build();

    public JdbcDeliverableRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void save(UUID runId, Deliverable deliverable) {
        jdbc.sql("""
                        INSERT INTO deliverables (run_id, content, claims, unsupported_claims)
                        VALUES (:runId, CAST(:content AS jsonb), :claims, :unsupported)
                        """)
                .param("runId", runId)
                .param("content", write(deliverable))
                .param("claims", deliverable.claims().size())
                .param("unsupported", deliverable.unsupportedClaims())
                .update();
    }

    @Override
    public Optional<Deliverable> find(UUID runId) {
        return Optional.ofNullable(findAll(List.of(runId)).get(runId));
    }

    @Override
    public Map<UUID, Deliverable> findAll(Collection<UUID> runIds) {
        Map<UUID, Deliverable> found = new HashMap<>();
        if (!runIds.isEmpty()) {
            jdbc.sql("SELECT run_id, content FROM deliverables WHERE run_id = ANY(CAST(:ids AS uuid[]))")
                    .param("ids", SqlValues.uuids(runIds))
                    .query(row -> {
                        found.put(SqlValues.uuid(row, "run_id"), read(row.getString("content")));
                    });
        }
        return found;
    }

    private String write(Deliverable deliverable) {
        try {
            return json.writeValueAsString(deliverable);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Não foi possível gravar a entrega", failure);
        }
    }

    private Deliverable read(String content) {
        try {
            return json.readValue(content, Deliverable.class);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Não foi possível ler a entrega gravada", failure);
        }
    }

    private static final class StorableText extends StdSerializer<String> {

        private StorableText() {
            super(String.class);
        }

        @Override
        public void serialize(String value, JsonGenerator output, SerializerProvider provider) throws IOException {
            output.writeString(SqlValues.text(value));
        }
    }
}
