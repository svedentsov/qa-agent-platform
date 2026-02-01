package com.example.ragollama.agent.events.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record JiraIssuePayload(
        String webhookEvent,
        Issue issue
) {
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Issue(String key, Fields fields) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Fields(String summary, String description, IssueType issuetype) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record IssueType(String name) {
    }
}
