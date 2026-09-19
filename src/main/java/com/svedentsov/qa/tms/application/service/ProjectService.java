package com.svedentsov.qa.tms.application.service;

import com.svedentsov.qa.shared.exception.NotFoundException;
import com.svedentsov.qa.projects.application.ProjectDeletionService;
import com.svedentsov.qa.projects.api.ProjectPatchRequest;
import com.svedentsov.qa.projects.application.ProjectVersionConflictException;
import com.svedentsov.qa.tms.api.dto.CreateProjectRequest;
import com.svedentsov.qa.tms.api.dto.ProjectResponse;
import com.svedentsov.qa.tms.application.mapper.TestCaseMapper;
import com.svedentsov.qa.tms.domain.integration.entity.TestCaseProject;
import com.svedentsov.qa.tms.domain.integration.repository.TestCaseProjectRepository;
import com.svedentsov.qa.tms.domain.testcase.model.TestCaseStatus;
import com.svedentsov.qa.tms.domain.testcase.repository.TestCaseRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Сервис для управления проектами тест-кейсов.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ProjectService {

    private final TestCaseProjectRepository projectRepository;
    private final TestCaseRepository testCaseRepository;
    private final TestCaseMapper mapper;
    private final ProjectDeletionService projectDeletionService;

    public Mono<ProjectResponse> createProject(CreateProjectRequest request, String createdBy) {
        if (request == null) {
            return Mono.error(new IllegalArgumentException("Название проекта обязательно"));
        }
        String name = trimToNull(request.name());
        if (name == null) {
            return Mono.error(new IllegalArgumentException("Название проекта обязательно"));
        }
        CreateProjectRequest normalizedRequest = new CreateProjectRequest(
                name,
                request.description(),
                request.confluenceUrl(),
                request.jiraProjectKey());
        return projectRepository.existsByNormalizedName(name)
                .flatMap(exists -> {
                    if (Boolean.TRUE.equals(exists)) {
                        return Mono.error(new IllegalArgumentException(
                                "Проект с названием '" + name + "' уже существует"));
                    }
                    return projectRepository.findMaxSortOrder()
                            .defaultIfEmpty(-1)
                            .flatMap(maxSortOrder -> {
                                TestCaseProject project = mapper.toProjectEntity(
                                        normalizedRequest, createdBy);
                                project.setCreatedAt(OffsetDateTime.now());
                                project.setUpdatedAt(OffsetDateTime.now());
                                project.setSortOrder(maxSortOrder + 1);
                                return projectRepository.save(project);
                            });
                })
                .onErrorMap(DataIntegrityViolationException.class,
                        ignored -> new IllegalArgumentException(
                                "Проект с таким названием уже существует"))
                .map(project -> {
                    log.info("Создан новый проект тест-кейсов: id={}", project.getId());
                    return mapper.toProjectResponse(project, 0, 0, 0);
                });
    }

    /**
     * Создаёт проект с автогенерированным названием вида "Новый проект N".
     * Номер N выбирается как минимальный свободный номер.
     */
    public Mono<ProjectResponse> createProjectWithAutoName(String createdBy) {
        return projectRepository.findAllByOrderByCreatedAtDesc()
                .map(TestCaseProject::getName)
                .collectList()
                .flatMap(existingNamesList -> {
                    java.util.Set<String> existingNames = existingNamesList.stream()
                            .map(ProjectService::normalizedNameKey)
                            .collect(java.util.stream.Collectors.toSet());
                    // Находим минимальный свободный номер
                    int index = 1;
                    while (existingNames.contains(
                            normalizedNameKey("Новый проект " + index))) {
                        index++;
                    }
                    String autoName = "Новый проект " + index;

                    return projectRepository.findMaxSortOrder()
                            .defaultIfEmpty(-1)
                            .flatMap(maxSortOrder -> {
                                TestCaseProject project = new TestCaseProject();
                                project.setName(autoName);
                                project.setCreatedBy(createdBy);
                                project.setCreatedAt(OffsetDateTime.now());
                                project.setUpdatedAt(OffsetDateTime.now());
                                project.setSortOrder(maxSortOrder + 1);
                                project.setStatus(TestCaseProject.ProjectStatus.ACTIVE);
                                return projectRepository.save(project);
                            });
                })
                .map(project -> {
                    log.info("Создан новый проект тест-кейсов с автогенерированным названием: id={}",
                            project.getId());
                    return mapper.toProjectResponse(project, 0, 0, 0);
                });
    }

    public Flux<ProjectResponse> getAllProjects() {
        return projectRepository.findAllByOrderBySortOrderAscCreatedAtDesc()
                .collectList()
                .flatMapMany(this::toProjectsWithStats);
    }

    public Flux<ProjectResponse> getActiveProjects() {
        return projectRepository.findAllByStatusOrderBySortOrderAscCreatedAtDesc(TestCaseProject.ProjectStatus.ACTIVE)
                .collectList()
                .flatMapMany(this::toProjectsWithStats);
    }

    @Transactional
    public Mono<Void> reorderProjects(List<UUID> projectIds) {
        return Flux.fromIterable(projectIds)
                .index()
                .concatMap(entry ->
                        projectRepository.findById(entry.getT2())
                                .switchIfEmpty(Mono.error(new NotFoundException("Проект не найден")))
                                .flatMap(project -> projectRepository.updateSortOrderIfVersionMatches(
                                        project.getId(), entry.getT1().intValue(),
                                        OffsetDateTime.now(), project.getUpdatedAt()))
                                .flatMap(this::requireUpdatedVersion)
                )
                .then()
                .doOnSuccess(v -> log.info("Обновлен порядок проектов: {}", projectIds));
    }

    public Mono<ProjectResponse> getProject(UUID id) {
        return projectRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Проект не найден: " + id)))
                .flatMap(this::toProjectWithStats);
    }

    private Mono<ProjectResponse> toProjectWithStats(TestCaseProject project) {
        return Mono.zip(
                testCaseRepository.countByProjectId(project.getId()).defaultIfEmpty(0L),
                testCaseRepository.countByProjectIdAndStatus(project.getId(), TestCaseStatus.ACTIVE).defaultIfEmpty(0L),
                testCaseRepository.countByProjectIdAndStatus(project.getId(), TestCaseStatus.DRAFT).defaultIfEmpty(0L)
        ).map(tuple -> mapper.toProjectResponse(project, tuple.getT1(), tuple.getT2(), tuple.getT3()));
    }

    private Flux<ProjectResponse> toProjectsWithStats(List<TestCaseProject> projects) {
        if (projects.isEmpty()) {
            return Flux.empty();
        }

        UUID[] projectIds = projects.stream()
                .map(TestCaseProject::getId)
                .toArray(UUID[]::new);

        return testCaseRepository.countByProjectIdsGroupedByStatus(projectIds)
                .collectList()
                .flatMapMany(counts -> {
                    Map<UUID, long[]> statsByProject = new HashMap<>();

                    counts.forEach(count -> {
                        UUID projectId = count.getProjectId();
                        long total = count.getTotal() == null ? 0L : count.getTotal();
                        long[] stats = statsByProject.computeIfAbsent(projectId, ignored -> new long[3]);
                        stats[0] += total;

                        if (TestCaseStatus.ACTIVE.name().equals(count.getStatus())) {
                            stats[1] += total;
                        } else if (TestCaseStatus.DRAFT.name().equals(count.getStatus())) {
                            stats[2] += total;
                        }
                    });

                    return Flux.fromIterable(projects)
                            .map(project -> {
                                long[] stats = statsByProject.getOrDefault(project.getId(), new long[3]);
                                return mapper.toProjectResponse(project, stats[0], stats[1], stats[2]);
                            });
                });
    }

    @Transactional
    public Mono<Void> archiveProject(UUID id) {
        return changeStatus(id, TestCaseProject.ProjectStatus.ARCHIVED)
                .doOnSuccess(p -> log.info("Проект архивирован: {}", id))
                .then();
    }

    @Transactional
    public Mono<Void> unarchiveProject(UUID id) {
        return changeStatus(id, TestCaseProject.ProjectStatus.ACTIVE)
                .doOnSuccess(p -> log.info("Проект разархивирован: {}", id));
    }

    private Mono<Void> changeStatus(UUID id, TestCaseProject.ProjectStatus status) {
        return projectRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Проект не найден: " + id)))
                .flatMap(project -> projectRepository.updateStatusIfVersionMatches(
                        id, status.name(), OffsetDateTime.now(), project.getUpdatedAt()))
                .flatMap(this::requireUpdatedVersion);
    }

    private Mono<Void> requireUpdatedVersion(int rows) {
        return rows == 1 ? Mono.empty() : Mono.error(new ProjectVersionConflictException());
    }

    @Transactional
    public Mono<ProjectResponse> updateProject(UUID id, CreateProjectRequest request, String updatedBy) {
        return projectRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Проект не найден: " + id)))
                .flatMap(current -> {
                    ProjectPatchRequest patch = new ProjectPatchRequest();
                    patch.setExpectedUpdatedAt(current.getUpdatedAt());
                    patch.setName(request.name());
                    // The legacy rename form cannot distinguish an omitted
                    // optional field from an explicit JSON null. Preserve
                    // existing metadata here; the canonical PATCH endpoint
                    // remains the only API that can explicitly clear it.
                    if (request.description() != null) {
                        patch.setDescription(request.description());
                    }
                    if (request.confluenceUrl() != null) {
                        patch.setConfluenceUrl(request.confluenceUrl());
                    }
                    if (request.jiraProjectKey() != null) {
                        patch.setJiraProjectKey(request.jiraProjectKey());
                    }
                    return patchProject(id, patch, updatedBy);
                });
    }

    /**
     * Applies only supplied project metadata. Optional empty values explicitly
     * clear a field; omitted values keep the stored value intact.
     */
    @Transactional
    public Mono<ProjectResponse> patchProject(UUID id, ProjectPatchRequest request, String updatedBy) {
        if (request == null || request.expectedUpdatedAt() == null) {
            return Mono.error(new IllegalArgumentException(
                    "expectedUpdatedAt is required"));
        }
        return projectRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Проект не найден: " + id)))
                .flatMap(project -> validateNameChange(project, request.name())
                        .thenReturn(project))
                .flatMap(project -> updateProjectIfVersionMatches(project, request))
                .flatMap(this::toProjectWithStats)
                .doOnSuccess(p -> log.info("Проект обновлен: {} (by {})", id, updatedBy));
    }

    private Mono<TestCaseProject> updateProjectIfVersionMatches(
            TestCaseProject project,
            ProjectPatchRequest request
    ) {
        OffsetDateTime expectedUpdatedAt = request.expectedUpdatedAt();
        applyPatch(project, request);
        return projectRepository.updateMetadataIfVersionMatches(
                        project.getId(),
                        project.getName(),
                        project.getDescription(),
                        project.getConfluenceUrl(),
                        project.getJiraProjectKey(),
                        project.getUpdatedAt(),
                        expectedUpdatedAt)
                .switchIfEmpty(Mono.error(new ProjectVersionConflictException()));
    }

    private Mono<Void> validateNameChange(TestCaseProject project, String requestedName) {
        if (requestedName == null) {
            return Mono.empty();
        }
        String name = trimToNull(requestedName);
        if (name == null) {
            return Mono.error(new IllegalArgumentException("Название проекта обязательно"));
        }
        if (normalizedNameKey(name).equals(normalizedNameKey(project.getName()))) {
            return Mono.empty();
        }
        return projectRepository.findByNormalizedName(name)
                .filter(existing -> !existing.getId().equals(project.getId()))
                .flatMap(existing -> Mono.<Void>error(new IllegalArgumentException(
                        "Проект с названием '" + name + "' уже существует")))
                .then();
    }

    private static TestCaseProject applyPatch(TestCaseProject project, ProjectPatchRequest request) {
        if (request.hasName()) {
            project.setName(trimToNull(request.name()));
        }
        if (request.hasDescription()) {
            project.setDescription(trimToNull(request.description()));
        }
        if (request.hasConfluenceUrl()) {
            project.setConfluenceUrl(trimToNull(request.confluenceUrl()));
        }
        if (request.hasJiraProjectKey()) {
            project.setJiraProjectKey(trimToNull(request.jiraProjectKey()));
        }
        project.setUpdatedAt(OffsetDateTime.now());
        return project;
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String normalizedNameKey(String value) {
        String trimmed = trimToNull(value);
        return trimmed == null ? "" : trimmed.toLowerCase(Locale.ROOT);
    }

    @Transactional
    public Mono<Void> deleteProject(UUID id) {
        return projectDeletionService.deleteIfUnused(id)
                .doOnSuccess(v -> log.info("Проект удален: {}", id));
    }
}
