package dev.wasdevv.crew.web.controller;

import dev.wasdevv.crew.application.port.AgentCatalogSource;
import dev.wasdevv.crew.web.view.AgentView;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public final class AgentController {

    private final AgentCatalogSource catalog;

    public AgentController(AgentCatalogSource catalog) {
        this.catalog = catalog;
    }

    @GetMapping("/agents")
    public String list(Model model) {
        model.addAttribute("agents", AgentView.all(catalog.catalog()));
        return "agents";
    }
}
