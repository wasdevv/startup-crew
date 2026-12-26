package dev.wasdevv.crew.web.controller;

import dev.wasdevv.crew.application.knowledge.KnowledgeService;
import dev.wasdevv.crew.application.venture.VentureService;
import dev.wasdevv.crew.domain.DomainException;
import dev.wasdevv.crew.web.security.CrewUser;
import dev.wasdevv.crew.web.view.DocumentView;
import dev.wasdevv.crew.web.view.Formats;
import dev.wasdevv.crew.web.view.Problems;
import dev.wasdevv.crew.web.view.VentureView;
import java.io.IOException;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/ventures/{id}/documents")
public final class DocumentController {

    private final KnowledgeService knowledge;
    private final VentureService ventures;
    private final Formats formats;
    private final Problems problems;

    public DocumentController(
            KnowledgeService knowledge, VentureService ventures, Formats formats, Problems problems) {
        this.knowledge = knowledge;
        this.ventures = ventures;
        this.formats = formats;
        this.problems = problems;
    }

    @GetMapping
    public String list(
            @PathVariable UUID id,
            @RequestParam(name = "too-large", required = false) String tooLarge,
            @AuthenticationPrincipal CrewUser user,
            Model model) {
        model.addAttribute("venture", VentureView.of(ventures.get(id, user.id())));
        model.addAttribute("documents", knowledge.list(id, user.id()).stream()
                .map(document -> DocumentView.of(document, formats))
                .toList());
        if (tooLarge != null) {
            model.addAttribute("problem", problems.text("error.upload.too_large"));
        }
        return "venture/documents";
    }

    @PostMapping
    public String upload(
            @PathVariable UUID id,
            @RequestParam MultipartFile file,
            @AuthenticationPrincipal CrewUser user,
            RedirectAttributes flash)
            throws IOException {
        ventures.get(id, user.id());
        if (file.isEmpty()) {
            flash.addFlashAttribute("problem", problems.text("error.upload.empty"));
            return here(id);
        }
        try {
            String name = fileName(file.getOriginalFilename());
            knowledge.upload(id, user.id(), name, file.getBytes());
            flash.addFlashAttribute("notice", problems.text("notice.uploaded", name));
        } catch (DomainException problem) {
            flash.addFlashAttribute("problem", problems.describe(problem));
        }
        return here(id);
    }

    @PostMapping("/{documentId}/delete")
    public String delete(
            @PathVariable UUID id,
            @PathVariable UUID documentId,
            @AuthenticationPrincipal CrewUser user,
            RedirectAttributes flash) {
        try {
            knowledge.delete(id, user.id(), documentId);
            flash.addFlashAttribute("notice", problems.text("notice.deleted"));
        } catch (DomainException problem) {
            flash.addFlashAttribute("problem", problems.describe(problem));
        }
        return here(id);
    }

    private static String here(UUID id) {
        return "redirect:/ventures/" + id + "/documents";
    }

    private static String fileName(String sent) {
        String name = sent == null ? "" : sent.replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1).replaceAll("\\p{Cntrl}", "").strip();
        return name.isEmpty() ? "documento" : name;
    }
}
