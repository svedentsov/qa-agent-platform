package com.example.ragollama.agent.config;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "app.integrations.jira")
public record JiraProperties(
        @NotBlank String baseUrl,
        @NotBlank String apiUser,
        @NotBlank String apiToken,
        @NotBlank String rollbackJobName
) {
    public JiraProperties {
        if (baseUrl != null && !baseUrl.endsWith("/")) {
            baseUrl = baseUrl + "/";
        }
    }
}
