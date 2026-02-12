package com.example.ragollama.testcases.api.dto;

import com.example.ragollama.testcases.domain.entity.TestCaseProject;

import java.time.Instant;
import java.util.UUID;

public record ProjectResponse(
        UUID id,
        String name,
        String description,
        String confluenceUrl,
        String jiraProjectKey,
        TestCaseProject.ProjectStatus status,
        String createdBy,
        Instant createdAt,
        Instant updatedAt,
        long totalTestCases,
        long activeTestCases,
        long draftTestCases
) {
}