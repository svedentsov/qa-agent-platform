package com.example.ragollama.testcases.api.controller;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.agent.history.AgentExecutionHistory;
import com.example.ragollama.agent.history.AgentExecutionHistoryService;
import com.example.ragollama.agent.integrations.domain.ConfluenceFetcherAgent;
import com.example.ragollama.agent.orchestration.model.PendingApproval;
import com.example.ragollama.agent.pipelines.core.domain.PipelineExecution;
import com.example.ragollama.agent.pipelines.core.service.PipelineExecutionService;
import com.example.ragollama.testcases.api.dto.*;
import com.example.ragollama.testcases.application.service.AgentExecutionService;
import com.example.ragollama.testcases.application.service.TestCaseApprovalService;
import com.example.ragollama.testcases.application.service.TestCaseManagementService;
import com.example.ragollama.testcases.application.service.TestCaseNotificationService;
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

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * REST контроллер для управления тест-кейсами.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/tms")
@RequiredArgsConstructor
@Tag(name = "Test Case Management", description = "API для управления тест-кейсами с Human-in-the-Loop workflow")
public class TestCaseController {

    private final TestCaseManagementService managementService;
    private final TestCaseWorkflowService workflowService;
    private final ConfluenceFetcherAgent confluenceFetcherAgent;
    private final AgentExecutionService agentExecutionService;
    private final AgentExecutionHistoryService historyService;
    private final TestCaseApprovalService approvalService;
    private final TestCaseNotificationService notificationService;
    private final PipelineExecutionService pipelineExecutionService;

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
                .thenReturn(ResponseEntity.noContent().<Void>build());
    }

    @PostMapping("/projects/{id}/unarchive")
    @Operation(summary = "Разархивировать проект")
    public Mono<ResponseEntity<Void>> unarchiveProject(@PathVariable UUID id) {
        return managementService.unarchiveProject(id)
                .thenReturn(ResponseEntity.noContent().<Void>build());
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

    @PutMapping("/projects/reorder")
    @Operation(summary = "Обновить порядок проектов")
    public Mono<ResponseEntity<Void>> reorderProjects(@RequestBody List<UUID> projectIds) {
        return managementService.reorderProjects(projectIds)
                .thenReturn(ResponseEntity.noContent().<Void>build());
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

    @DeleteMapping("/sources/{id}")
    @Operation(summary = "Удалить источник")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public Mono<Void> deleteSource(@PathVariable UUID id) {
        return managementService.deleteSource(id);
    }

    @PostMapping("/sources/{id}/generate-draft")
    @Operation(summary = "Запустить генерацию черновика чек-листа из источника")
    public Mono<ResponseEntity<ChecklistDraftResponse>> generateDraftFromSource(
            @PathVariable UUID id,
            @Valid @RequestBody GenerateDraftRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return workflowService.startDraftGeneration(id, request, userName)
                .map(ResponseEntity::ok);
    }

    @PostMapping("/import/knowledge")
    @Operation(summary = "Импортировать страницу базы знаний для генерации тест-кейсов")
    public Mono<ResponseEntity<SourceResponse>> importFromKnowledge(
            @Valid @RequestBody ImportFromKnowledgeRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {

        return managementService.importFromKnowledge(request, userName)
                .map(source -> ResponseEntity.status(HttpStatus.CREATED).body(source))
                .onErrorResume(e -> {
                    log.error("Ошибка импорта из Knowledge: {}", e.getMessage(), e);
                    return Mono.just(ResponseEntity.<SourceResponse>status(HttpStatus.BAD_GATEWAY).build());
                });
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
    
    // ==================== Agent Integration Endpoints ====================
    
    @PostMapping("/{id}/agents/review")
    @Operation(summary = "Запустить AI-ревью тест-кейса")
    public Mono<ResponseEntity<AgentExecutionService.AgentExecutionResult>> runReviewAgent(
            @PathVariable UUID id,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return agentExecutionService.executeAgentForTestCase(
                "test-case-reviewer", Map.of("testCaseId", id), id, null, userName)
            .map(ResponseEntity::ok);
    }
    
    @PostMapping("/{id}/agents/similar")
    @Operation(summary = "Найти похожие тест-кейсы")
    public Mono<ResponseEntity<AgentExecutionService.AgentExecutionResult>> findSimilarCases(
            @PathVariable UUID id,
            @RequestParam(defaultValue = "0.7") double minSimilarity,
            @RequestParam(defaultValue = "10") int maxResults,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        Map<String, Object> params = new HashMap<>();
        params.put("testCaseId", id);
        params.put("minSimilarity", minSimilarity);
        params.put("maxResults", maxResults);
        
        return agentExecutionService.executeAgentForTestCase(
                "test-case-similarity", params, id, null, userName)
            .map(ResponseEntity::ok);
    }
    
    @PostMapping("/{id}/agents/priority")
    @Operation(summary = "Анализ приоритета тест-кейса")
    public Mono<ResponseEntity<AgentExecutionService.AgentExecutionResult>> analyzePriority(
            @PathVariable UUID id,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return agentExecutionService.executeAgentForTestCase(
                "test-case-prioritizer", Map.of("testCaseId", id), id, null, userName)
            .map(ResponseEntity::ok);
    }
    
    @PostMapping("/{id}/agents/tags")
    @Operation(summary = "Предложить умные теги")
    public Mono<ResponseEntity<AgentExecutionService.AgentExecutionResult>> suggestTags(
            @PathVariable UUID id,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return agentExecutionService.executeAgentForTestCase(
                "test-case-smart-tagger", Map.of("testCaseId", id), id, null, userName)
            .map(ResponseEntity::ok);
    }
    
    @PostMapping("/{id}/agents/dependencies")
    @Operation(summary = "Анализ зависимостей тест-кейса")
    public Mono<ResponseEntity<AgentExecutionService.AgentExecutionResult>> analyzeDependencies(
            @PathVariable UUID id,
            @RequestBody List<UUID> relatedTestCaseIds,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        Map<String, Object> params = new HashMap<>();
        params.put("testCaseId", id);
        params.put("relatedTestCaseIds", relatedTestCaseIds);
        
        return agentExecutionService.executeAgentForTestCase(
                "test-case-dependency-analyzer", params, id, null, userName)
            .map(ResponseEntity::ok);
    }
    
    @PostMapping("/projects/{projectId}/agents/duplicates")
    @Operation(summary = "Поиск дубликатов в проекте")
    public Mono<ResponseEntity<AgentExecutionService.AgentExecutionResult>> findDuplicates(
            @PathVariable UUID projectId,
            @RequestParam(defaultValue = "0.85") double threshold,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        Map<String, Object> params = new HashMap<>();
        params.put("projectId", projectId);
        params.put("threshold", threshold);
        
        return agentExecutionService.executeAgentForProject(
                "test-case-deduplicator", params, projectId, userName)
            .map(ResponseEntity::ok);
    }
    
    @GetMapping("/{id}/agents/history")
    @Operation(summary = "История запусков агентов для тест-кейса")
    public Flux<AgentExecutionHistory> getAgentHistory(@PathVariable UUID id) {
        return historyService.getTestCaseHistory(id);
    }
    
    // ==================== Pipeline Integration Endpoints ====================
    
    @PostMapping("/projects/{projectId}/pipelines/generate")
    @Operation(summary = "Запустить пайплайн генерации тест-кейсов")
    public Mono<ResponseEntity<PipelineExecution>> runGenerationPipeline(
            @PathVariable UUID projectId,
            @RequestBody PipelineGenerationRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        
        Map<String, Object> inputArgs = new HashMap<>();
        inputArgs.put("projectId", projectId);
        inputArgs.put("sourceId", request.sourceId());
        inputArgs.put("options", request.options());
        
        return pipelineExecutionService.startExecutionWithEvents(
                "test-case-generation-pipeline", userName, inputArgs)
            .map(ResponseEntity::ok);
    }
    
    @PostMapping("/projects/{projectId}/pipelines/enhanced-generate")
    @Operation(summary = "Запустить расширенный пайплайн с ревью")
    public Mono<ResponseEntity<PipelineExecution>> runEnhancedPipeline(
            @PathVariable UUID projectId,
            @RequestBody EnhancedPipelineRequest request,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        
        Map<String, Object> inputArgs = new HashMap<>();
        inputArgs.put("projectId", projectId);
        inputArgs.put("sourceId", request.sourceId());
        inputArgs.put("includeReview", request.includeReview());
        inputArgs.put("includeSimilarityCheck", request.includeSimilarityCheck());
        
        return pipelineExecutionService.startExecutionWithEvents(
                "enhanced-test-case-generation-pipeline", userName, inputArgs)
            .map(ResponseEntity::ok);
    }
    
    @GetMapping("/pipelines/executions/{executionId}")
    @Operation(summary = "Получить статус выполнения пайплайна")
    public Mono<ResponseEntity<PipelineExecution>> getPipelineExecution(
            @PathVariable UUID executionId) {
        return pipelineExecutionService.getExecution(executionId)
            .map(ResponseEntity::ok)
            .defaultIfEmpty(ResponseEntity.notFound().build());
    }
    
    @PostMapping("/pipelines/executions/{executionId}/cancel")
    @Operation(summary = "Отменить выполнение пайплайна")
    public Mono<ResponseEntity<PipelineExecution>> cancelPipelineExecution(
            @PathVariable UUID executionId) {
        return pipelineExecutionService.cancelExecution(executionId)
            .map(ResponseEntity::ok)
            .defaultIfEmpty(ResponseEntity.notFound().build());
    }
    
    @GetMapping("/projects/{projectId}/pipelines/executions")
    @Operation(summary = "Получить историю запусков пайплайнов проекта")
    public Flux<PipelineExecution> getProjectPipelineExecutions(
            @PathVariable UUID projectId,
            @RequestParam(defaultValue = "10") int limit) {
        return pipelineExecutionService.getExecutionsForProject(projectId, limit);
    }
    
    // ==================== Approval Endpoints ====================
    
    @GetMapping("/approvals/pending")
    @Operation(summary = "Получить ожидающие утверждения")
    public Flux<PendingApproval> getPendingApprovals(
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return approvalService.getPendingApprovals(userName);
    }
    
    @GetMapping("/projects/{projectId}/approvals/pending")
    @Operation(summary = "Получить ожидающие утверждения для проекта")
    public Flux<PendingApproval> getProjectPendingApprovals(@PathVariable UUID projectId) {
        return approvalService.getPendingApprovalsForProject(projectId);
    }
    
    @PostMapping("/approvals/{approvalId}/approve")
    @Operation(summary = "Утвердить запрос")
    public Mono<ResponseEntity<PendingApproval>> approveRequest(
            @PathVariable UUID approvalId,
            @RequestBody(required = false) String comments,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return approvalService.approve(approvalId, userName, comments)
            .map(ResponseEntity::ok);
    }
    
    @PostMapping("/approvals/{approvalId}/reject")
    @Operation(summary = "Отклонить запрос")
    public Mono<ResponseEntity<PendingApproval>> rejectRequest(
            @PathVariable UUID approvalId,
            @RequestBody String rejectionReason,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return approvalService.reject(approvalId, userName, rejectionReason)
            .map(ResponseEntity::ok);
    }
    
    @PostMapping("/approvals/bulk-approve")
    @Operation(summary = "Массовое утверждение")
    public Mono<ResponseEntity<Long>> bulkApprove(
            @RequestBody List<UUID> approvalIds,
            @RequestBody(required = false) String comments,
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return approvalService.bulkApprove(approvalIds, userName, comments)
            .map(ResponseEntity::ok);
    }
    
    // ==================== Notification Endpoints ====================
    
    @GetMapping("/notifications")
    @Operation(summary = "Получить уведомления пользователя")
    public Flux<com.example.ragollama.agent.orchestration.model.Notification> getNotifications(
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return notificationService.getUserNotifications(userName);
    }
    
    @GetMapping("/notifications/unread")
    @Operation(summary = "Получить непрочитанные уведомления")
    public Flux<com.example.ragollama.agent.orchestration.model.Notification> getUnreadNotifications(
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return notificationService.getUnreadNotifications(userName);
    }
    
    @GetMapping("/notifications/unread/count")
    @Operation(summary = "Подсчитать непрочитанные уведомления")
    public Mono<ResponseEntity<Long>> countUnreadNotifications(
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return notificationService.countUnreadNotifications(userName)
            .map(ResponseEntity::ok);
    }
    
    @PostMapping("/notifications/{notificationId}/read")
    @Operation(summary = "Пометить уведомление как прочитанное")
    public Mono<ResponseEntity<com.example.ragollama.agent.orchestration.model.Notification>> markNotificationAsRead(
            @PathVariable UUID notificationId) {
        return notificationService.markAsRead(notificationId)
            .map(ResponseEntity::ok)
            .defaultIfEmpty(ResponseEntity.notFound().build());
    }
    
    @PostMapping("/notifications/read-all")
    @Operation(summary = "Пометить все уведомления как прочитанные")
    public Mono<ResponseEntity<Long>> markAllNotificationsAsRead(
            @Parameter(hidden = true) @RequestHeader(value = "X-User-Name", defaultValue = "system") String userName) {
        return notificationService.markAllAsRead(userName)
            .map(ResponseEntity::ok);
    }
    
    // ==================== DTO Records ====================
    
    /**
     * Запрос на запуск пайплайна генерации.
     */
    public record PipelineGenerationRequest(
        UUID sourceId,
        PipelineOptions options
    ) {}
    
    /**
     * Опции пайплайна генерации.
     */
    public record PipelineOptions(
        boolean generateDrafts,
        boolean autoApprove,
        Integer targetCount
    ) {}
    
    /**
     * Запрос на запуск расширенного пайплайна.
     */
    public record EnhancedPipelineRequest(
        UUID sourceId,
        boolean includeReview,
        boolean includeSimilarityCheck,
        boolean includePriorityAnalysis
    ) {}
}
