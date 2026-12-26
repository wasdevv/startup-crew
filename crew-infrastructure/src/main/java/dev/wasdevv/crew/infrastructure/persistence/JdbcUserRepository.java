package dev.wasdevv.crew.infrastructure.persistence;

import dev.wasdevv.crew.application.port.UserAccount;
import dev.wasdevv.crew.application.port.UserRepository;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;

public final class JdbcUserRepository implements UserRepository {

    private final JdbcClient jdbc;

    public JdbcUserRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<UserAccount> findByEmail(String email) {
        return jdbc.sql("SELECT id, email, password_hash FROM users WHERE lower(email) = lower(:email)")
                .param("email", email)
                .query((row, number) -> new UserAccount(
                        SqlValues.uuid(row, "id"), row.getString("email"), row.getString("password_hash")))
                .optional();
    }

    @Override
    public boolean insert(UserAccount account) {
        return jdbc.sql("""
                        INSERT INTO users (id, email, password_hash)
                        VALUES (:id, :email, :passwordHash)
                        ON CONFLICT ((lower(email))) DO NOTHING
                        """)
                .param("id", account.id())
                .param("email", account.email())
                .param("passwordHash", account.passwordHash())
                .update() == 1;
    }
}
