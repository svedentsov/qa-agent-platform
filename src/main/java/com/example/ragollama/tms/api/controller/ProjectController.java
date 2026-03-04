package com.example.ragollama.tms.api.controller;

import com.example.ragollama.tms.api.dto.ChecklistDraftResponse;
import com.example.ragollama.tms.api.dto.CreateProjectRequest;
import com.example.ragollama.tms.api.dto.ProjectResponse;
import com.example.ragollama.tms.application.service.DraftService;
import com.example.ragollama.tms.application.service.ProjectService;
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

/**
 * REST контроллер для управления проектами тест-кейсов.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/tms/projects")
@RequiredArgsConstructor
@Tag(name = "Project Management", description = "API для управления проектами тест-кейсов")
public class ProjectController {

    private final ProjectService projectService;
    private final DraftService draftService;

    @PostMapping
    @Operation(summary = "Создать новый проект для тест-кейсов")
    public Mono<ResponseEntity<ProjectResponse>> createProject(
            @Valid @RequestBody CreateProjectRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return projectService.createProject(request, userName)
                .map(response -> ResponseEntity.status(HttpStatus.CREATED).body(response));
    }

    @PostMapping("/quick")
    @Operation(summary = "Быстрое создание проекта с автогенерированным названием")
    public Mono<ResponseEntity<ProjectResponse>> createProjectQuick(
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return projectService.createProjectWithAutoName(userName)
                .map(response -> ResponseEntity.status(HttpStatus.CREATED).body(response));
    }

    @GetMapping
    @Operation(summary = "Получить список всех проектов")
    public Flux<ProjectResponse> getAllProjects() {
        return projectService.getAllProjects();
    }

    @GetMapping("/active")
    @Operation(summary = "Получить список активных проектов")
    public Flux<ProjectResponse> getActiveProjects() {
        return projectService.getActiveProjects();
    }

    @GetMapping("/{id}")
    @Operation(summary = "Получить проект по ID")
    public Mono<ResponseEntity<ProjectResponse>> getProject(@PathVariable UUID id) {
        return projectService.getProject(id)
                .map(ResponseEntity::ok);
    }

    @GetMapping("/{id}/drafts")
    @Operation(summary = "Получить черновики чек-листов проекта")
    public Flux<ChecklistDraftResponse> getProjectDrafts(@PathVariable UUID id) {
        return draftService.getDraftsByProject(id);
    }

    @PostMapping("/{id}/archive")
    @Operation(summary = "Архивировать проект")
    public Mono<ResponseEntity<Void>> archiveProject(@PathVariable UUID id) {
        return projectService.archiveProject(id)
                .thenReturn(ResponseEntity.noContent().<Void>build());
    }

    @PostMapping("/{id}/unarchive")
    @Operation(summary = "Разархивировать проект")
    public Mono<ResponseEntity<Void>> unarchiveProject(@PathVariable UUID id) {
        return projectService.unarchiveProject(id)
                .thenReturn(ResponseEntity.noContent().<Void>build());
    }

    @PutMapping("/{id}")
    @Operation(summary = "Обновить проект")
    public Mono<ResponseEntity<ProjectResponse>> updateProject(
            @PathVariable UUID id,
            @Valid @RequestBody CreateProjectRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return projectService.updateProject(id, request, userName)
                .map(ResponseEntity::ok);
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Удалить проект")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public Mono<Void> deleteProject(@PathVariable UUID id) {
        return projectService.deleteProject(id);
    }

    @PutMapping("/reorder")
    @Operation(summary = "Обновить порядок проектов")
    public Mono<ResponseEntity<Void>> reorderProjects(@RequestBody List<UUID> projectIds) {
        return projectService.reorderProjects(projectIds)
                .thenReturn(ResponseEntity.noContent().<Void>build());
    }
}