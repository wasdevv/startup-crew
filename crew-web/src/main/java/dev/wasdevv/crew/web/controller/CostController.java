package dev.wasdevv.crew.web.controller;

import dev.wasdevv.crew.application.cost.CostService;
import dev.wasdevv.crew.domain.DomainException;
import dev.wasdevv.crew.web.security.CrewUser;
import dev.wasdevv.crew.web.view.CostInput;
import dev.wasdevv.crew.web.view.Problems;
import dev.wasdevv.crew.web.view.TypedText;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public final class CostController {

    private static final int LONGEST_TYPED = 40;

    private final CostService costs;
    private final Problems problems;

    public CostController(CostService costs, Problems problems) {
        this.costs = costs;
        this.problems = problems;
    }

    @PostMapping("/ventures/{id}/calls/{callId}/cost")
    public String report(
            @PathVariable UUID id,
            @PathVariable long callId,
            @RequestParam(defaultValue = "") String value,
            @RequestParam(defaultValue = "") String from,
            @AuthenticationPrincipal CrewUser user,
            RedirectAttributes flash) {
        try {
            costs.report(id, user.id(), callId, CostInput.parse(value));
            flash.addFlashAttribute("notice", problems.text("notice.cost_reported"));
        } catch (DomainException problem) {
            String typed = TypedText.normalize(value);
            flash.addFlashAttribute("problem", problems.describe(problem));
            flash.addFlashAttribute("refusedCall", callId);
            flash.addFlashAttribute("refusedValue", typed.substring(0, Math.min(LONGEST_TYPED, typed.length())));
        }
        return "redirect:/ventures/" + id + (from.equals("board") ? "" : "/settings");
    }
}
