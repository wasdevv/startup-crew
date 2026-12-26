package dev.wasdevv.crew.web.config;

import java.nio.charset.StandardCharsets;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("crew.admin")
public record AdminProperties(String email, String password) {

    private static final int MIN_PASSWORD_LENGTH = 12;
    private static final int MAX_PASSWORD_BYTES = 72;

    public AdminProperties {
        email = email == null ? "" : email.strip();
        if (!email.matches("[^@\\s]+@[^@\\s]+") || email.length() > 254) {
            throw new IllegalStateException("Defina CREW_ADMIN_EMAIL com um e-mail válido");
        }
        if (password == null || password.isBlank()) {
            throw new IllegalStateException("Defina CREW_ADMIN_PASSWORD: não existe senha padrão");
        }
        if (password.length() < MIN_PASSWORD_LENGTH) {
            throw new IllegalStateException(
                    "CREW_ADMIN_PASSWORD precisa de ao menos " + MIN_PASSWORD_LENGTH + " caracteres");
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES) {
            throw new IllegalStateException("CREW_ADMIN_PASSWORD passa de " + MAX_PASSWORD_BYTES + " bytes");
        }
    }

    @Override
    public String toString() {
        return "AdminProperties[email=" + email + "]";
    }
}
