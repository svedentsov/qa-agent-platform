package com.example.ragollama.agent.jira.tool.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

@JsonIgnoreProperties(ignoreUnknown = true)
public record JiraIssueDto(
        String key,
        Fields fields
) {
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Fields(
            String summary,
            String description,
            Status status,
            IssueType issuetype
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Status(String name) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record IssueType(String name) {
    }
}
