package com.svedentsov.qa.projects.api;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.OffsetDateTime;

/**
 * Canonical project patch payload.
 *
 * <p>The presence flags are intentional. JSON omission and an explicit JSON
 * {@code null} have different meanings for PATCH: omission preserves the
 * stored value, while {@code null} clears a nullable field.</p>
 */
@JsonIgnoreProperties(ignoreUnknown = false)
public final class ProjectPatchRequest {

    @NotNull(message = "Ожидаемая версия проекта обязательна")
    private OffsetDateTime expectedUpdatedAt;

    @Size(max = 255, message = "Название не должно превышать 255 символов")
    private String name;

    @Size(max = 10_000, message = "Описание не должно превышать 10000 символов")
    private String description;

    @Size(max = 1024, message = "URL Confluence не должен превышать 1024 символа")
    @Pattern(
            regexp = "(?i)^https?://.+$",
            message = "URL Confluence должен начинаться с http:// или https://"
    )
    private String confluenceUrl;

    @Size(max = 50, message = "Jira Project Key не должен превышать 50 символов")
    private String jiraProjectKey;

    @JsonIgnore
    private boolean namePresent;
    @JsonIgnore
    private boolean descriptionPresent;
    @JsonIgnore
    private boolean confluenceUrlPresent;
    @JsonIgnore
    private boolean jiraProjectKeyPresent;

    public ProjectPatchRequest() {
    }

    @JsonProperty("expectedUpdatedAt")
    @JsonSetter(value = "expectedUpdatedAt", nulls = Nulls.SET)
    public void setExpectedUpdatedAt(OffsetDateTime expectedUpdatedAt) {
        this.expectedUpdatedAt = expectedUpdatedAt;
    }

    @JsonProperty("name")
    @JsonSetter(value = "name", nulls = Nulls.SET)
    public void setName(String name) {
        this.namePresent = true;
        this.name = name;
    }

    @JsonProperty("description")
    @JsonSetter(value = "description", nulls = Nulls.SET)
    public void setDescription(String description) {
        this.descriptionPresent = true;
        this.description = description;
    }

    @JsonProperty("confluenceUrl")
    @JsonSetter(value = "confluenceUrl", nulls = Nulls.SET)
    public void setConfluenceUrl(String confluenceUrl) {
        this.confluenceUrlPresent = true;
        this.confluenceUrl = confluenceUrl;
    }

    @JsonProperty("jiraProjectKey")
    @JsonSetter(value = "jiraProjectKey", nulls = Nulls.SET)
    public void setJiraProjectKey(String jiraProjectKey) {
        this.jiraProjectKeyPresent = true;
        this.jiraProjectKey = jiraProjectKey;
    }

    public String name() {
        return name;
    }

    public String description() {
        return description;
    }

    public String confluenceUrl() {
        return confluenceUrl;
    }

    public String jiraProjectKey() {
        return jiraProjectKey;
    }

    public OffsetDateTime expectedUpdatedAt() {
        return expectedUpdatedAt;
    }

    @JsonIgnore
    public boolean hasName() {
        return namePresent;
    }

    @JsonIgnore
    public boolean hasDescription() {
        return descriptionPresent;
    }

    @JsonIgnore
    public boolean hasConfluenceUrl() {
        return confluenceUrlPresent;
    }

    @JsonIgnore
    public boolean hasJiraProjectKey() {
        return jiraProjectKeyPresent;
    }

    @JsonIgnore
    public boolean isEmpty() {
        return !namePresent && !descriptionPresent
                && !confluenceUrlPresent && !jiraProjectKeyPresent;
    }
}
