package com.example.ragollama.web;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import reactor.core.publisher.Mono;

import java.util.Arrays;

@Controller
public class WebUIController {

    @Value("${spring.profiles.active:}")
    private String[] activeProfiles;

    private boolean isDevelopmentMode() {
        if (activeProfiles == null) {
            return false;
        }
        return Arrays.stream(activeProfiles)
                .anyMatch(prof -> prof.equalsIgnoreCase("dev") || prof.equalsIgnoreCase("development"));
    }

    @GetMapping({
            "/",
            "/chat/**",
            "/files/**",
            "/agents/**",
            "/models/**",
            "/prompts/**",
            "/docs/**",
            "/settings/**",
            "/integrations/**",
            "/knowledge/**",
            "/test-cases/**"})
    public Mono<String> serveSpaShell(Model model) {
        model.addAttribute("isDevelopmentMode", isDevelopmentMode());
        return Mono.just("index_spa");
    }
}
