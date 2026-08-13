package com.svedentsov.qa.web.api.controller;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.core.io.ClassPathResource;
import org.springframework.web.bind.annotation.GetMapping;
import reactor.core.publisher.Mono;

import java.io.IOException;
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

    private String assetVersion() {
        long jsTimestamp = assetTimestamp("static/assets/main.js");
        long cssTimestamp = assetTimestamp("static/assets/main.css");
        long version = Math.max(jsTimestamp, cssTimestamp);
        return version > 0 ? Long.toString(version) : "local";
    }

    private long assetTimestamp(String path) {
        try {
            return new ClassPathResource(path).lastModified();
        } catch (IOException ignored) {
            return 0L;
        }
    }

    @GetMapping({
            "/",
            "/login",
            "/login/**",
            "/welcome",
            "/chat/**",
            "/files/**",
            "/ai-agent-testing/**",
            "/agents/**",
            "/agent-skill-curator",
            "/agent-skill-curator/**",
            "/agent-doctor-health",
            "/agent-doctor-health/**",
            "/agent-experience-memory",
            "/agent-experience-memory/**",
            "/agent-learning/**",
            "/agent-runtime/**",
            "/agent-history/**",
            "/models/**",
            "/prompts/**",
            "/docs/**",
            "/design-system",
            "/design-system/**",
            "/users",
            "/users/**",
            "/access",
            "/access/**",
            "/integrations/**",
            "/knowledge/**",
            "/skills",
            "/skills/**",
            "/tms/**",
            "/pipelines/**",
            "/data-tools/**",
            "/agentops/**",
            "/audit",
            "/audit/**",
            "/issues/**",
            "/schedule/**"})
    public Mono<String> serveSpaShell(Model model) {
        model.addAttribute("isDevelopmentMode", isDevelopmentMode());
        model.addAttribute("assetVersion", assetVersion());
        return Mono.just("index_spa");
    }
}
