package dev.wasdevv.crew.web.view;

import dev.wasdevv.crew.domain.cost.Money;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

public final class Formats {

    private static final Locale LOCALE = Locale.of("pt", "BR");
    private static final BigDecimal MICROS = BigDecimal.valueOf(1_000_000);
    private static final long ONE_CENT = 10_000;
    private static final long SMALLEST_SHOWN = 100;

    private final DateTimeFormatter dateTime;
    private final DateTimeFormatter time;

    public Formats(ZoneId zone) {
        this.dateTime = DateTimeFormatter.ofPattern("d 'de' MMM 'de' uuuu, HH:mm", LOCALE).withZone(zone);
        this.time = DateTimeFormatter.ofPattern("dd/MM HH:mm:ss", LOCALE).withZone(zone);
    }

    public String money(Money value) {
        long micros = value.micros();
        if (micros > 0 && micros < SMALLEST_SHOWN) {
            return "menos de US$ 0,0001";
        }
        boolean tiny = micros > 0 && micros < ONE_CENT;
        return "US$ " + decimal(value, tiny ? "0.0000" : "#,##0.00");
    }

    public String budgetInput(Money value) {
        return decimal(value, "0.00");
    }

    public String cost(Money known, boolean partial) {
        if (!partial) {
            return money(known);
        }
        return known.micros() == 0 ? "custo desconhecido" : "ao menos " + money(known);
    }

    public String cost(Money known, boolean partial, boolean includesReported) {
        String text = cost(known, partial);
        return includesReported ? text + " (inclui valor informado)" : text;
    }

    public String exact(Money value) {
        return "US$ " + decimal(value, "#,##0.00####");
    }

    public String dateTime(Instant at) {
        return at == null ? "" : dateTime.format(at).replace(".", "");
    }

    public String time(Instant at) {
        return at == null ? "" : time.format(at);
    }

    public String duration(Instant from, Instant to) {
        if (from == null || to == null || to.isBefore(from)) {
            return "";
        }
        Duration spent = Duration.between(from, to);
        if (spent.toMinutes() == 0) {
            return Math.max(1, spent.toSeconds()) + " s";
        }
        return spent.toHours() == 0
                ? spent.toMinutes() + " min"
                : spent.toHours() + " h " + spent.toMinutesPart() + " min";
    }

    private static String decimal(Money value, String pattern) {
        DecimalFormat format = new DecimalFormat(pattern, DecimalFormatSymbols.getInstance(LOCALE));
        format.setRoundingMode(RoundingMode.HALF_UP);
        return format.format(BigDecimal.valueOf(value.micros()).divide(MICROS));
    }
}
