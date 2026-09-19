package com.svedentsov.qa.tms.application.service;

import com.svedentsov.qa.projects.api.ProjectPatchRequest;
import com.svedentsov.qa.projects.application.ProjectDeletionService;
import com.svedentsov.qa.projects.application.ProjectVersionConflictException;
import com.svedentsov.qa.tms.application.mapper.TestCaseMapper;
import com.svedentsov.qa.tms.domain.integration.entity.TestCaseProject;
import com.svedentsov.qa.tms.domain.integration.repository.TestCaseProjectRepository;
import com.svedentsov.qa.tms.domain.testcase.repository.TestCaseRepository;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.OffsetDateTime;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ProjectServiceOptimisticConcurrencyTest {

    @Test
    void stalePatchIsRejectedByTheAtomicUpdatedAtUpdate() {
        UUID projectId = UUID.randomUUID();
        OffsetDateTime expectedUpdatedAt = OffsetDateTime.parse(
                "2026-09-19T10:15:30Z");
        TestCaseProject project = new TestCaseProject();
        project.setId(projectId);
        project.setName("Current project");
        project.setCreatedBy("owner");
        project.setStatus(TestCaseProject.ProjectStatus.ACTIVE);
        project.setUpdatedAt(expectedUpdatedAt);

        TestCaseProjectRepository repository = mock(TestCaseProjectRepository.class);
        TestCaseRepository testCases = mock(TestCaseRepository.class);
        TestCaseMapper mapper = mock(TestCaseMapper.class);
        ProjectService service = new ProjectService(
                repository, testCases, mapper, mock(ProjectDeletionService.class));
        ProjectPatchRequest request = new ProjectPatchRequest();
        request.setExpectedUpdatedAt(expectedUpdatedAt);
        request.setName("Stale writer");

        when(repository.findById(projectId)).thenReturn(Mono.just(project));
        when(repository.findByNormalizedName("Stale writer")).thenReturn(Mono.empty());
        when(repository.updateMetadataIfVersionMatches(
                eq(projectId),
                eq("Stale writer"),
                eq(null),
                eq(null),
                eq(null),
                org.mockito.ArgumentMatchers.any(OffsetDateTime.class),
                eq(expectedUpdatedAt)))
                .thenReturn(Mono.empty());

        StepVerifier.create(service.patchProject(projectId, request, "owner"))
                .expectError(ProjectVersionConflictException.class)
                .verify();

        verify(repository).updateMetadataIfVersionMatches(
                eq(projectId),
                eq("Stale writer"),
                eq(null),
                eq(null),
                eq(null),
                org.mockito.ArgumentMatchers.any(OffsetDateTime.class),
                eq(expectedUpdatedAt));
    }

    @Test
    void archiveRefusesToOverwriteAMetadataChangeThatWonTheRace() {
        UUID projectId = UUID.randomUUID();
        OffsetDateTime expectedUpdatedAt = OffsetDateTime.parse(
                "2026-09-19T10:15:30Z");
        TestCaseProject project = new TestCaseProject();
        project.setId(projectId);
        project.setUpdatedAt(expectedUpdatedAt);

        TestCaseProjectRepository repository = mock(TestCaseProjectRepository.class);
        ProjectService service = new ProjectService(
                repository, mock(TestCaseRepository.class), mock(TestCaseMapper.class),
                mock(ProjectDeletionService.class));
        when(repository.findById(projectId)).thenReturn(Mono.just(project));
        when(repository.updateStatusIfVersionMatches(
                eq(projectId), eq(TestCaseProject.ProjectStatus.ARCHIVED.name()),
                org.mockito.ArgumentMatchers.any(OffsetDateTime.class), eq(expectedUpdatedAt)))
                .thenReturn(Mono.just(0));

        StepVerifier.create(service.archiveProject(projectId))
                .expectError(ProjectVersionConflictException.class)
                .verify();

        verify(repository).updateStatusIfVersionMatches(
                eq(projectId), eq(TestCaseProject.ProjectStatus.ARCHIVED.name()),
                org.mockito.ArgumentMatchers.any(OffsetDateTime.class), eq(expectedUpdatedAt));
    }
}
