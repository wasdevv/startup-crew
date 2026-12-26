package dev.wasdevv.crew.web.controller;

import dev.wasdevv.crew.application.cost.CostService;
import dev.wasdevv.crew.application.crew.CrewService;
import dev.wasdevv.crew.application.crew.CrewService.Board;
import dev.wasdevv.crew.application.port.UncostedCall;
import dev.wasdevv.crew.domain.DomainException;
import dev.wasdevv.crew.web.security.CrewUser;
import dev.wasdevv.crew.web.view.BoardView;
import dev.wasdevv.crew.web.view.Formats;
import dev.wasdevv.crew.web.view.Problems;
import java.util.List;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/ventures/{id}")
public final class BoardController {

    private final CrewService crew;
    private final CostService costs;
    private final Formats formats;
    private final Problems problems;

    public BoardController(CrewService crew, CostService costs, Formats formats, Problems problems) {
        this.crew = crew;
        this.costs = costs;
        this.formats = formats;
        this.problems = problems;
    }

    @GetMapping
    public String show(@PathVariable UUID id, @AuthenticationPrincipal CrewUser user, Model model) {
        Board board = crew.board(id, user.id());
        List<UncostedCall> calls = board.spending().partial() ? costs.uncosted(id, user.id()) : List.of();
        model.addAttribute("board", BoardView.of(board, calls, formats));
        return "venture/board";
    }

    @GetMapping("/board")
    public String fragment(@PathVariable UUID id, @AuthenticationPrincipal CrewUser user, Model model) {
        show(id, user, model);
        return "venture/board :: live";
    }

    @PostMapping("/agents/{agentId}/start")
    public String start(
            @PathVariable UUID id,
            @PathVariable String agentId,
            @AuthenticationPrincipal CrewUser user,
            RedirectAttributes flash) {
        try {
            crew.start(id, agentId, user.id());
            flash.addFlashAttribute("notice", problems.text("notice.started"));
            return "redirect:/ventures/" + id + "#estacao-" + agentId;
        } catch (DomainException problem) {
            flash.addFlashAttribute("problem", problems.describe(problem));
            return "redirect:/ventures/" + id;
        }
    }

    @PostMapping("/start-ready")
    public String startReady(
            @PathVariable UUID id, @AuthenticationPrincipal CrewUser user, RedirectAttributes flash) {
        try {
            int started = crew.startReady(id, user.id()).size();
            flash.addFlashAttribute("notice", problems.text("notice.started_many", started));
        } catch (DomainException problem) {
            flash.addFlashAttribute("problem", problems.describe(problem));
        }
        return "redirect:/ventures/" + id;
    }
}
