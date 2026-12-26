package dev.wasdevv.crew.infrastructure.knowledge;

import com.pgvector.PGvector;
import dev.wasdevv.crew.application.port.KnowledgeRepository;
import dev.wasdevv.crew.domain.knowledge.Chunk;
import dev.wasdevv.crew.domain.knowledge.DocumentOrigin;
import dev.wasdevv.crew.domain.knowledge.KnowledgeDocument;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;

public final class JdbcKnowledgeRepository implements KnowledgeRepository {

    private static final int BATCH = 200;
    private static final int CANDIDATES = 50;
    private static final String DOCUMENT =
            "d.id, d.venture_id, d.run_id, d.origin, d.name, d.content_hash, d.chunk_count, d.created_at";

    private static final String SEARCH = """
            WITH terms AS (
                SELECT count(*) AS total,
                       array_agg(term::tsquery) AS each_term,
                       string_agg(term, ' | ')::tsquery AS any_term
                FROM (
                    SELECT '''' || replace(replace(lexeme, '\\', '\\\\'), '''', '''''') || '''' AS term
                    FROM unnest(tsvector_to_array(to_tsvector('portuguese', :text))) AS lexeme
                ) AS quoted
            ),
            scoped AS MATERIALIZED (
                SELECT c.document_id, c.position,
                       coalesce(nullif(1 - (c.embedding <=> :query), 'NaN'), 0) AS similarity,
                       (SELECT count(*) FROM unnest(t.each_term) AS term WHERE c.search @@ term)::float8
                           / nullif(t.total, 0) AS coverage
                FROM documents d
                JOIN document_chunks c ON c.document_id = d.id
                LEFT JOIN agent_runs r ON r.id = d.run_id
                CROSS JOIN terms t
                WHERE d.venture_id = :venture
                  AND c.embedding_model = :model
                  AND (d.run_id IS NULL OR r.status = 'APPROVED')
            ),
            nearest AS (
                SELECT document_id, position,
                       row_number() OVER (ORDER BY similarity DESC, document_id, position) AS place
                FROM scoped
                WHERE similarity >= :minSimilarity
                ORDER BY place
                LIMIT :candidates
            ),
            matching AS (
                SELECT s.document_id, s.position,
                       row_number() OVER (
                           ORDER BY s.coverage DESC, ts_rank_cd(c.search, t.any_term) DESC, s.document_id, s.position
                       ) AS place
                FROM scoped s
                JOIN document_chunks c ON c.document_id = s.document_id AND c.position = s.position
                CROSS JOIN terms t
                WHERE s.coverage >= :minCoverage
                ORDER BY place
                LIMIT :candidates
            ),
            fused AS (
                SELECT document_id, position, sum(1.0 / (60 + place)) AS score
                FROM (SELECT * FROM nearest UNION ALL SELECT * FROM matching) AS ranked
                GROUP BY document_id, position
            )
            SELECT %s, c.position, c.location, c.body, s.similarity
            FROM fused f
            JOIN scoped s ON s.document_id = f.document_id AND s.position = f.position
            JOIN document_chunks c ON c.document_id = f.document_id AND c.position = f.position
            JOIN documents d ON d.id = f.document_id
            ORDER BY f.score DESC, s.similarity DESC, f.document_id, f.position
            LIMIT :limit
            """.formatted(DOCUMENT);

    private final JdbcTemplate template;
    private final JdbcClient jdbc;
    private final SearchThresholds thresholds;

    public JdbcKnowledgeRepository(JdbcTemplate template, SearchThresholds thresholds) {
        this.template = template;
        this.jdbc = JdbcClient.create(template);
        this.thresholds = thresholds;
    }

