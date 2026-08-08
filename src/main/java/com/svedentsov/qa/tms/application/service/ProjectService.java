package com.svedentsov.qa.tms.application.service;

import com.svedentsov.qa.shared.exception.NotFoundException;
import com.svedentsov.qa.projects.api.ProjectPatchRequest;
import com.svedentsov.qa.tms.api.dto.CreateProjectRequest;
import com.svedentsov.qa.tms.api.dto.ProjectResponse;
import com.svedentsov.qa.tms.application.mapper.TestCaseMapper;
import com.svedentsov.qa.tms.application.port.ProjectDeletionCleanup;
import com.svedentsov.qa.tms.domain.integration.entity.TestCaseProject;
import com.svedentsov.qa.tms.domain.integration.repository.TestCaseProjectRepository;
import com.svedentsov.qa.tms.domain.testcase.model.TestCaseStatus;
import com.svedentsov.qa.tms.domain.testcase.repository.TestCaseRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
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
    private final List<ProjectDeletionCleanup> projectDeletionCleanups;

    public Mono<ProjectResponse> createProject(CreateProjectRequest request, String createdBy) {
        return projectRepository.existsByName(request.name())
                .flatMap(exists -> {
                    if (Boolean.TRUE.equals(exists)) {
                        return Mono.error(new IllegalArgumentException(
                                "Проект с названием '" + request.name() + "' уже существует"));
                    }
                    return projectRepository.findMaxSortOrder()
                            .defaultIfEmpty(-1)
                            .flatMap(maxSortOrder -> {
                                TestCaseProject project = mapper.toProjectEntity(request, createdBy);
                                project.setCreatedAt(OffsetDateTime.now());
                                project.setUpdatedAt(OffsetDateTime.now());
                                project.setSortOrder(maxSortOrder + 1);
                                return projectRepository.save(project);
                            });
                })
                .map(project -> {
                    log.info("Создан новый проект тест-кейсов: {} (id={})", project.getName(), project.getId());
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
                    java.util.Set<String> existingNames = new java.util.HashSet<>(existingNamesList);
                    // Находим минимальный свободный номер
                    int index = 1;
                    while (existingNames.contains("Новый проект " + index)) {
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
                    log.info("Создан новый проект тест-кейсов с автогенерированным названием: {} (id={})", project.getName(), project.getId());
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
        final int[] index = {0};
        return Flux.fromIterable(projectIds)
                .concatMap(id ->
                        projectRepository.findById(id)
                                .flatMap(project -> {
                                    project.setSortOrder(index[0]++);
                                    project.setUpdatedAt(OffsetDateTime.now());
                                    return projectRepository.save(project);
                                })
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
        return projectRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Проект не найден: " + id)))
                .flatMap(project -> {
                    project.setStatus(TestCaseProject.ProjectStatus.ARCHIVED);
                    project.setUpdatedAt(OffsetDateTime.now());
                    return projectRepository.save(project);
                })
                .doOnSuccess(p -> log.info("Проект архивирован: {}", id))
                .then();
    }

    @Transactional
    public Mono<Void> unarchiveProject(UUID id) {
        return projectRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Проект не найден: " + id)))
                .flatMap(project -> {
                    project.setStatus(TestCaseProject.ProjectStatus.ACTIVE);
                    project.setUpdatedAt(OffsetDateTime.now());
                    return projectRepository.save(project);
                })
                .doOnSuccess(p -> log.info("Проект разархивирован: {}", id))
                .then();
    }

    @Transactional
    public Mono<ProjectResponse> updateProject(UUID id, CreateProjectRequest request, String updatedBy) {
        return patchProject(id, new ProjectPatchRequest(
                request.name(),
                request.description(),
                request.confluenceUrl(),
                request.jiraProjectKey()
        ), updatedBy);
    }

    /**
     * Applies only supplied project metadata. Optional empty values explicitly
     * clear a field; omitted values keep the stored value intact.
     */
    @Transactional
    public Mono<ProjectResponse> patchProject(UUID id, ProjectPatchRequest request, String updatedBy) {
        return projectRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Проект не найден: " + id)))
                .flatMap(project -> validateNameChange(project, request.name())
                        .thenReturn(project))
                .map(project -> applyPatch(project, request))
                .flatMap(projectRepository::save)
                .flatMap(this::toProjectWithStats)
                .doOnSuccess(p -> log.info("Проект обновлен: {} (by {})", id, updatedBy));
    }

    private Mono<Void> validateNameChange(TestCaseProject project, String requestedName) {
        if (requestedName == null) {
            return Mono.empty();
        }
        String name = trimToNull(requestedName);
        if (name == null) {
            return Mono.error(new IllegalArgumentException("Название проекта обязательно"));
        }
        if (name.equals(project.getName())) {
            return Mono.empty();
        }
        return projectRepository.findByName(name)
                .filter(existing -> !existing.getId().equals(project.getId()))
                .flatMap(existing -> Mono.<Void>error(new IllegalArgumentException(
                        "Проект с названием '" + name + "' уже существует")))
                .then();
    }

    private static TestCaseProject applyPatch(TestCaseProject project, ProjectPatchRequest request) {
        if (request.name() != null) {
            project.setName(trimToNull(request.name()));
        }
        if (request.description() != null) {
            project.setDescription(trimToNull(request.description()));
        }
        if (request.confluenceUrl() != null) {
            project.setConfluenceUrl(trimToNull(request.confluenceUrl()));
        }
        if (request.jiraProjectKey() != null) {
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

    @Transactional
    public Mono<Void> deleteProject(UUID id) {
        return projectRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Проект не найден: " + id)))
                .flatMap(project -> projectRepository.delete(project)
                        .thenMany(Flux.fromIterable(projectDeletionCleanups)
                                .concatMap(cleanup -> cleanup.deleteProjectStorage(id)))
                        .then())
                .doOnSuccess(v -> log.info("Проект удален: {}", id));
    }
}
