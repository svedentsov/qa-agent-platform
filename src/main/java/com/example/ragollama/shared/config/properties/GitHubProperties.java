package com.example.ragollama.shared.config.properties;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "app.integrations.github")
public record GitHubProperties(
        @NotBlank String webhookSecret,
        @NotBlank String apiToken
) {
}
