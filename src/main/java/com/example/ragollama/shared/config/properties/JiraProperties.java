package com.example.ragollama.shared.config.properties;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties(prefix = "jira")
public record JiraProperties(
        @NotBlank String baseUrl,
        @NotBlank String apiUser,
        @NotBlank String apiToken,
        String projectKey,
        String issueTypeId,
        boolean enabled
) {
    public JiraProperties {
        if (issueTypeId == null) {
            issueTypeId = "10004";
        }
        if (baseUrl != null && !baseUrl.endsWith("/")) {
            baseUrl = baseUrl + "/";
        }
    }

    public String getApiUrl() {
        return baseUrl + "rest/api/2/";
    }

    public String getXrayApiUrl() {
        return baseUrl + "rest/raven/1.0/";
    }
}
