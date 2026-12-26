package dev.wasdevv.crew.web.view;

import dev.wasdevv.crew.domain.DomainException;
import dev.wasdevv.crew.domain.cost.Money;
import java.math.BigDecimal;
import java.util.regex.Pattern;

public final class CostInput {

    private static final Pattern PLAIN = Pattern.compile("\\d{1,6}([.,]\\d{1,6})?");
    private static final Pattern AMBIGUOUS = Pattern.compile("0*[1-9]\\d*\\.\\d{3}");

    private CostInput() {}

    public static Money parse(String typed) {
        String text = typed == null ? "" : typed.strip().replaceFirst("(?i)^us\\$\\s*", "");
        if (text.isEmpty()) {
            throw new DomainException("cost.required", "Digite o valor cobrado. Se não houve cobrança, digite 0");
        }
        if (AMBIGUOUS.matcher(text).matches()) {
            throw new DomainException("cost.ambiguous", "Use vírgula para separar os centavos, por exemplo 1,234");
        }
        if (!PLAIN.matcher(text).matches()) {
            throw new DomainException(
                    "cost.unreadable", "Escreva um valor em dólares com até 6 casas decimais, por exemplo 0,0123");
        }
        return new Money(new BigDecimal(text.replace(',', '.')).movePointRight(6).longValueExact());
    }
}
