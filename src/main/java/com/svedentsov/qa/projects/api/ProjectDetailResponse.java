package com.svedentsov.qa.projects.api;

import com.svedentsov.qa.tms.domain.integration.entity.TestCaseProject;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public record ProjectDetailResponse(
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
        ProjectCapabilities capabilities,
        List<ProjectUsageItem> usage,
        List<ProjectDeletionBlocker> deletionBlockers,
        boolean deletable
) {
    public ProjectDetailResponse {
        usage = List.copyOf(usage == null ? List.of() : usage);
        deletionBlockers = List.copyOf(
                deletionBlockers == null ? List.of() : deletionBlockers);
    }
}
