package com.svedentsov.qa.tms.application.service;

import com.svedentsov.qa.projects.api.ProjectPatchRequest;
import com.svedentsov.qa.projects.application.ProjectDeletionService;
import com.svedentsov.qa.tms.api.dto.CreateProjectRequest;
import com.svedentsov.qa.tms.application.mapper.TestCaseMapper;
import com.svedentsov.qa.tms.domain.integration.entity.TestCaseProject;
import com.svedentsov.qa.tms.domain.integration.repository.TestCaseProjectRepository;
import com.svedentsov.qa.tms.domain.testcase.repository.TestCaseRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.OffsetDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ProjectServiceNameNormalizationTest {

    @Test
    void createTrimsNameBeforeUsingTheCaseInsensitiveLookup() {
        TestCaseProjectRepository projects = mock(TestCaseProjectRepository.class);
        TestCaseMapper mapper = mock(TestCaseMapper.class);
        ProjectService service = service(projects, mapper);
        when(projects.existsByNormalizedName("Проект")).thenReturn(Mono.just(true));

        StepVerifier.create(service.createProject(
                        new CreateProjectRequest("  Проект  ", null, null, null), "owner"))
                .expectErrorMatches(error -> error instanceof IllegalArgumentException
                        && error.getMessage().contains("Проект"))
                .verify();

        verify(projects).existsByNormalizedName("Проект");
        verifyNoInteractions(mapper);
    }

    @Test
    void databaseUniquenessRaceBecomesTheSameNameConflict() {
        TestCaseProjectRepository projects = mock(TestCaseProjectRepository.class);
        TestCaseMapper mapper = mock(TestCaseMapper.class);
        ProjectService service = service(projects, mapper);
        TestCaseProject candidate = new TestCaseProject();
        candidate.setId(UUID.randomUUID());

        when(projects.existsByNormalizedName("Проект")).thenReturn(Mono.just(false));
        when(projects.findMaxSortOrder()).thenReturn(Mono.just(0));
        when(mapper.toProjectEntity(any(CreateProjectRequest.class), eq("owner")))
                .thenReturn(candidate);
        when(projects.save(candidate)).thenReturn(Mono.error(
                new DataIntegrityViolationException("uq_test_case_projects_normalized_name")));

        StepVerifier.create(service.createProject(
                        new CreateProjectRequest("  Проект  ", null, null, null), "owner"))
                .expectErrorMatches(error -> error instanceof IllegalArgumentException
                        && error.getMessage().contains("таким названием"))
                .verify();

        ArgumentCaptor<CreateProjectRequest> request =
                ArgumentCaptor.forClass(CreateProjectRequest.class);
        verify(mapper).toProjectEntity(request.capture(), eq("owner"));
        assertThat(request.getValue().name()).isEqualTo("Проект");
    }

    @Test
    void renameUsesTheSameNormalizedLookupBeforeWriting() {
        UUID currentId = UUID.randomUUID();
        TestCaseProject current = new TestCaseProject();
        current.setId(currentId);
        current.setName("Другой проект");
        current.setUpdatedAt(OffsetDateTime.parse("2026-09-20T12:00:00Z"));
        TestCaseProject existing = new TestCaseProject();
        existing.setId(UUID.randomUUID());
        existing.setName("проект");

        TestCaseProjectRepository projects = mock(TestCaseProjectRepository.class);
        ProjectService service = service(projects, mock(TestCaseMapper.class));
        ProjectPatchRequest request = new ProjectPatchRequest();
        request.setExpectedUpdatedAt(current.getUpdatedAt());
        request.setName("  пРоЕкт  ");
        when(projects.findById(currentId)).thenReturn(Mono.just(current));
        when(projects.findByNormalizedName("пРоЕкт")).thenReturn(Mono.just(existing));

        StepVerifier.create(service.patchProject(currentId, request, "owner"))
                .expectErrorMatches(error -> error instanceof IllegalArgumentException
                        && error.getMessage().contains("уже существует"))
                .verify();

        verify(projects).findByNormalizedName("пРоЕкт");
    }

    private static ProjectService service(
            TestCaseProjectRepository projects,
            TestCaseMapper mapper
    ) {
        return new ProjectService(
                projects,
                mock(TestCaseRepository.class),
                mapper,
                mock(ProjectDeletionService.class));
    }
}
