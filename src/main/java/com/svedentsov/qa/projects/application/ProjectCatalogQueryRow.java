package com.svedentsov.qa.projects.application;

import com.svedentsov.qa.tms.domain.integration.entity.TestCaseProject;

import java.time.OffsetDateTime;
import java.util.UUID;

/** Project metadata plus page-local TMS statistics returned by one SQL read. */
public record ProjectCatalogQueryRow(
        UUID id,
        String name,
        String description,
        String confluenceUrl,
        String jiraProjectKey,
        TestCaseProject.ProjectStatus status,
        String createdBy,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        long totalTestCases
) {
}
