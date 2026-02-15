package com.example.ragollama.testcases.application.service;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentOrchestratorService;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.testcases.api.dto.ChecklistDraftResponse;
import com.example.ragollama.testcases.api.dto.GenerateDraftRequest;
import com.example.ragollama.testcases.api.dto.GenerateTestCasesRequest;
import com.example.ragollama.testcases.api.dto.TestCaseResponse;
import com.example.ragollama.testcases.api.dto.TestCaseStep;
import com.example.ragollama.testcases.domain.entity.ChecklistDraft;
import com.example.ragollama.testcases.domain.entity.TestCase;
import com.example.ragollama.testcases.domain.entity.TestCaseSource;
import com.example.ragollama.testcases.domain.entity.TestCaseWorkflow;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.util.retry.Retry;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Сервис для управления workflow генерации тест-кейсов с Human-in-the-Loop.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TestCaseWorkflowService {

    private final TestCaseManagementService managementService;
    private final AgentOrchestratorService orchestratorService;
    private final ObjectMapper objectMapper;

    private static final int MAX_RETRY_ATTEMPTS = 3;
    private static final Duration RETRY_DELAY = Duration.ofSeconds(2);

    // ==================== ЭТАП 1: Генерация Черновика ====================

    public Mono<ChecklistDraftResponse> startDraftGeneration(UUID sourceId, GenerateDraftRequest request, String initiatedBy) {
        log.info("Запуск генерации черновика для source={} by {}", sourceId, initiatedBy);

        return managementService.getSourceEntity(sourceId)
                .flatMap(source -> {
                    String contextData = "{\"sourceId\": \"" + sourceId + "\", \"projectId\": \"" + source.getProjectId() + "\", \"initiatedBy\": \"" + initiatedBy + "\"}";

                    TestCaseWorkflow workflow = TestCaseWorkflow.builder()
                            .workflowType(TestCaseWorkflow.WorkflowType.CHECKLIST_GENERATION)
                            .currentStage("GENERATING_DRAFT")
                            .stageStatus(TestCaseWorkflow.StageStatus.IN_PROGRESS)
                            .assignedTo(request.assignedTo())
                            .contextDataJson(Json.of(contextData))
                            .build();
                    return managementService.createWorkflow(workflow)
                            .map(w -> Map.entry(source, w));
                })
                .flatMap(entry -> {
                    TestCaseSource source = entry.getKey();
                    TestCaseWorkflow workflow = entry.getValue();
                    UUID workflowId = workflow.getId();

                    AgentContext context = new AgentContext(Map.of(
                            TestCaseDraftAgent.SOURCE_CONTENT_KEY, source.getContent(),
                            TestCaseDraftAgent.SOURCE_ID_KEY, sourceId.toString(),
                            TestCaseDraftAgent.PROJECT_ID_KEY, source.getProjectId().toString()
                    ));
                    context = context.withSessionId(workflowId);

                    return orchestratorService.invoke("test-case-draft-generator", context)
                            .retryWhen(Retry.backoff(MAX_RETRY_ATTEMPTS, RETRY_DELAY)
                                    .filter(throwable -> !(throwable instanceof IllegalStateException))
                                    .doBeforeRetry(retrySignal ->
                                            log.warn("Повторная попытка генерации черновика (попытка {} из {})",
                                                    retrySignal.totalRetries() + 1, MAX_RETRY_ATTEMPTS)))
                            .flatMap(results -> processDraftGenerationResult(results, workflowId, request, initiatedBy))
                            .onErrorResume(e -> {
                                log.error("Ошибка генерации черновика после {} попыток: {}", MAX_RETRY_ATTEMPTS, e.getMessage(), e);
                                return handleWorkflowError(workflowId, initiatedBy, "Ошибка генерации черновика: " + e.getMessage())
                                        .then(Mono.error(new WorkflowException("Ошибка генерации черновика: " + e.getMessage(), e)));
                            });
                });
    }

    private Mono<ChecklistDraftResponse> processDraftGenerationResult(
            List<AgentResult> results, UUID workflowId, GenerateDraftRequest request, String initiatedBy) {

        if (results.isEmpty()) {
            return handleWorkflowError(workflowId, initiatedBy, "Агент не вернул результат")
                    .then(Mono.error(new WorkflowException("Агент не вернул результат")));
        }

        AgentResult result = results.get(0);

        if (result.status() == AgentResult.Status.FAILURE) {
            return handleWorkflowError(workflowId, initiatedBy, result.summary())
                    .then(Mono.error(new WorkflowException("Ошибка генерации: " + result.summary())));
        }

        ChecklistDraft draft = (ChecklistDraft) result.details().get("draft");

        if (draft == null) {
            return handleWorkflowError(workflowId, initiatedBy, "Агент вернул пустой черновик")
                    .then(Mono.error(new WorkflowException("Агент вернул пустой черновик")));
        }

        return managementService.createDraft(draft)
                .flatMap(savedDraft -> {
                    UUID draftId = savedDraft.id(); // Исправлено с getId() на id()
                    return managementService.pauseWorkflow(workflowId,
                                    request.assignedTo() != null ? request.assignedTo() : initiatedBy,
                                    "{\"draftId\": \"" + draftId + "\"}")
                            .thenReturn(savedDraft);
                })
                .doOnSuccess(savedDraft -> log.info("Черновик {} создан, ожидает ревью", savedDraft.id())); // Исправлено с getId() на id()
    }

    private Mono<TestCaseWorkflow> handleWorkflowError(UUID workflowId, String assignedTo, String errorMessage) {
        return managementService.pauseWorkflow(workflowId, assignedTo,
                        "{\"error\": \"" + errorMessage.replace("\"", "'") + "\"}")
                .doOnSuccess(w -> log.warn("Workflow {} остановлен из-за ошибки: {}", workflowId, errorMessage));
    }

    // ==================== ЭТАП 2: Детализация в Тест-кейсы ====================

    public Mono<List<TestCaseResponse>> startTestCaseGeneration(UUID draftId, GenerateTestCasesRequest request, String initiatedBy) {
        log.info("Запуск детализации тест-кейсов для draft={} by {}", draftId, initiatedBy);

        return managementService.getDraftEntity(draftId)
                .flatMap(draft -> {
                    if (draft.getStatus() != ChecklistDraft.DraftStatus.APPROVED) {
                        return Mono.error(new IllegalStateException("Черновик должен быть одобрен перед детализацией"));
                    }
                    return managementService.getSourceEntity(draft.getSourceId())
                            .map(source -> Map.entry(draft, source));
                })
                .flatMap(entry -> {
                    ChecklistDraft draft = entry.getKey();
                    TestCaseSource source = entry.getValue();

                    String contextData = "{\"draftId\": \"" + draftId + "\", \"sourceId\": \"" + draft.getSourceId() + "\", \"projectId\": \"" + draft.getProjectId() + "\"}";

                    TestCaseWorkflow workflow = TestCaseWorkflow.builder()
                            .draftId(draftId)
                            .workflowType(TestCaseWorkflow.WorkflowType.DETAILING)
                            .currentStage("GENERATING_TEST_CASES")
                            .stageStatus(TestCaseWorkflow.StageStatus.IN_PROGRESS)
                            .assignedTo(request.assignedTo())
                            .contextDataJson(Json.of(contextData))
                            .build();

                    return managementService.createWorkflow(workflow)
                            .map(w -> Map.entry(Map.entry(draft, source), w));
                })
                .flatMap(entry -> {
                    ChecklistDraft draft = entry.getKey().getKey();
                    TestCaseSource source = entry.getKey().getValue();
                    TestCaseWorkflow workflow = entry.getValue();
                    UUID workflowId = workflow.getId();

                    List<Map<String, Object>> draftItems = List.of();

                    Json draftItemsJson = draft.getDraftItemsJson();
                    if (draftItemsJson != null) {
                        String jsonString = draftItemsJson.asString();
                        if (jsonString != null && !jsonString.isEmpty()) {
                            try {
                                List<ChecklistDraft.DraftItem> items = objectMapper.readValue(jsonString, new TypeReference<List<ChecklistDraft.DraftItem>>() {});
                                draftItems = items.stream()
                                        .map(item -> objectMapper.convertValue(item, new TypeReference<Map<String, Object>>() {}))
                                        .collect(Collectors.toList());
                            } catch (Exception e) {
                                log.error("Ошибка десериализации draftItems: {}", e.getMessage());
                            }
                        }
                    }

                    AgentContext context = AgentContext.builder()
                            .sessionId(workflowId)
                            .payload(Map.of(
                                    TestCaseDetailAgent.DRAFT_ITEMS_KEY, draftItems,
                                    TestCaseDetailAgent.SOURCE_CONTENT_KEY, source.getContent(),
                                    TestCaseDetailAgent.PROJECT_ID_KEY, draft.getProjectId().toString(),
                                    TestCaseDetailAgent.SOURCE_ID_KEY, draft.getSourceId().toString(),
                                    TestCaseDetailAgent.DRAFT_ID_KEY, draftId.toString()
                            ))
                            .build();

                    return orchestratorService.invoke("test-case-detail-generator", context)
                            .flatMap(results -> processTestCaseGenerationResult(results, workflowId, draftId, request, initiatedBy));
                });
    }

    private Mono<List<TestCaseResponse>> processTestCaseGenerationResult(
            List<AgentResult> results, UUID workflowId, UUID draftId,
            GenerateTestCasesRequest request, String initiatedBy) {

        if (results.isEmpty()) {
            return handleWorkflowError(workflowId, initiatedBy, "Агент не вернул результат")
                    .then(Mono.error(new RuntimeException("Агент не вернул результат")));
        }

        AgentResult result = results.get(0);
        if (result.status() == AgentResult.Status.FAILURE) {
            return handleWorkflowError(workflowId, initiatedBy, result.summary())
                    .then(Mono.error(new RuntimeException("Ошибка детализации: " + result.summary())));
        }

        @SuppressWarnings("unchecked")
        List<TestCase> testCases = (List<TestCase>) result.data().get("testCases");

        return Flux.fromIterable(testCases)
                .flatMap(tc -> {
                    // Десериализация JSON полей
                    List<TestCaseStep> steps = List.of();
                    Map<String, Object> testData = Map.of();
                    List<String> tags = List.of();
                    try {
                        if (tc.getStepsJson() != null && tc.getStepsJson().asString() != null) {
                            steps = objectMapper.readValue(tc.getStepsJson().asString(), new TypeReference<List<TestCaseStep>>() {});
                        }
                        if (tc.getTestDataJson() != null && tc.getTestDataJson().asString() != null) {
                            testData = objectMapper.readValue(tc.getTestDataJson().asString(), new TypeReference<Map<String, Object>>() {});
                        }
                        if (tc.getTagsJson() != null && tc.getTagsJson().asString() != null) {
                            tags = objectMapper.readValue(tc.getTagsJson().asString(), new TypeReference<List<String>>() {});
                        }
                    } catch (Exception e) {
                        log.error("Ошибка десериализации JSON полей тест-кейса: {}", e.getMessage());
                    }

                    var createRequest = new com.example.ragollama.testcases.api.dto.CreateTestCaseRequest(
                            tc.getProjectId(),
                            tc.getSourceId(),
                            tc.getChecklistDraftId(),
                            tc.getTitle(),
                            tc.getDescription(),
                            tc.getType(),
                            tc.getPriority(),
                            tc.getStatus(),
                            tc.getPreconditions(),
                            steps,
                            tc.getExpectedResult(),
                            testData,
                            tags
                    );
                    return managementService.createTestCase(createRequest, "test-case-detail-agent")
                            .onErrorResume(e -> {
                                log.error("Ошибка сохранения тест-кейса '{}': {}", tc.getTitle(), e.getMessage());
                                return Mono.empty();
                            });
                })
                .collectList()
                .flatMap(savedTestCases -> {
                    return managementService.pauseWorkflow(workflowId,
                                    request.assignedTo() != null ? request.assignedTo() : initiatedBy,
                                    "{\"testCaseCount\": " + savedTestCases.size() + "}")
                            .thenReturn(savedTestCases);
                })
                .doOnSuccess(savedTestCases -> log.info("Создано {} тест-кейсов из черновика {}, ожидают ревью",
                        savedTestCases.size(), draftId));
    }

    // ==================== Возобновление Workflow ====================

    public Mono<Void> resumeWorkflow(UUID workflowId, String resumedBy) {
        log.info("Возобновление workflow {} by {}", workflowId, resumedBy);

        return managementService.getWorkflow(workflowId)
                .flatMap(workflow -> {
                    if (workflow.getStageStatus() != TestCaseWorkflow.StageStatus.PAUSED_WAITING_HUMAN) {
                        return Mono.error(new IllegalStateException("Workflow не находится в состоянии паузы"));
                    }
                    return managementService.completeWorkflow(workflowId);
                })
                .then();
    }

    // ==================== Статистика ====================

    public Mono<Map<String, Object>> getWorkflowStats(String userName) {
        return managementService.countPendingReviews(userName)
                .map(count -> Map.of(
                        "pendingReviews", count,
                        "assignedTo", userName
                ));
    }
}
