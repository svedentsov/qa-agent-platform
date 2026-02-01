package com.example.ragollama.agent.jira.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Структурированное представление задачи для создания в Jira")
@JsonIgnoreProperties(ignoreUnknown = true)
public record JiraTicketRequest(
        String title,
        String description,
        String issueType,
        List<String> labels,
        String priority
) {
}
