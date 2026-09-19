package com.svedentsov.qa.projects.api;

import com.svedentsov.qa.tms.domain.integration.entity.TestCaseProject;

import java.time.OffsetDateTime;
import java.util.UUID;

public record ProjectSummaryResponse(
        UUID id,
        String name,
        String description,
        String confluenceUrl,
        String jiraProjectKey,
        TestCaseProject.ProjectStatus status,
        String createdBy,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        long totalTestCases,
        ProjectCapabilities capabilities
) {
}
