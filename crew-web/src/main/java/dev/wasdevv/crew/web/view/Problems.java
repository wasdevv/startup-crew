package dev.wasdevv.crew.web.view;

import dev.wasdevv.crew.domain.DomainException;
import java.util.Locale;
import org.springframework.context.MessageSource;

public final class Problems {

    private static final Locale LOCALE = Locale.of("pt", "BR");

    private final MessageSource messages;

    public Problems(MessageSource messages) {
        this.messages = messages;
    }

    public String describe(DomainException problem) {
        return messages.getMessage("error." + problem.code(), null, problem.getMessage(), LOCALE);
    }

    public String text(String key, Object... arguments) {
        return messages.getMessage(key, arguments, LOCALE);
    }
}
