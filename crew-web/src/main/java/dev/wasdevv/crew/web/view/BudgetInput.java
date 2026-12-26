package dev.wasdevv.crew.web.view;

import dev.wasdevv.crew.domain.DomainException;
import java.math.BigDecimal;
import java.util.regex.Pattern;

public final class BudgetInput {

    private static final Pattern WITH_COMMA = Pattern.compile("(\\d{1,6}|\\d{1,3}(\\.\\d{3}))(,\\d{1,2})?");
    private static final Pattern WITH_POINT = Pattern.compile("\\d{1,6}\\.\\d{1,2}");

    private BudgetInput() {}

    public static long toCents(String typed) {
        String text = typed == null ? "" : typed.strip().replaceFirst("(?i)^us\\$\\s*", "");
        if (WITH_POINT.matcher(text).matches()) {
            return cents(text);
        }
        if (WITH_COMMA.matcher(text).matches()) {
            return cents(text.replace(".", "").replace(',', '.'));
        }
        throw new DomainException("budget.unreadable", "Escreva o teto como um valor em dólares, por exemplo 5,00");
    }

    private static long cents(String plain) {
        return new BigDecimal(plain).movePointRight(2).longValueExact();
    }
}
