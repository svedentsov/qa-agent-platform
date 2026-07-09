package com.svedentsov.qa.tms.application.service;

import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentPipelineExecutionService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.repository.KnowledgePageRepository;
import com.svedentsov.qa.knowledge.traceability.KnowledgeTraceabilityService;
import com.svedentsov.qa.tms.agent.TmsDraftAgent;
import com.svedentsov.qa.tms.api.dto.*;
import com.svedentsov.qa.tms.domain.testcase.entity.TestCase;
import com.svedentsov.qa.tms.domain.testcase.entity.TestCaseSource;
import com.svedentsov.qa.tms.domain.testcase.entity.TestCaseWorkflow;
import com.svedentsov.qa.tms.domain.testcase.model.TestCaseStatus;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.util.retry.Retry;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Сервис для управления workflow генерации тест-кейсов с Human-in-the-Loop.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TestCaseWorkflowService {

    private final TestCaseManagementService managementService;
    private final AgentPipelineExecutionService orchestratorService;
    private final KnowledgePageRepository knowledgePageRepository;
    private final KnowledgeTraceabilityService knowledgeTraceabilityService;

    private static final int MAX_RETRY_ATTEMPTS = 3;
    private static final Duration RETRY_DELAY = Duration.ofSeconds(2);

    // ==================== ЭТАП 1: Генерация черновика ====================

    public Mono<GeneratedTestCasesResponse> startDraftGeneration(UUID sourceId, GenerateDraftRequest request, String initiatedBy) {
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

                    // Получаем content с резервной загрузкой из Knowledge.
                    Mono<String> contentMono;
                    if (source.getContent() != null && !source.getContent().isBlank()) {
                        contentMono = Mono.just(source.getContent());
                    } else if (source.getKnowledgePageId() != null) {
                        // Резервный путь: загружаем content из Knowledge Page.
                        log.info("Content отсутствует в источнике {}, загружаем из Knowledge Page {}",
                                sourceId, source.getKnowledgePageId());
                        try {
                            UUID knowledgePageUuid = UUID.fromString(source.getKnowledgePageId());
                            contentMono = knowledgePageRepository.findById(knowledgePageUuid)
                                    .map(KnowledgePage::getContent)
                                    .switchIfEmpty(Mono.error(new WorkflowException(
                                            "Knowledge Page не найдена: " + source.getKnowledgePageId())));
                        } catch (IllegalArgumentException e) {
                            return Mono.error(new WorkflowException(
                                    "Неверный формат knowledgePageId: " + source.getKnowledgePageId()));
                        }
                    } else {
                        return Mono.error(new WorkflowException("Источник не содержит контента (content is null)"));
                    }

                    UUID projectId = source.getProjectId();
                    if (projectId == null) {
                        return Mono.error(new WorkflowException("Источник не привязан к проекту (projectId is null)"));
                    }

                    final UUID finalWorkflowId = workflowId;
                    final UUID finalProjectId = projectId;
                    return contentMono.flatMap(sourceContent -> {
                        // Создаем payload с параметрами генерации из запроса.
                        Map<String, Object> payload = new java.util.HashMap<>(Map.of(
                                TmsDraftAgent.SOURCE_CONTENT_KEY, sourceContent,
                                TmsDraftAgent.SOURCE_ID_KEY, sourceId.toString(),
                                TmsDraftAgent.PROJECT_ID_KEY, finalProjectId.toString()
                        ));
                        // Добавляем параметры генерации из запроса.
                        if (request.testTypes() != null && !request.testTypes().isEmpty()) {
                            payload.put(TmsDraftAgent.TEST_TYPES_KEY, request.testTypes());
                        }
                        if (request.count() != null && request.count() > 0) {
                            payload.put(TmsDraftAgent.COUNT_KEY, request.count());
                        }
                        if (request.priority() != null && !request.priority().isBlank()) {
                            payload.put(TmsDraftAgent.PRIORITY_KEY, request.priority());
                        }
                        if (request.additionalContext() != null && !request.additionalContext().isBlank()) {
                            payload.put("additionalContext", request.additionalContext());
                        }

                        AgentContext context = new AgentContext(payload);
                        context = context.withSessionId(finalWorkflowId);

                        return orchestratorService.runSingleAgent("test-draft", context)
                                .retryWhen(Retry.backoff(MAX_RETRY_ATTEMPTS, RETRY_DELAY)
                                        .filter(throwable -> !(throwable instanceof IllegalStateException
                                                || throwable instanceof WorkflowException))
                                        .doBeforeRetry(retrySignal ->
                                                log.warn("Повторная попытка генерации черновика (попытка {} из {})", retrySignal.totalRetries() + 1, MAX_RETRY_ATTEMPTS)))
                                .map(List::of)
                                .flatMap(results -> processDraftGenerationResult(results, finalWorkflowId, source, request, initiatedBy))
                                .onErrorResume(e -> {
                                    log.error("Ошибка генерации черновика после {} попыток: {}", MAX_RETRY_ATTEMPTS, e.getMessage(), e);
                                    return handleWorkflowError(finalWorkflowId, initiatedBy, "Ошибка генерации черновика: " + e.getMessage())
                                            .then(Mono.error(new WorkflowException("Ошибка генерации черновика: " + e.getMessage(), e)));
                                });
                    });
                });
    }

    private Mono<GeneratedTestCasesResponse> processDraftGenerationResult(
            List<AgentResult> results,
            UUID workflowId,
            TestCaseSource source,
            GenerateDraftRequest request,
            String initiatedBy) {

        if (results.isEmpty()) {
            return handleWorkflowError(workflowId, initiatedBy, "Агент не вернул результат")
                    .then(Mono.error(new WorkflowException("Агент не вернул результат")));
        }

        AgentResult result = results.get(0);

        if (result.status() == AgentResult.Status.FAILURE) {
            return handleWorkflowError(workflowId, initiatedBy, result.summary())
                    .then(Mono.error(new WorkflowException("Ошибка генерации: " + result.summary())));
        }

        @SuppressWarnings("unchecked")
        List<?> testCaseIds = null;

        // Сначала получаем "data" из details.
        Map<String, Object> dataMap = (Map<String, Object>) result.details().get("data");

        if (dataMap != null) {
            // Затем получаем "results" из data.
            Map<String, Object> resultsMap = (Map<String, Object>) dataMap.get("results");

            if (resultsMap != null && !resultsMap.isEmpty()) {
                // Берем результат первого skill (обычно test-case-draft).
                Object firstResult = resultsMap.values().iterator().next();
                if (firstResult instanceof Map) {
                    Map<String, Object> skillResult = (Map<String, Object>) firstResult;

                    // Вариант 1: testCaseIds напрямую в skillResult.
                    Object testCaseIdsObj = skillResult.get("testCaseIds");

                    // Вариант 2: testCaseIds в skillResult.data.
                    if (testCaseIdsObj == null) {
                        Map<String, Object> skillDataMap = (Map<String, Object>) skillResult.get("data");
                        if (skillDataMap != null) {
                            testCaseIdsObj = skillDataMap.get("testCaseIds");
                        }
                    }

                    // Вариант 3: testCaseIds в skillResult.skillResult.data (вложенная структура).
                    if (testCaseIdsObj == null) {
                        Object nestedSkillResult = skillResult.get("skillResult");
                        if (nestedSkillResult instanceof Map) {
                            Map<String, Object> nested = (Map<String, Object>) nestedSkillResult;
                            // Прямо в skillResult.
                            testCaseIdsObj = nested.get("testCaseIds");
                            // Или в skillResult.data.
                            if (testCaseIdsObj == null) {
                                Map<String, Object> nestedData = (Map<String, Object>) nested.get("data");
                                if (nestedData != null) {
                                    testCaseIdsObj = nestedData.get("testCaseIds");
                                }
                            }
                        }
                    }

                    if (testCaseIdsObj instanceof List) {
                        testCaseIds = (List<?>) testCaseIdsObj;
                    }
                }
            }
        }

        if (testCaseIds == null || testCaseIds.isEmpty()) {
            log.warn("Agent result details: {}", result.details());
            return handleWorkflowError(workflowId, initiatedBy, "Агент не создал тест-кейсы")
                    .then(Mono.error(new WorkflowException("Агент не создал тест-кейсы")));
        }

        // Завершаем workflow и возвращаем ответ с информацией о созданных тест-кейсах.
        String sourceId = (String) result.details().get("sourceId");
        String projectId = (String) result.details().get("projectId");
        Integer itemCount = (Integer) result.details().getOrDefault("itemCount", testCaseIds.size());
        List<UUID> generatedTestCaseIds = testCaseIds.stream()
                .map(Objects::toString)
                .map(UUID::fromString)
                .toList();

        return createKnowledgeTraceabilityLinks(source, generatedTestCaseIds)
                .then(managementService.completeWorkflow(workflowId))
                .then(Mono.just(new GeneratedTestCasesResponse(
                        sourceId != null ? UUID.fromString(sourceId) : null,
                        projectId != null ? UUID.fromString(projectId) : null,
                        "test-draft",
                        OffsetDateTime.now(),
                        OffsetDateTime.now(),
                        generatedTestCaseIds
                )))
                .doOnSuccess(response -> log.info("Создано {} тест-кейсов (черновиков) для source={}",
                        itemCount, sourceId));
    }

    private Mono<Void> createKnowledgeTraceabilityLinks(TestCaseSource source, List<UUID> testCaseIds) {
        if (source == null
                || source.getSourceType() != TestCaseSource.SourceType.KNOWLEDGE_PAGE
                || source.getKnowledgePageId() == null
                || source.getKnowledgePageId().isBlank()
                || testCaseIds == null
                || testCaseIds.isEmpty()) {
            return Mono.empty();
        }

        UUID knowledgePageId;
        try {
            knowledgePageId = UUID.fromString(source.getKnowledgePageId());
        } catch (IllegalArgumentException e) {
            return Mono.empty();
        }

        return knowledgePageRepository.findById(knowledgePageId)
                .flatMapMany(page -> Flux.fromIterable(testCaseIds)
                        .flatMap(testCaseId -> managementService.getTestCaseEntity(testCaseId)
                                .flatMap(testCase -> knowledgeTraceabilityService
                                        .linkTestCaseToKnowledgePage(page.getId(), testCase.getId())
                                        .then())
                                .onErrorResume(error -> {
                                    log.warn("Could not link test case {} with knowledge page: {}",
                                            testCaseId, error.getMessage());
                                    return Mono.empty();
                                })))
                .then()
                .onErrorResume(error -> {
                    log.warn("Could not create knowledge traceability for source {}: {}",
                            source.getId(), error.getMessage());
                    return Mono.empty();
                });
    }

    private Mono<TestCaseWorkflow> handleWorkflowError(UUID workflowId, String assignedTo, String errorMessage) {
        return managementService.pauseWorkflow(workflowId, assignedTo,
                        "{\"error\": \"" + errorMessage.replace("\"", "'") + "\"}")
                .doOnSuccess(w -> log.warn("Workflow {} остановлен из-за ошибки: {}", workflowId, errorMessage));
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

    // ==================== Автоматические переходы статусов ====================

    /**
     * Перевод тест-кейса в статус DETAILING при запуске детализации.
     */
    public Mono<TestCase> startDetailing(UUID testCaseId, String userName) {
        log.info("Перевод тест-кейса {} в статус DETAILING by {}", testCaseId, userName);

        return managementService.getTestCaseEntity(testCaseId)
                .filter(tc -> tc.getStatus() == TestCaseStatus.DRAFT)
                .flatMap(tc -> {
                    tc.setStatus(TestCaseStatus.DETAILING);
                    tc.setUpdatedBy(userName);
                    return managementService.saveTestCaseEntity(tc);
                })
                .switchIfEmpty(Mono.error(new WorkflowException(
                        "Тест-кейс не найден или не в статусе DRAFT")));
    }

    /**
     * Перевод в PENDING_APPROVAL после генерации/детализации.
     */
    public Mono<TestCase> submitForApproval(UUID testCaseId, UUID approvalId, String userName) {
        log.info("Перевод тест-кейса {} в статус PENDING_APPROVAL by {}", testCaseId, userName);

        return managementService.getTestCaseEntity(testCaseId)
                .filter(tc -> tc.getStatus() == TestCaseStatus.DETAILING
                        || tc.getStatus() == TestCaseStatus.EDITING)
                .flatMap(tc -> {
                    tc.setStatus(TestCaseStatus.PENDING_APPROVAL);
                    tc.setUpdatedBy(userName);
                    return managementService.saveTestCaseEntity(tc)
                            .doOnSuccess(saved -> log.info(
                                    "Тест-кейс {} переведён в PENDING_APPROVAL, approvalId={}",
                                    saved.getId(), approvalId));
                })
                .switchIfEmpty(Mono.error(new WorkflowException(
                        "Тест-кейс не найден или не в статусе DETAILING/EDITING")));
    }

    /**
     * Утверждение тест-кейса.
     */
    public Mono<TestCase> approve(UUID testCaseId, String approvedBy) {
        log.info("Утверждение тест-кейса {} by {}", testCaseId, approvedBy);

        return managementService.getTestCaseEntity(testCaseId)
                .filter(tc -> tc.getStatus() == TestCaseStatus.PENDING_APPROVAL)
                .flatMap(tc -> {
                    tc.setStatus(TestCaseStatus.APPROVED);
                    tc.setApprovedBy(approvedBy);
                    tc.setApprovedAt(java.time.OffsetDateTime.now());
                    tc.setUpdatedBy(approvedBy);
                    return managementService.saveTestCaseEntity(tc)
                            .doOnSuccess(saved -> log.info("Тест-кейс {} утверждён", saved.getId()));
                })
                .switchIfEmpty(Mono.error(new WorkflowException(
                        "Тест-кейс не найден или не в статусе PENDING_APPROVAL")));
    }

    /**
     * Активация утвержденного тест-кейса.
     */
    public Mono<TestCase> activate(UUID testCaseId, String userName) {
        log.info("Активация тест-кейса {} by {}", testCaseId, userName);

        return managementService.getTestCaseEntity(testCaseId)
                .filter(tc -> tc.getStatus() == TestCaseStatus.APPROVED)
                .flatMap(tc -> {
                    tc.setStatus(TestCaseStatus.ACTIVE);
                    tc.setUpdatedBy(userName);
                    return managementService.saveTestCaseEntity(tc)
                            .doOnSuccess(saved -> log.info("Тест-кейс {} активирован", saved.getId()));
                })
                .switchIfEmpty(Mono.error(new WorkflowException(
                        "Тест-кейс не найден или не в статусе APPROVED")));
    }

    /**
     * Отклонение с возвратом на редактирование.
     */
    public Mono<TestCase> reject(UUID testCaseId, String reason, String rejectedBy) {
        log.info("Отклонение тест-кейса {} by {}. Причина: {}", testCaseId, rejectedBy, reason);

        return managementService.getTestCaseEntity(testCaseId)
                .filter(tc -> tc.getStatus() == TestCaseStatus.PENDING_APPROVAL)
                .flatMap(tc -> {
                    tc.setStatus(TestCaseStatus.EDITING);
                    tc.setUpdatedBy(rejectedBy);
                    // Сохраняем причину отклонения в метаданных (если есть поле metadata).
                    return managementService.saveTestCaseEntity(tc)
                            .doOnSuccess(saved -> log.info("Тест-кейс {} отклонён и возвращён на редактирование",
                                    saved.getId()));
                })
                .switchIfEmpty(Mono.error(new WorkflowException(
                        "Тест-кейс не найден или не в статусе PENDING_APPROVAL")));
    }

    /**
     * Перевод тест-кейса в архив.
     */
    public Mono<TestCase> archive(UUID testCaseId, String userName) {
        log.info("Архивирование тест-кейса {} by {}", testCaseId, userName);

        return managementService.getTestCaseEntity(testCaseId)
                .filter(tc -> tc.getStatus() != TestCaseStatus.ARCHIVED)
                .flatMap(tc -> {
                    tc.setStatus(TestCaseStatus.ARCHIVED);
                    tc.setUpdatedBy(userName);
                    return managementService.saveTestCaseEntity(tc)
                            .doOnSuccess(saved -> log.info("Тест-кейс {} архивирован", saved.getId()));
                })
                .switchIfEmpty(Mono.error(new WorkflowException(
                        "Тест-кейс не найден или уже архивирован")));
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
