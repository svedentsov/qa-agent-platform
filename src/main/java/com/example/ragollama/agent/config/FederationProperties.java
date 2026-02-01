package com.example.ragollama.agent.config;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.util.ArrayList;
import java.util.List;

@Validated
@ConfigurationProperties(prefix = "app.federation")
public record FederationProperties(
        List<ProjectConfig> projects
) {
    public FederationProperties {
        if (projects == null) {
            projects = new ArrayList<>();
        }
    }

    public record ProjectConfig(
            @NotBlank String id,
            @NotBlank String name,
            @NotBlank String gitUrl
    ) {
    }
}
