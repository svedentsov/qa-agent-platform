package com.svedentsov.qa.agent.config;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "app.integrations.jira")
public record JiraProperties(
        @NotBlank String baseUrl,
        @NotBlank String apiUser,
        String apiToken,
        @NotBlank String rollbackJobName
) {
    public JiraProperties {
        if (baseUrl != null && !baseUrl.isBlank() && !baseUrl.endsWith("/")) {
            baseUrl = baseUrl + "/";
        }
    }
}
