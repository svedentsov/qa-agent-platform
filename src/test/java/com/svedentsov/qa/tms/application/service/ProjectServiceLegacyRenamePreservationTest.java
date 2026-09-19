package com.svedentsov.qa.tms.application.service;

import com.svedentsov.qa.projects.application.ProjectDeletionService;
import com.svedentsov.qa.tms.api.dto.CreateProjectRequest;
import com.svedentsov.qa.tms.api.dto.ProjectResponse;
import com.svedentsov.qa.tms.application.mapper.TestCaseMapper;
import com.svedentsov.qa.tms.domain.integration.entity.TestCaseProject;
import com.svedentsov.qa.tms.domain.integration.repository.TestCaseProjectRepository;
import com.svedentsov.qa.tms.domain.testcase.model.TestCaseStatus;
import com.svedentsov.qa.tms.domain.testcase.repository.TestCaseRepository;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.OffsetDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Regression contract for the legacy rename endpoint: a name-only request
 * must not drop the project's existing optional metadata.
 */
class ProjectServiceLegacyRenamePreservationTest {

    @Test
    void renamePreservesDescriptionConfluenceUrlAndJiraProjectKey() {
        UUID projectId = UUID.fromString("20000000-0000-0000-0000-000000000010");
        OffsetDateTime currentUpdatedAt = OffsetDateTime.parse("2026-09-20T10:00:00Z");
        OffsetDateTime persistedUpdatedAt = OffsetDateTime.parse("2026-09-20T10:00:01Z");
        TestCaseProject current = project(
                projectId, "Каталог", "Описание", "https://example.test/wiki", "CAT",
                currentUpdatedAt);
        TestCaseProject persisted = project(
                projectId, "Переименованный каталог", "Описание", "https://example.test/wiki", "CAT",
                persistedUpdatedAt);
        ProjectResponse expected = response(persisted);

        TestCaseProjectRepository projects = mock(TestCaseProjectRepository.class);
        TestCaseRepository testCases = mock(TestCaseRepository.class);
        TestCaseMapper mapper = mock(TestCaseMapper.class);
        ProjectService service = new ProjectService(
                projects, testCases, mapper, mock(ProjectDeletionService.class));
        CreateProjectRequest request = new CreateProjectRequest(
                "Переименованный каталог", null, null, null);

        when(projects.findById(projectId)).thenReturn(Mono.just(current));
        when(projects.findByNormalizedName("Переименованный каталог")).thenReturn(Mono.empty());
        when(projects.updateMetadataIfVersionMatches(
                eq(projectId),
                eq("Переименованный каталог"),
                eq("Описание"),
                eq("https://example.test/wiki"),
                eq("CAT"),
                any(OffsetDateTime.class),
                eq(currentUpdatedAt)))
                .thenReturn(Mono.just(persisted));
        when(testCases.countByProjectId(projectId)).thenReturn(Mono.just(0L));
        when(testCases.countByProjectIdAndStatus(projectId, TestCaseStatus.ACTIVE))
                .thenReturn(Mono.just(0L));
        when(testCases.countByProjectIdAndStatus(projectId, TestCaseStatus.DRAFT))
                .thenReturn(Mono.just(0L));
        when(mapper.toProjectResponse(persisted, 0, 0, 0)).thenReturn(expected);

        StepVerifier.create(service.updateProject(projectId, request, "owner"))
                .assertNext(actual -> {
                    assertThat(actual.name()).isEqualTo("Переименованный каталог");
                    assertThat(actual.description()).isEqualTo("Описание");
                    assertThat(actual.confluenceUrl()).isEqualTo("https://example.test/wiki");
                    assertThat(actual.jiraProjectKey()).isEqualTo("CAT");
                })
                .verifyComplete();

        verify(projects).updateMetadataIfVersionMatches(
                eq(projectId),
                eq("Переименованный каталог"),
                eq("Описание"),
                eq("https://example.test/wiki"),
                eq("CAT"),
                any(OffsetDateTime.class),
                eq(currentUpdatedAt));
    }

    private static TestCaseProject project(
            UUID id,
            String name,
            String description,
            String confluenceUrl,
            String jiraProjectKey,
            OffsetDateTime updatedAt
    ) {
        TestCaseProject project = new TestCaseProject();
        project.setId(id);
        project.setName(name);
        project.setDescription(description);
        project.setConfluenceUrl(confluenceUrl);
        project.setJiraProjectKey(jiraProjectKey);
        project.setStatus(TestCaseProject.ProjectStatus.ACTIVE);
        project.setCreatedBy("owner");
        project.setCreatedAt(updatedAt.minusMinutes(1));
        project.setUpdatedAt(updatedAt);
        return project;
    }

    private static ProjectResponse response(TestCaseProject project) {
        return new ProjectResponse(
                project.getId(),
                project.getName(),
                project.getDescription(),
                project.getConfluenceUrl(),
                project.getJiraProjectKey(),
                project.getStatus(),
                0,
                project.getCreatedBy(),
                project.getCreatedAt(),
                project.getUpdatedAt(),
                0,
                0,
                0);
    }
}
