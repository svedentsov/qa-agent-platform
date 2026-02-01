package com.example.ragollama.agent.config;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "app.integrations.ci")
public record CiProperties(
        @NotBlank String baseUrl,
        @NotBlank String username,
        @NotBlank String apiToken,
        @NotBlank String rollbackJobName) {
}
