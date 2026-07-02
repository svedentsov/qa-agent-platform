package com.svedentsov.qa.shared.config.properties;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "app.integrations.github")
public record GitHubProperties(
        String webhookSecret,
        String apiToken
) {
}
