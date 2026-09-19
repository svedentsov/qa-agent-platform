package com.svedentsov.qa.tms.api.controller;

import com.svedentsov.qa.projects.application.ProjectAccessPolicy;
import com.svedentsov.qa.projects.application.ProjectAction;
import com.svedentsov.qa.tms.infrastructure.security.CurrentUser;

import com.svedentsov.qa.tms.api.dto.CreateProjectRequest;
import com.svedentsov.qa.tms.api.dto.ProjectResponse;
import com.svedentsov.qa.tms.application.service.ProjectService;
import com.svedentsov.qa.tms.domain.integration.entity.TestCaseProject;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * REST контроллер для управления проектами тест-кейсов.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/tms/projects")
@RequiredArgsConstructor
@Tag(name = "Project Management", description = "API для управления проектами тест-кейсов")
public class ProjectController {

    private static final String PROJECT_SCOPE_POLICY = "TMS_PROJECT_SCOPE";

    private final ProjectService projectService;
    private final ProjectAccessPolicy projectAccessPolicy;

    @PostMapping
    @Operation(summary = "Создать новый проект для тест-кейсов")
    public Mono<ResponseEntity<ProjectResponse>> createProject(
            @Valid @RequestBody CreateProjectRequest request,
            @CurrentUser String userName) {
        return projectAccessPolicy.requireCreate()
                .then(Mono.defer(() -> projectService.createProject(request, userName)))
                .map(response -> ResponseEntity.status(HttpStatus.CREATED).body(response));
    }

    @PostMapping("/quick")
    @Operation(summary = "Быстрое создание проекта с автогенерированным названием")
    public Mono<ResponseEntity<ProjectResponse>> createProjectQuick(
            @CurrentUser String userName) {
        return projectAccessPolicy.requireCreate()
                .then(Mono.defer(() -> projectService.createProjectWithAutoName(userName)))
                .map(response -> ResponseEntity.status(HttpStatus.CREATED).body(response));
    }

    @GetMapping
    @Operation(summary = "Получить список всех проектов")
    public Flux<ProjectResponse> getAllProjects() {
        return projectAccessPolicy.requireView()
                .flatMapMany(ignored -> accessibleResponses(
                        Flux.defer(projectService::getAllProjects),
                        projectAccessPolicy.accessibleProjects()));
    }

    @GetMapping("/active")
    @Operation(summary = "Получить список активных проектов")
    public Flux<ProjectResponse> getActiveProjects() {
        return projectAccessPolicy.requireView()
                .flatMapMany(ignored -> accessibleResponses(
                        Flux.defer(projectService::getActiveProjects),
                        projectAccessPolicy.accessibleActiveProjects()));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Получить проект по ID")
    public Mono<ResponseEntity<ProjectResponse>> getProject(@PathVariable UUID id) {
        return projectAccessPolicy.requireProjectAccess(id, PROJECT_SCOPE_POLICY)
                .then(Mono.defer(() -> projectService.getProject(id)))
                .map(ResponseEntity::ok);
    }

    @PostMapping("/{id}/archive")
    @Operation(summary = "Архивировать проект")
    public Mono<ResponseEntity<Void>> archiveProject(@PathVariable UUID id) {
        return projectAccessPolicy.requireProjectAction(
                        id, PROJECT_SCOPE_POLICY, ProjectAction.ARCHIVE)
                .then(Mono.defer(() -> projectService.archiveProject(id)))
                .thenReturn(ResponseEntity.noContent().<Void>build());
    }

    @PostMapping("/{id}/unarchive")
    @Operation(summary = "Разархивировать проект")
    public Mono<ResponseEntity<Void>> unarchiveProject(@PathVariable UUID id) {
        return projectAccessPolicy.requireProjectAction(
                        id, PROJECT_SCOPE_POLICY, ProjectAction.RESTORE)
                .then(Mono.defer(() -> projectService.unarchiveProject(id)))
                .thenReturn(ResponseEntity.noContent().<Void>build());
    }

    @PutMapping("/{id}")
    @Operation(summary = "Обновить проект")
    public Mono<ResponseEntity<ProjectResponse>> updateProject(
            @PathVariable UUID id,
            @Valid @RequestBody CreateProjectRequest request,
            @CurrentUser String userName) {
        return projectAccessPolicy.requireProjectAction(
                        id, PROJECT_SCOPE_POLICY, ProjectAction.EDIT)
                .then(Mono.defer(() -> projectService.updateProject(id, request, userName)))
                .map(ResponseEntity::ok);
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Удалить проект")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public Mono<Void> deleteProject(@PathVariable UUID id) {
        return projectAccessPolicy.requireProjectAction(
                        id, PROJECT_SCOPE_POLICY, ProjectAction.DELETE)
                .then(Mono.defer(() -> projectService.deleteProject(id)));
    }

    @PutMapping("/reorder")
    @Operation(summary = "Обновить порядок проектов")
    public Mono<ResponseEntity<Void>> reorderProjects(@RequestBody List<UUID> projectIds) {
        List<UUID> requestedProjectIds = projectIds == null ? List.of() : List.copyOf(projectIds);
        return Flux.fromIterable(requestedProjectIds)
                .concatMap(id -> projectAccessPolicy.requireProjectAction(
                        id, PROJECT_SCOPE_POLICY, ProjectAction.EDIT))
                .then(Mono.defer(() -> projectService.reorderProjects(requestedProjectIds)))
                .thenReturn(ResponseEntity.noContent().<Void>build());
    }

    /**
     * Keeps the legacy array response while filtering it through the same
     * authoritative project scope used by other modules.
     */
    private Flux<ProjectResponse> accessibleResponses(
            Flux<ProjectResponse> responses,
            Flux<TestCaseProject> accessibleProjects
    ) {
        return accessibleProjects
                .map(TestCaseProject::getId)
                .collect(Collectors.toUnmodifiableSet())
                .flatMapMany(allowedIds -> responses.filter(
                        response -> response.id() != null && allowedIds.contains(response.id())));
    }
}
