package com.example.ragollama.crawler.confluence;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "app.integrations.confluence")
public record ConfluenceProperties(
        @NotBlank String baseUrl,
        @NotBlank String apiUser,
        @NotBlank String apiToken
) {
}
