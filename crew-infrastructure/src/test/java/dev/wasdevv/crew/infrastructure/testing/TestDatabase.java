package dev.wasdevv.crew.infrastructure.testing;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;

public final class TestDatabase {

    public static final String URL_VARIABLE = "CREW_TEST_JDBC_URL";

    private final QueryCounter queries = new QueryCounter();
    private final DataSource dataSource;
    private final JdbcClient jdbc;
    private final PlatformTransactionManager transactionManager;

    private TestDatabase() {
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(url());
        config.setUsername(user());
        config.setPassword(password());
        config.setMaximumPoolSize(20);
        config.setMinimumIdle(0);
        config.setConnectionTimeout(10_000);
        config.addDataSourceProperty("options", "-c lock_timeout=10s");
        HikariDataSource pool = new HikariDataSource(config);
        recreateSchema(pool);
        Flyway.configure().dataSource(pool).load().migrate();
        dataSource = queries.wrap(pool);
        jdbc = JdbcClient.create(dataSource);
        transactionManager = new DataSourceTransactionManager(dataSource);
    }

    public static TestDatabase clean() {
        TestDatabase database = Shared.INSTANCE;
        database.truncate();
        return database;
    }

    public static String url() {
        return System.getenv(URL_VARIABLE);
    }

    public static String user() {
        return System.getenv().getOrDefault("CREW_TEST_DB_USER", "postgres");
    }

    public static String password() {
        return System.getenv().getOrDefault("CREW_TEST_DB_PASSWORD", "");
    }

    public DataSource dataSource() {
        return dataSource;
    }

    public JdbcClient jdbc() {
        return jdbc;
    }

    public PlatformTransactionManager transactionManager() {
        return transactionManager;
    }

    public QueryCounter queries() {
        return queries;
    }

    public UUID seedUser() {
        UUID id = UUID.randomUUID();
        jdbc.sql("INSERT INTO users (id, email, password_hash) VALUES (:id, :email, 'hash')")
                .param("id", id)
                .param("email", id + "@example.test")
                .update();
        return id;
    }

    public UUID seedVenture(UUID ownerId) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                        INSERT INTO ventures (id, owner_id, name, pitch, market, budget_micros, created_at)
                        VALUES (:id, :owner, 'Ideia', 'Descrição da ideia', 'Brasil', 5000000, now())
                        """)
                .param("id", id)
                .param("owner", ownerId)
                .update();
        return id;
    }

    public UUID seedRun(UUID ventureId, String agentId, int revision, String status) {
        UUID id = UUID.randomUUID();
        jdbc.sql("""
                        INSERT INTO agent_runs (id, venture_id, agent_id, revision, status, prompt_version, created_at)
                        VALUES (:id, :venture, :agent, :revision, :status, 'v1', :at)
                        """)
                .param("id", id)
                .param("venture", ventureId)
                .param("agent", agentId)
                .param("revision", revision)
                .param("status", status)
                .param("at", Instant.now().atOffset(ZoneOffset.UTC))
                .update();
        return id;
    }

    private void truncate() {
        String tables = jdbc.sql("""
                        SELECT string_agg(quote_ident(tablename), ', ') FROM pg_tables
                        WHERE schemaname = 'public' AND tablename <> 'flyway_schema_history'
                        """)
                .query(String.class)
                .single();
        jdbc.sql("TRUNCATE " + tables + " RESTART IDENTITY CASCADE").update();
    }

    private static void recreateSchema(DataSource target) {
        try (Connection connection = target.getConnection(); var statement = connection.createStatement()) {
            if (!connection.getCatalog().startsWith("crew_")) {
                throw new IllegalStateException("O banco de teste precisa ter nome iniciado por crew_");
            }
            statement.execute("DROP SCHEMA IF EXISTS public CASCADE");
            statement.execute("CREATE SCHEMA public");
        } catch (SQLException failure) {
            throw new IllegalStateException("Não foi possível preparar o banco de teste", failure);
        }
    }

    private static final class Shared {
        private static final TestDatabase INSTANCE = new TestDatabase();
    }
}
