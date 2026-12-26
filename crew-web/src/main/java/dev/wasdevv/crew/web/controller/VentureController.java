package dev.wasdevv.crew.web.controller;

import dev.wasdevv.crew.application.cost.CostService;
import dev.wasdevv.crew.application.port.AgentCatalogSource;
import dev.wasdevv.crew.application.port.UncostedCall;
import dev.wasdevv.crew.application.venture.VentureService;
import dev.wasdevv.crew.application.venture.VentureService.NewVenture;
import dev.wasdevv.crew.domain.DomainException;
import dev.wasdevv.crew.domain.catalog.AgentDefinition;
import dev.wasdevv.crew.domain.venture.Venture;
import dev.wasdevv.crew.web.security.CrewUser;
import dev.wasdevv.crew.web.view.BudgetInput;
import dev.wasdevv.crew.web.view.CostCallView;
import dev.wasdevv.crew.web.view.Formats;
import dev.wasdevv.crew.web.view.Problems;
import dev.wasdevv.crew.web.view.TypedText;
import dev.wasdevv.crew.web.view.VentureListView;
import dev.wasdevv.crew.web.view.VentureView;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/ventures")
public final class VentureController {

    private static final int LAST_PAGE = 100_000;

    private final VentureService ventures;
    private final CostService costs;
    private final AgentCatalogSource catalog;
    private final Formats formats;
    private final Problems problems;

    public VentureController(
            VentureService ventures,
            CostService costs,
            AgentCatalogSource catalog,
            Formats formats,
            Problems problems) {
        this.ventures = ventures;
        this.costs = costs;
        this.catalog = catalog;
        this.formats = formats;
        this.problems = problems;
    }

    @GetMapping
    public String list(
            @RequestParam(defaultValue = "1") int page, @AuthenticationPrincipal CrewUser user, Model model) {
        int wanted = Math.clamp(page, 1, LAST_PAGE);
        VentureListView view = VentureListView.of(
                ventures.list(user.id(), wanted - 1), catalog.catalog().all().size(), formats);
        if (wanted > view.pages()) {
            return "redirect:/ventures?page=" + view.pages();
        }
        model.addAttribute("list", view);
        return "ventures";
    }

    @GetMapping("/new")
    public String blank(Model model) {
        model.addAttribute("form", VentureForm.EMPTY);
        return "venture/new";
    }

    @PostMapping
    public ModelAndView create(@ModelAttribute VentureForm form, @AuthenticationPrincipal CrewUser user) {
        try {
            Venture created = ventures.create(new NewVenture(
                    user.id(),
                    form.name(),
                    form.pitch(),
                    form.market(),
                    BudgetInput.toCents(form.budget()),
                    form.extraInstructions()));
            return new ModelAndView("redirect:/ventures/" + created.id());
        } catch (DomainException problem) {
            ModelAndView retry = new ModelAndView("venture/new", HttpStatus.UNPROCESSABLE_ENTITY);
            retry.addObject("form", form);
            retry.addObject("problem", problems.describe(problem));
            return retry;
        }
    }

    @GetMapping("/{id}/settings")
    public String settings(@PathVariable UUID id, @AuthenticationPrincipal CrewUser user, Model model) {
        Venture venture = ventures.get(id, user.id());
        model.addAttribute("venture", VentureView.of(venture));
        model.addAttribute("budget", formats.budgetInput(venture.budget()));
        model.addAttribute("extraInstructions", venture.extraInstructions());
        model.addAllAttributes(costLists(id, user));
        return "venture/settings";
    }

    @PostMapping("/{id}/settings")
    public ModelAndView reconfigure(
            @PathVariable UUID id,
            @RequestParam(defaultValue = "") String budget,
            @RequestParam(defaultValue = "") String extraInstructions,
            @AuthenticationPrincipal CrewUser user,
            RedirectAttributes flash) {
        try {
            ventures.reconfigure(
                    id, user.id(), BudgetInput.toCents(budget), TypedText.normalize(extraInstructions));
            flash.addFlashAttribute("notice", problems.text("notice.settings"));
            return new ModelAndView("redirect:/ventures/" + id + "/settings");
        } catch (DomainException problem) {
            ModelAndView retry = new ModelAndView("venture/settings", HttpStatus.UNPROCESSABLE_ENTITY);
            retry.addObject("venture", VentureView.of(ventures.get(id, user.id())));
            retry.addObject("budget", budget);
            retry.addObject("extraInstructions", extraInstructions);
            retry.addObject("problem", problems.describe(problem));
            retry.addAllObjects(costLists(id, user));
            return retry;
        }
    }

    private Map<String, List<CostCallView>> costLists(UUID id, CrewUser user) {
        List<UncostedCall> calls = costs.uncosted(id, user.id());
        Map<String, String> names = catalog.catalog().all().stream()
                .collect(Collectors.toMap(AgentDefinition::id, AgentDefinition::name));
        return Map.of(
                "uncosted", CostCallView.pending(calls, names, formats),
                "reported", CostCallView.reported(calls, names, formats));
    }
}
