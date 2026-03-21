package com.example.ragollama.tms.application.service;

import com.example.ragollama.shared.exception.NotFoundException;
import com.example.ragollama.tms.api.dto.CreateProjectRequest;
import com.example.ragollama.tms.api.dto.ProjectResponse;
import com.example.ragollama.tms.application.mapper.TestCaseMapper;
import com.example.ragollama.tms.domain.integration.entity.TestCaseProject;
import com.example.ragollama.tms.domain.integration.repository.TestCaseProjectRepository;
import com.example.ragollama.tms.domain.testcase.model.TestCaseStatus;
import com.example.ragollama.tms.domain.testcase.repository.TestCaseRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.List;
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
                .flatMap(this::toProjectWithStats);
    }

    public Flux<ProjectResponse> getActiveProjects() {
        return projectRepository.findAllByStatusOrderBySortOrderAscCreatedAtDesc(TestCaseProject.ProjectStatus.ACTIVE)
                .flatMap(this::toProjectWithStats);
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
        return projectRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Проект не найден: " + id)))
                .flatMap(project -> {
                    project.setName(request.name());
                    project.setDescription(request.description());
                    project.setConfluenceUrl(request.confluenceUrl());
                    project.setJiraProjectKey(request.jiraProjectKey());
                    project.setUpdatedAt(OffsetDateTime.now());
                    return projectRepository.save(project);
                })
                .flatMap(this::toProjectWithStats)
                .doOnSuccess(p -> log.info("Проект обновлен: {} (by {})", id, updatedBy));
    }

    @Transactional
    public Mono<Void> deleteProject(UUID id) {
        return projectRepository.findById(id)
                .switchIfEmpty(Mono.error(new NotFoundException("Проект не найден: " + id)))
                .flatMap(projectRepository::delete)
                .doOnSuccess(v -> log.info("Проект удален: {}", id));
    }
}