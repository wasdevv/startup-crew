package dev.wasdevv.crew.web.controller;

import dev.wasdevv.crew.web.security.CrewUser;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public final class LoginController {

    @GetMapping("/login")
    public String login(@AuthenticationPrincipal CrewUser user) {
        return user == null ? "login" : "redirect:/ventures";
    }

    @GetMapping("/")
    public String home() {
        return "redirect:/ventures";
    }
}
