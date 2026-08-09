package com.svedentsov.qa.projects.api;

import jakarta.validation.constraints.Size;

/**
 * Partial project metadata update.
 *
 * <p>A {@code null} field leaves the stored value unchanged. An empty optional
 * string clears the corresponding value. This keeps inline rename compatible
 * with the legacy project editor without silently erasing metadata.</p>
 */
public record ProjectPatchRequest(
        @Size(max = 255, message = "Название не должно превышать 255 символов")
        String name,
        String description,
        @Size(max = 1024, message = "URL Confluence не должен превышать 1024 символа")
        String confluenceUrl,
        @Size(max = 50, message = "Jira Project Key не должен превышать 50 символов")
        String jiraProjectKey
) {
}