    @Override
    public boolean save(KnowledgeDocument document, List<EmbeddedChunk> chunks) {
        int inserted = jdbc.sql("""
                        INSERT INTO documents (id, venture_id, run_id, origin, name, content_hash, chunk_count, created_at)
                        VALUES (:id, :venture, :run, :origin, :name, :hash, :chunks, :createdAt)
                        ON CONFLICT DO NOTHING
                        """)
                .param("id", document.id())
                .param("venture", document.ventureId())
                .param("run", document.runId(), Types.OTHER)
                .param("origin", document.origin().name())
                .param("name", document.name())
                .param("hash", document.contentHash())
                .param("chunks", document.chunkCount())
                .param("createdAt", document.createdAt().atOffset(ZoneOffset.UTC))
                .update();
        if (inserted == 0) {
            return false;
        }
        template.batchUpdate(
                """
                INSERT INTO document_chunks (document_id, position, location, body, embedding_model, embedding)
                VALUES (?, ?, ?, ?, ?, ?)
                """,
                chunks,
                BATCH,
                (statement, embedded) -> {
                    statement.setObject(1, document.id());
                    statement.setInt(2, embedded.chunk().position());
                    statement.setString(3, embedded.chunk().location());
                    statement.setString(4, embedded.chunk().text());
                    statement.setString(5, embedded.embeddingModel());
                    statement.setObject(6, new PGvector(embedded.embedding()));
                });
        return true;
    }

    @Override
    public void replaceByRun(KnowledgeDocument document, List<EmbeddedChunk> chunks) {
        jdbc.sql("SELECT id FROM ventures WHERE id = :venture FOR KEY SHARE")
                .param("venture", document.ventureId())
                .query(UUID.class)
                .optional();
        jdbc.sql("SELECT id FROM agent_runs WHERE id = :run FOR NO KEY UPDATE")
                .param("run", document.runId())
                .query(UUID.class)
                .optional();
        deleteByRun(document.runId());
        if (!save(document, chunks)) {
            throw new IllegalStateException("run index was not replaced: " + document.runId());
        }
    }

    @Override
    public Optional<KnowledgeDocument> findByHash(UUID ventureId, String contentHash) {
        return jdbc.sql("SELECT " + DOCUMENT
                        + " FROM documents d WHERE d.venture_id = :venture AND d.content_hash = :hash")
                .param("venture", ventureId)
                .param("hash", contentHash)
                .query((row, index) -> document(row))
                .optional();
    }

    @Override
    public List<KnowledgeDocument> list(UUID ventureId) {
        return jdbc.sql("SELECT " + DOCUMENT
                        + " FROM documents d WHERE d.venture_id = :venture ORDER BY d.created_at DESC, d.id")
                .param("venture", ventureId)
                .query((row, index) -> document(row))
                .list();
    }

    @Override
    public boolean delete(UUID ventureId, UUID documentId) {
        return jdbc.sql("DELETE FROM documents WHERE id = :id AND venture_id = :venture")
                        .param("id", documentId)
                        .param("venture", ventureId)
                        .update()
                > 0;
    }

    @Override
    public void deleteByRun(UUID runId) {
        jdbc.sql("DELETE FROM documents WHERE run_id = :run").param("run", runId).update();
    }

    @Override
    public List<ChunkHit> search(UUID ventureId, String embeddingModel, float[] query, String text, int limit) {
        return jdbc.sql(SEARCH)
                .param("text", text)
                .param("query", new PGvector(query))
                .param("venture", ventureId)
                .param("model", embeddingModel)
                .param("minSimilarity", thresholds.minSimilarity())
                .param("minCoverage", thresholds.minTermCoverage())
                .param("candidates", Math.max(CANDIDATES, limit))
                .param("limit", limit)
                .query((row, index) -> new ChunkHit(
                        document(row),
                        new Chunk(row.getInt("position"), row.getString("location"), row.getString("body")),
                        row.getDouble("similarity")))
                .list();
    }

    private static KnowledgeDocument document(ResultSet row) throws SQLException {
        return new KnowledgeDocument(
                row.getObject("id", UUID.class),
                row.getObject("venture_id", UUID.class),
                row.getObject("run_id", UUID.class),
                DocumentOrigin.valueOf(row.getString("origin")),
                row.getString("name"),
                row.getString("content_hash"),
                row.getInt("chunk_count"),
                row.getObject("created_at", OffsetDateTime.class).toInstant());
    }
}
