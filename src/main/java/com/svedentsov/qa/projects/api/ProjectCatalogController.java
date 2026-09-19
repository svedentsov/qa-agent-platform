package com.svedentsov.qa.projects.api;

import com.svedentsov.qa.projects.application.ProjectCatalogService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

import java.util.UUID;

/** Canonical platform project catalog API. */
@RestController
@RequestMapping("/api/v1/projects")
@Tag(name = "Projects", description = "Единый каталог проектов платформы")
public class ProjectCatalogController {

    private final ProjectCatalogService catalogService;

    public ProjectCatalogController(ProjectCatalogService catalogService) {
        this.catalogService = catalogService;
    }

    @GetMapping
    @Operation(summary = "Получить доступные проекты платформы")
    public Mono<ProjectPageResponse> getProjects(
            @RequestParam(defaultValue = "ACTIVE") String status,
            @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "updatedAt") String sort,
            @RequestParam(defaultValue = "desc") String direction,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int limit
    ) {
        return catalogService.list(status, q, sort, direction, page, limit);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Получить карточку доступного проекта")
    public Mono<ProjectDetailResponse> getProject(@PathVariable UUID id) {
        return catalogService.get(id);
    }

    @GetMapping("/{id}/usage")
    @Operation(summary = "Получить сводку использования проекта")
    public Mono<ProjectUsageResponse> getUsage(@PathVariable UUID id) {
        return catalogService.usage(id);
    }

    @PostMapping
    @Operation(summary = "Создать проект платформы")
    public Mono<ResponseEntity<ProjectDetailResponse>> createProject(
            @Valid @RequestBody ProjectCreateRequest request
    ) {
        return catalogService.create(request)
                .map(response -> ResponseEntity.status(HttpStatus.CREATED).body(response));
    }

    @PatchMapping("/{id}")
    @Operation(summary = "Частично обновить метаданные проекта")
    public Mono<ProjectDetailResponse> patchProject(
            @PathVariable UUID id,
            @Valid @RequestBody ProjectPatchRequest request
    ) {
        return catalogService.patch(id, request);
    }

    @PostMapping("/{id}/archive")
    @Operation(summary = "Архивировать проект")
    public Mono<ResponseEntity<Void>> archiveProject(@PathVariable UUID id) {
        return catalogService.archive(id)
                .thenReturn(ResponseEntity.noContent().build());
    }

    @PostMapping("/{id}/restore")
    @Operation(summary = "Восстановить проект")
    public Mono<ResponseEntity<Void>> restoreProject(@PathVariable UUID id) {
        return catalogService.restore(id)
                .thenReturn(ResponseEntity.noContent().build());
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Удалить только неиспользуемый проект")
    public Mono<ResponseEntity<Void>> deleteProject(@PathVariable UUID id) {
        return catalogService.delete(id)
                .thenReturn(ResponseEntity.noContent().build());
    }
}
