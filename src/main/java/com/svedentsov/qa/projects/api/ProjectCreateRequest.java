package com.svedentsov.qa.projects.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Canonical create payload for the platform project catalog. */
public record ProjectCreateRequest(
        @NotBlank(message = "Название проекта обязательно")
        @Size(max = 255, message = "Название не должно превышать 255 символов")
        String name,
        @Size(max = 10_000, message = "Описание не должно превышать 10000 символов")
        String description,
        @Size(max = 1024, message = "URL Confluence не должен превышать 1024 символа")
        @Pattern(
                regexp = "(?i)^https?://.+$",
                message = "URL Confluence должен начинаться с http:// или https://"
        )
        String confluenceUrl,
        @Size(max = 50, message = "Jira Project Key не должен превышать 50 символов")
        String jiraProjectKey
) {
}
