package dev.wasdevv.crew.web.controller;

import dev.wasdevv.crew.web.view.TypedText;

public record VentureForm(String name, String pitch, String market, String budget, String extraInstructions) {

    static final VentureForm EMPTY = new VentureForm("", "", "", "5,00", "");

    public VentureForm {
        name = TypedText.normalize(name);
        pitch = TypedText.normalize(pitch);
        market = TypedText.normalize(market);
        budget = TypedText.normalize(budget);
        extraInstructions = TypedText.normalize(extraInstructions);
    }
}
