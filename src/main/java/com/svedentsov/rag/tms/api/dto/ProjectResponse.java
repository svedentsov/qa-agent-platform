package com.svedentsov.rag.tms.api.dto;

import com.svedentsov.rag.tms.domain.integration.entity.TestCaseProject;

import java.time.OffsetDateTime;
import java.util.UUID;

public record ProjectResponse(
        UUID id,
        String name,
        String description,
        String confluenceUrl,
        String jiraProjectKey,
        TestCaseProject.ProjectStatus status,
        int sortOrder,
        String createdBy,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        long totalTestCases,
        long activeTestCases,
        long draftTestCases
) {
}
