package com.example.ragollama.testcases.api.controller;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.integrations.domain.ConfluenceFetcherAgent;
import com.example.ragollama.testcases.api.dto.*;
import com.example.ragollama.testcases.application.service.TestCaseManagementService;
import com.example.ragollama.testcases.application.service.TestCaseWorkflowService;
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
import java.util.Map;
import java.util.UUID;

/**
 * REST контроллер для управления тест-кейсами.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/test-cases")
@RequiredArgsConstructor
@Tag(name = "Test Case Management", description = "API для управления тест-кейсами с Human-in-the-Loop workflow")
public class TestCaseController {

    private final TestCaseManagementService managementService;
    private final TestCaseWorkflowService workflowService;
    private final ConfluenceFetcherAgent confluenceFetcherAgent;

    // ==================== Project Endpoints ====================

    @PostMapping("/projects")
    @Operation(summary = "Создать новый проект для тест-кейсов")
    public Mono<ResponseEntity<ProjectResponse>> createProject(
            @Valid @RequestBody CreateProjectRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return managementService.createProject(request, userName)
                .map(response -> ResponseEntity.status(HttpStatus.CREATED).body(response));
    }

    @GetMapping("/projects")
    @Operation(summary = "Получить список всех проектов")
    public Flux<ProjectResponse> getAllProjects() {
        return managementService.getAllProjects();
    }

    @GetMapping("/projects/active")
    @Operation(summary = "Получить список активных проектов")
    public Flux<ProjectResponse> getActiveProjects() {
        return managementService.getActiveProjects();
    }

    @GetMapping("/projects/{id}")
    @Operation(summary = "Получить проект по ID")
    public Mono<ResponseEntity<ProjectResponse>> getProject(@PathVariable UUID id) {
        return managementService.getProject(id)
                .map(ResponseEntity::ok);
    }

    @PostMapping("/projects/{id}/archive")
    @Operation(summary = "Архивировать проект")
    public Mono<ResponseEntity<Void>> archiveProject(@PathVariable UUID id) {
        return managementService.archiveProject(id)
                .thenReturn(ResponseEntity.ok().build());
    }

    @PostMapping("/projects/{id}/unarchive")
    @Operation(summary = "Разархивировать проект")
    public Mono<ResponseEntity<Void>> unarchiveProject(@PathVariable UUID id) {
        return managementService.unarchiveProject(id)
                .thenReturn(ResponseEntity.ok().build());
    }

    @PutMapping("/projects/{id}")
    @Operation(summary = "Обновить проект")
    public Mono<ResponseEntity<ProjectResponse>> updateProject(
            @PathVariable UUID id,
            @Valid @RequestBody CreateProjectRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return managementService.updateProject(id, request, userName)
                .map(ResponseEntity::ok);
    }

    @DeleteMapping("/projects/{id}")
    @Operation(summary = "Удалить проект")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public Mono<Void> deleteProject(@PathVariable UUID id) {
        return managementService.deleteProject(id);
    }

    // ==================== Source/Import Endpoints ====================

    @PostMapping("/import/confluence")
    @Operation(summary = "Импортировать требования из Confluence")
    public Mono<ResponseEntity<?>> importFromConfluence(
            @Valid @RequestBody ImportFromConfluenceRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {

        if (request.confluencePageId() == null || request.confluencePageId().isBlank()) {
            return Mono.just(ResponseEntity.badRequest().body("confluencePageId обязателен для импорта"));
        }

        AgentContext context = new AgentContext(Map.of("pageId", request.confluencePageId()));

        return confluenceFetcherAgent.execute(context)
                .flatMap(result -> {
                    if (result.status() == AgentResult.Status.FAILURE) {
                        return Mono.just(ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                                .body("Ошибка получения данных из Confluence: " + result.summary()));
                    }

                    String content = (String) result.details().get("requirementsText");
                    String title = (String) result.details().getOrDefault("sourceTitle", request.title());
                    String contentHash = java.util.Base64.getEncoder()
                            .encodeToString(content.getBytes())
                            .substring(0, 64);

                    ImportFromConfluenceRequest updatedRequest = new ImportFromConfluenceRequest(
                            request.projectId(),
                            request.confluenceUrl(),
                            request.confluencePageId(),
                            title
                    );

                    return managementService.importFromConfluence(updatedRequest, content, contentHash, userName)
                            .map(source -> ResponseEntity.status(HttpStatus.CREATED).body(source));
                })
                .onErrorResume(e -> {
                    log.error("Ошибка импорта из Confluence: {}", e.getMessage(), e);
                    return Mono.just(ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                            .body("Не удалось получить данные из Confluence: " + e.getMessage()));
                });
    }

    @GetMapping("/projects/{projectId}/sources")
    @Operation(summary = "Получить источники требований проекта")
    public Flux<SourceResponse> getSourcesByProject(@PathVariable UUID projectId) {
        return managementService.getSourcesByProject(projectId);
    }

    // ==================== Draft Endpoints ====================

    @PostMapping("/drafts/{id}/generate")
    @Operation(summary = "Запустить генерацию черновика чек-листа из источника")
    public Mono<ResponseEntity<ChecklistDraftResponse>> generateDraft(
            @PathVariable UUID id,
            @Valid @RequestBody GenerateDraftRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return workflowService.startDraftGeneration(id, request, userName)
                .map(ResponseEntity::ok);
    }

    @GetMapping("/drafts/{id}")
    @Operation(summary = "Получить черновик чек-листа")
    public Mono<ResponseEntity<ChecklistDraftResponse>> getDraft(@PathVariable UUID id) {
        return managementService.getDraft(id)
                .map(ResponseEntity::ok);
    }

    @GetMapping("/projects/{projectId}/drafts")
    @Operation(summary = "Получить черновики проекта")
    public Flux<ChecklistDraftResponse> getDraftsByProject(@PathVariable UUID projectId) {
        return managementService.getDraftsByProject(projectId);
    }

    @PutMapping("/drafts/{id}")
    @Operation(summary = "Обновить черновик чек-листа (редактирование)")
    public Mono<ResponseEntity<ChecklistDraftResponse>> updateDraft(
            @PathVariable UUID id,
            @Valid @RequestBody UpdateDraftRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return managementService.updateDraft(id, request, userName)
                .map(ResponseEntity::ok);
    }

    @PostMapping("/drafts/{id}/submit")
    @Operation(summary = "Отправить черновик на детализацию (после ревью)")
    public Mono<ResponseEntity<List<TestCaseResponse>>> submitDraftForDetailing(
            @PathVariable UUID id,
            @Valid @RequestBody GenerateTestCasesRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return workflowService.startTestCaseGeneration(id, request, userName)
                .map(testCases -> ResponseEntity.accepted().body(testCases));
    }

    @PostMapping("/drafts/{id}/review")
    @Operation(summary = "Ревью черновика (одобрить/отклонить)")
    public Mono<ResponseEntity<ChecklistDraftResponse>> reviewDraft(
            @PathVariable UUID id,
            @Valid @RequestBody ReviewDraftRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return managementService.reviewDraft(id, request, userName)
                .map(ResponseEntity::ok);
    }

    // ==================== Test Case Endpoints ====================

    @PostMapping
    @Operation(summary = "Создать тест-кейс вручную")
    public Mono<ResponseEntity<TestCaseResponse>> createTestCase(
            @Valid @RequestBody CreateTestCaseRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return managementService.createTestCase(request, userName)
                .map(response -> ResponseEntity.status(HttpStatus.CREATED).body(response));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Получить тест-кейс по ID")
    public Mono<ResponseEntity<TestCaseResponse>> getTestCase(@PathVariable UUID id) {
        return managementService.getTestCase(id)
                .map(ResponseEntity::ok);
    }

    @GetMapping("/projects/{projectId}/test-cases")
    @Operation(summary = "Получить тест-кейсы проекта")
    public Flux<TestCaseResponse> getTestCasesByProject(@PathVariable UUID projectId) {
        return managementService.getTestCasesByProject(projectId);
    }

    @GetMapping("/drafts/{draftId}/test-cases")
    @Operation(summary = "Получить тест-кейсы, созданные из черновика")
    public Flux<TestCaseResponse> getTestCasesByDraft(@PathVariable UUID draftId) {
        return managementService.getTestCasesByDraft(draftId);
    }

    @PutMapping("/{id}")
    @Operation(summary = "Обновить тест-кейс")
    public Mono<ResponseEntity<TestCaseResponse>> updateTestCase(
            @PathVariable UUID id,
            @Valid @RequestBody UpdateTestCaseRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return managementService.updateTestCase(id, request, userName)
                .map(ResponseEntity::ok);
    }

    @PostMapping("/{id}/review")
    @Operation(summary = "Ревью тест-кейса (финальное одобрение)")
    public Mono<ResponseEntity<TestCaseResponse>> reviewTestCase(
            @PathVariable UUID id,
            @Valid @RequestBody ReviewTestCaseRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return managementService.reviewTestCase(id, request, userName)
                .map(ResponseEntity::ok);
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Удалить тест-кейс")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public Mono<Void> deleteTestCase(@PathVariable UUID id) {
        return managementService.deleteTestCase(id);
    }

    // ==================== Workflow Endpoints ====================

    @GetMapping("/pending-reviews")
    @Operation(summary = "Получить количество ожидающих ревью")
    public Mono<ResponseEntity<Long>> getPendingReviews(
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return managementService.countPendingReviews(userName)
                .map(ResponseEntity::ok);
    }

    @PostMapping("/drafts/{id}/generate-test-cases")
    @Operation(summary = "Сгенерировать детальные тест-кейсы из черновика")
    public Mono<ResponseEntity<List<TestCaseResponse>>> generateTestCasesFromDraft(
            @PathVariable UUID id,
            @Valid @RequestBody GenerateTestCasesRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        log.info("Запуск генерации тест-кейсов из черновика {} пользователем {}", id, userName);

        return workflowService.startTestCaseGeneration(id, request, userName)
                .map(testCases -> ResponseEntity.accepted().body(testCases));
    }
}
