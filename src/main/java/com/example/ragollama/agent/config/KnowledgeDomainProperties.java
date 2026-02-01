package com.example.ragollama.agent.config;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.util.List;

@Validated
@ConfigurationProperties(prefix = "app.knowledge-domains")
public record KnowledgeDomainProperties(
        List<Domain> domains
) {
    public record Domain(
            @NotBlank String name,
            @NotBlank String description
    ) {
    }
}
