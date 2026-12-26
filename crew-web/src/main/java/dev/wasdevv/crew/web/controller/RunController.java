package dev.wasdevv.crew.web.controller;

import dev.wasdevv.crew.application.crew.CrewService;
import dev.wasdevv.crew.domain.DomainException;
import dev.wasdevv.crew.domain.run.AgentRun;
import dev.wasdevv.crew.web.security.CrewUser;
import dev.wasdevv.crew.web.view.Formats;
import dev.wasdevv.crew.web.view.Problems;
import dev.wasdevv.crew.web.view.RunView;
import dev.wasdevv.crew.web.view.TypedText;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/ventures/{id}/runs/{runId}")
public final class RunController {

    private final CrewService crew;
    private final Formats formats;
    private final Problems problems;

    public RunController(CrewService crew, Formats formats, Problems problems) {
        this.crew = crew;
        this.formats = formats;
        this.problems = problems;
    }

    @GetMapping
    public String show(
            @PathVariable UUID id, @PathVariable UUID runId, @AuthenticationPrincipal CrewUser user, Model model) {
        model.addAttribute("run", RunView.of(crew.run(id, runId, user.id()), formats));
        return "run/show";
    }

    @GetMapping("/live")
    public String fragment(
            @PathVariable UUID id, @PathVariable UUID runId, @AuthenticationPrincipal CrewUser user, Model model) {
        show(id, runId, user, model);
        return "run/show :: live";
    }

    @PostMapping("/approve")
    public String approve(
            @PathVariable UUID id,
            @PathVariable UUID runId,
            @AuthenticationPrincipal CrewUser user,
            RedirectAttributes flash) {
        try {
            crew.approve(id, runId, user.id());
            flash.addFlashAttribute("notice", problems.text("notice.approved"));
            return "redirect:/ventures/" + id;
        } catch (DomainException problem) {
            flash.addFlashAttribute("problem", problems.describe(problem));
            return here(id, runId);
        }
    }

    @PostMapping("/changes")
    public ModelAndView requestChanges(
            @PathVariable UUID id,
            @PathVariable UUID runId,
            @RequestParam(defaultValue = "") String feedback,
            @AuthenticationPrincipal CrewUser user,
            RedirectAttributes flash) {
        String comment = TypedText.normalize(feedback);
        try {
            if (comment.isEmpty()) {
                throw new DomainException("run.feedback_required", "Escreva o que precisa mudar");
            }
            AgentRun next = crew.requestChanges(id, runId, user.id(), comment);
            flash.addFlashAttribute("notice", problems.text("notice.changes"));
            return new ModelAndView(here(id, next.id()));
        } catch (DomainException problem) {
            ModelAndView retry = new ModelAndView("run/show", HttpStatus.UNPROCESSABLE_ENTITY);
            retry.addObject("run", RunView.of(crew.run(id, runId, user.id()), formats));
            retry.addObject("feedback", comment);
            retry.addObject("problem", problems.describe(problem));
            return retry;
        }
    }

    @PostMapping("/cancel")
    public String cancel(
            @PathVariable UUID id,
            @PathVariable UUID runId,
            @AuthenticationPrincipal CrewUser user,
            RedirectAttributes flash) {
        try {
            crew.cancel(id, runId, user.id());
            flash.addFlashAttribute("notice", problems.text("notice.cancelled"));
        } catch (DomainException problem) {
            flash.addFlashAttribute("problem", problems.describe(problem));
        }
        return here(id, runId);
    }

    private static String here(UUID id, UUID runId) {
        return "redirect:/ventures/" + id + "/runs/" + runId;
    }
}
