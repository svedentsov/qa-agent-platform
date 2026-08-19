package com.svedentsov.qa.projects.api;

import com.svedentsov.qa.projects.application.ProjectAccessPolicy;
import com.svedentsov.qa.tms.api.dto.CreateProjectRequest;
import com.svedentsov.qa.tms.api.dto.ProjectResponse;
import com.svedentsov.qa.tms.application.service.ProjectService;
import com.svedentsov.qa.tms.domain.integration.entity.TestCaseProject;
import com.svedentsov.qa.tms.infrastructure.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.Locale;
import java.util.UUID;

/**
 * Platform-level project catalog.
 *
 * <p>The first version deliberately delegates persistence to the established
 * TMS project service, so existing project identifiers and TMS/Issues/Push
 * flows remain compatible while the UI gets a neutral entry point.</p>
 */
@RestController
@RequestMapping("/api/v1/projects")
@Tag(name = "Projects", description = "Единый каталог проектов платформы")
public class ProjectCatalogController {

    private static final String PROJECT_SCOPE_POLICY = "PROJECT_CATALOG_SCOPE";

    private final ProjectService projectService;
    private final ProjectAccessPolicy projectAccessPolicy;

    public ProjectCatalogController(
            ProjectService projectService,
            ProjectAccessPolicy projectAccessPolicy
    ) {
        this.projectService = projectService;
        this.projectAccessPolicy = projectAccessPolicy;
    }

    @GetMapping
    @Operation(summary = "Получить проекты платформы")
    public Flux<ProjectResponse> getProjects(
            @RequestParam(defaultValue = "ACTIVE") String status,
            @RequestParam(required = false) String q
    ) {
        String normalizedStatus = status == null ? "ACTIVE" : status.trim().toUpperCase(Locale.ROOT);
        Flux<ProjectResponse> projects = "ARCHIVED".equals(normalizedStatus)
                ? projectService.getAllProjects().filter(project -> project.status() == TestCaseProject.ProjectStatus.ARCHIVED)
                : "ALL".equals(normalizedStatus)
                        ? projectService.getAllProjects()
                        : projectService.getActiveProjects();

        String normalizedQuery = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
        Flux<ProjectResponse> filtered = normalizedQuery.isEmpty()
                ? projects
                : projects.filter(project -> matches(project, normalizedQuery));
        Flux<TestCaseProject> accessible = "ACTIVE".equals(normalizedStatus)
                ? projectAccessPolicy.accessibleActiveProjects()
                : projectAccessPolicy.accessibleProjects();
        return accessible.map(TestCaseProject::getId)
                .collect(java.util.stream.Collectors.toUnmodifiableSet())
                .flatMapMany(allowed -> filtered.filter(
                        project -> allowed.contains(project.id())));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Получить проект платформы")
    public Mono<ProjectResponse> getProject(@PathVariable UUID id) {
        return projectAccessPolicy.requireProjectAccess(id, PROJECT_SCOPE_POLICY)
                .then(projectService.getProject(id));
    }

    @PostMapping
    @Operation(summary = "Создать проект платформы")
    public Mono<ResponseEntity<ProjectResponse>> createProject(
            @Valid @RequestBody CreateProjectRequest request,
            @CurrentUser String userName
    ) {
        return projectService.createProject(request, userName)
                .map(project -> ResponseEntity.status(HttpStatus.CREATED).body(project));
    }

    @PatchMapping("/{id}")
    @Operation(summary = "Частично обновить метаданные проекта")
    public Mono<ProjectResponse> patchProject(
            @PathVariable UUID id,
            @Valid @RequestBody ProjectPatchRequest request,
            @CurrentUser String userName
    ) {
        return projectAccessPolicy.requireProjectAccess(id, PROJECT_SCOPE_POLICY)
                .then(projectService.patchProject(id, request, userName));
    }

    @PostMapping("/{id}/archive")
    @Operation(summary = "Архивировать проект")
    public Mono<ResponseEntity<Void>> archiveProject(@PathVariable UUID id) {
        return projectAccessPolicy.requireProjectAccess(id, PROJECT_SCOPE_POLICY)
                .then(projectService.archiveProject(id))
                .thenReturn(ResponseEntity.noContent().build());
    }

    @PostMapping("/{id}/restore")
    @Operation(summary = "Восстановить проект")
    public Mono<ResponseEntity<Void>> restoreProject(@PathVariable UUID id) {
        return projectAccessPolicy.requireProjectAccess(id, PROJECT_SCOPE_POLICY)
                .then(projectService.unarchiveProject(id))
                .thenReturn(ResponseEntity.noContent().build());
    }

    private static boolean matches(ProjectResponse project, String query) {
        return contains(project.name(), query)
                || contains(project.description(), query)
                || contains(project.jiraProjectKey(), query);
    }

    private static boolean contains(String value, String query) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(query);
    }
}
