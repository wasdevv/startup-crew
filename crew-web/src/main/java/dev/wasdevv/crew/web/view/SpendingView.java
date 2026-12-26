package dev.wasdevv.crew.web.view;

import dev.wasdevv.crew.application.port.CostLedger.Spending;
import dev.wasdevv.crew.domain.cost.Money;
import java.util.Locale;

public record SpendingView(String spent, String budget, String fill, String level, boolean partial, boolean includesReported) {

    public static SpendingView of(Spending spending, Money budget, Formats formats) {
        double share = Math.min(1, (double) spending.known().micros() / budget.micros());
        boolean exhausted = !budget.covers(spending.known());
        String level = exhausted ? "exhausted" : share >= 0.8 ? "near" : "ok";
        return new SpendingView(
                formats.cost(spending.known(), spending.partial()),
                formats.money(budget),
                String.format(Locale.ROOT, "%.1f%%", share * 100),
                level,
                spending.partial(),
                spending.includesReported());
    }

    public boolean exhausted() {
        return level.equals("exhausted");
    }
}
