package dev.wasdevv.crew.web.security;

import dev.wasdevv.crew.application.port.UserAccount;
import dev.wasdevv.crew.application.port.UserRepository;
import java.util.Locale;
import java.util.UUID;
import org.springframework.security.crypto.password.PasswordEncoder;

public final class AdminBootstrap {

    private final UserRepository users;
    private final PasswordEncoder encoder;

    public AdminBootstrap(UserRepository users, PasswordEncoder encoder) {
        this.users = users;
        this.encoder = encoder;
    }

    public void ensure(String email, String password) {
        String normalized = normalize(email);
        if (users.findByEmail(normalized).isEmpty()) {
            users.insert(new UserAccount(UUID.randomUUID(), normalized, encoder.encode(password)));
        }
    }

    static String normalize(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }
}
