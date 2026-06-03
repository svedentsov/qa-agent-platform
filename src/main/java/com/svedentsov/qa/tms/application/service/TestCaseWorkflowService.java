package com.svedentsov.qa.tms.application.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentOrchestratorService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.repository.KnowledgePageRepository;
import com.svedentsov.qa.knowledge.service.KnowledgeTestModelSourceService;
import com.svedentsov.qa.knowledge.traceability.KnowledgeTraceabilityService;
import com.svedentsov.qa.tms.agent.TmsDetailAgent;
import com.svedentsov.qa.tms.agent.TmsDraftAgent;
import com.svedentsov.qa.tms.api.dto.*;
import com.svedentsov.qa.tms.domain.integration.entity.DocumentRegistry;
import com.svedentsov.qa.tms.domain.requirement.entity.Requirement;
import com.svedentsov.qa.tms.domain.requirement.repository.RequirementRepository;
import com.svedentsov.qa.tms.domain.testcase.entity.ChecklistDraft;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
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
    private final KnowledgePageRepository knowledgePageRepository;
    private final RequirementRepository requirementRepository;
    private final TraceabilityService traceabilityService;
    private final KnowledgeTraceabilityService knowledgeTraceabilityService;
    private final KnowledgeTestModelSourceService testModelSourceService;
    private final ObjectMapper objectMapper;

    private static final int MAX_RETRY_ATTEMPTS = 3;
    private static final Duration RETRY_DELAY = Duration.ofSeconds(2);
    private static final int MAX_DOCUMENTS_PER_REQUIREMENT = 3;
    private static final int MAX_TEXT_LENGTH = 600;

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

                    // Получаем content с fallback на загрузку из Knowledge
                    Mono<String> contentMono;
                    if (source.getContent() != null && !source.getContent().isBlank()) {
                        contentMono = Mono.just(source.getContent());
                    } else if (source.getKnowledgePageId() != null) {
                        // Fallback: загружаем content из Knowledge Page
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
                        // Создаём payload с параметрами генерации из запроса
                        Map<String, Object> payload = new java.util.HashMap<>(Map.of(
                                TmsDraftAgent.SOURCE_CONTENT_KEY, sourceContent,
                                TmsDraftAgent.SOURCE_ID_KEY, sourceId.toString(),
                                TmsDraftAgent.PROJECT_ID_KEY, finalProjectId.toString()
                        ));
                        // Добавляем параметры генерации из запроса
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

                        return orchestratorService.invokeSingle("test-draft", context)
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

    private Mono<ChecklistDraftResponse> processDraftGenerationResult(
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

        // Сначала получаем "data" из details
        Map<String, Object> dataMap = (Map<String, Object>) result.details().get("data");

        if (dataMap != null) {
            // Затем получаем "results" из data
            Map<String, Object> resultsMap = (Map<String, Object>) dataMap.get("results");

            if (resultsMap != null && !resultsMap.isEmpty()) {
                // Берём результат первого skill (обычно test-case-draft)
                Object firstResult = resultsMap.values().iterator().next();
                if (firstResult instanceof Map) {
                    Map<String, Object> skillResult = (Map<String, Object>) firstResult;

                    // Вариант 1: testCaseIds напрямую в skillResult
                    Object testCaseIdsObj = skillResult.get("testCaseIds");

                    // Вариант 2: testCaseIds в skillResult.data
                    if (testCaseIdsObj == null) {
                        Map<String, Object> skillDataMap = (Map<String, Object>) skillResult.get("data");
                        if (skillDataMap != null) {
                            testCaseIdsObj = skillDataMap.get("testCaseIds");
                        }
                    }

                    // Вариант 3: testCaseIds в skillResult.skillResult.data (вложенная структура)
                    if (testCaseIdsObj == null) {
                        Object nestedSkillResult = skillResult.get("skillResult");
                        if (nestedSkillResult instanceof Map) {
                            Map<String, Object> nested = (Map<String, Object>) nestedSkillResult;
                            // Прямо в skillResult
                            testCaseIdsObj = nested.get("testCaseIds");
                            // Или в skillResult.data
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

        // Завершаем workflow и возвращаем ответ с информацией о созданных тест-кейсах
        String sourceId = (String) result.details().get("sourceId");
        String projectId = (String) result.details().get("projectId");
        Integer itemCount = (Integer) result.details().getOrDefault("itemCount", testCaseIds.size());
        List<UUID> generatedTestCaseIds = testCaseIds.stream()
                .map(Objects::toString)
                .map(UUID::fromString)
                .toList();

        return createKnowledgeTraceabilityLinks(source, generatedTestCaseIds)
                .then(managementService.completeWorkflow(workflowId))
                .then(Mono.just(new ChecklistDraftResponse(
                        null, // draftId больше нет - тест-кейсы созданы напрямую
                        sourceId != null ? UUID.fromString(sourceId) : null,
                        projectId != null ? UUID.fromString(projectId) : null,
                        null, // status - null т.к. это не черновик
                        null, // draftItems больше нет
                        "test-draft",
                        false,
                        null,
                        null,
                        null,
                        null,
                        null,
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

        return testModelSourceService.resolveTraceabilityPagesForPage(knowledgePageId)
                .flatMapMany(pages -> {
                    if (pages.isEmpty()) {
                        return Flux.empty();
                    }
                    return Flux.fromIterable(testCaseIds)
                            .flatMap(testCaseId -> managementService.getTestCaseEntity(testCaseId)
                                    .flatMap(testCase -> {
                                        KnowledgePage targetPage = selectBestTraceabilityPage(testCase, pages);
                                        if (targetPage == null || targetPage.getId() == null) {
                                            return Mono.empty();
                                        }
                                        return knowledgeTraceabilityService
                                                .linkTestCaseToKnowledgePage(targetPage.getId(), testCase.getId())
                                                .then();
                                    })
                                    .onErrorResume(error -> {
                                        log.warn("Не удалось связать тест-кейс {} с knowledge-фрагментом: {}",
                                                testCaseId, error.getMessage());
                                        return Mono.empty();
                                    }));
                })
                .then()
                .onErrorResume(error -> {
                    log.warn("Не удалось создать knowledge traceability для source {}: {}",
                            source.getId(), error.getMessage());
                    return Mono.empty();
                });
    }

    private KnowledgePage selectBestTraceabilityPage(TestCase testCase, List<KnowledgePage> pages) {
        if (pages == null || pages.isEmpty()) {
            return null;
        }
        if (pages.size() == 1) {
            return pages.get(0);
        }

        String testText = String.join(" ",
                safe(testCase.getTitle()),
                safe(testCase.getDescription()),
                safe(testCase.getExpectedResult()));

        KnowledgePage bestPage = null;
        int bestScore = 0;
        for (KnowledgePage page : pages) {
            int score = overlapScore(testText, safe(page.getTitle()) + " " + safe(page.getContent())) * 10
                    + classificationAffinityScore(testCase, page);
            if (score > bestScore) {
                bestScore = score;
                bestPage = page;
            }
        }

        if (bestPage != null && bestScore > 0) {
            return bestPage;
        }

        int fallbackIndex = Math.floorMod(Objects.hash(testCase.getId(), testCase.getTitle()), pages.size());
        return pages.get(fallbackIndex);
    }

    private int classificationAffinityScore(TestCase testCase, KnowledgePage page) {
        String requirementType = normalizeClassifierValue(page.getRequirementType());
        String testType = testCase.getType() == null ? "" : testCase.getType().name();
        String testPriority = testCase.getPriority() == null ? "" : testCase.getPriority().name();

        int score = 0;
        if ("SECURITY".equals(requirementType) && "SECURITY".equals(testType)) {
            score += 18;
        } else if ("PERFORMANCE".equals(requirementType) && "PERFORMANCE".equals(testType)) {
            score += 18;
        } else if ("USABILITY".equals(requirementType) && ("USABILITY".equals(testType) || "UI".equals(testType))) {
            score += 14;
        } else if ("AVAILABILITY".equals(requirementType) && ("E2E".equals(testType) || "SMOKE".equals(testType))) {
            score += 10;
        } else if ("BUSINESS_RULE".equals(requirementType) && Set.of("POSITIVE", "NEGATIVE", "EDGE_CASE").contains(testType)) {
            score += 10;
        } else if ("CONSTRAINT".equals(requirementType) && Set.of("NEGATIVE", "EDGE_CASE").contains(testType)) {
            score += 10;
        } else if ("FUNCTIONAL".equals(requirementType) && Set.of("POSITIVE", "API", "UI", "E2E", "INTEGRATION").contains(testType)) {
            score += 7;
        }

        String requirementPriority = normalizeClassifierValue(page.getRequirementPriority());
        if ("CRITICAL".equals(requirementPriority) && "CRITICAL".equals(testPriority)) {
            score += 4;
        } else if ("HIGH".equals(requirementPriority) && ("HIGH".equals(testPriority) || "CRITICAL".equals(testPriority))) {
            score += 3;
        }

        return score;
    }

    private int overlapScore(String left, String right) {
        Set<String> leftTokens = tokens(left);
        if (leftTokens.isEmpty()) {
            return 0;
        }
        Set<String> rightTokens = tokens(right);
        int score = 0;
        for (String token : leftTokens) {
            if (rightTokens.contains(token)) {
                score++;
            }
        }
        return score;
    }

    private Set<String> tokens(String value) {
        if (value == null || value.isBlank()) {
            return Set.of();
        }
        return java.util.Arrays.stream(value.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{Nd}]+"))
                .map(String::trim)
                .filter(token -> token.length() > 2)
                .collect(Collectors.toSet());
    }

    private String safe(String value) {
        return value == null ? "" : value;
    }

    private String normalizeClassifierValue(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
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
                                List<ChecklistDraft.DraftItem> items = objectMapper.readValue(jsonString, new TypeReference<List<ChecklistDraft.DraftItem>>() {
                                });
                                draftItems = items.stream()
                                        .map(item -> objectMapper.convertValue(item, new TypeReference<Map<String, Object>>() {
                                        }))
                                        .collect(Collectors.toList());
                            } catch (Exception e) {
                                log.error("Ошибка десериализации draftItems: {}", e.getMessage());
                            }
                        }
                    }
                    final List<Map<String, Object>> finalDraftItems = draftItems;

                    return buildDetailingSourceContent(source)
                            .flatMap(detailingSourceContent -> {
                                AgentContext context = AgentContext.builder()
                                        .sessionId(workflowId)
                                        .payload(Map.of(
                                                TmsDetailAgent.DRAFT_ITEMS_KEY, finalDraftItems,
                                                TmsDetailAgent.SOURCE_CONTENT_KEY, detailingSourceContent,
                                                TmsDetailAgent.PROJECT_ID_KEY, draft.getProjectId().toString(),
                                                TmsDetailAgent.SOURCE_ID_KEY, draft.getSourceId().toString(),
                                                TmsDetailAgent.DRAFT_ID_KEY, draftId.toString()
                                        ))
                                        .build();

                                return orchestratorService.invokeSingle("test-detail", context)
                                        .map(List::of)
                                        .flatMap(results -> processTestCaseGenerationResult(results, workflowId, draftId, request, initiatedBy));
                            });
                });
    }

    private Mono<String> buildDetailingSourceContent(TestCaseSource source) {
        String baseContent = source.getContent() != null ? source.getContent() : "";
        return loadRelatedRequirements(source)
                .flatMap(requirements -> {
                    if (requirements.isEmpty()) {
                        return Mono.just(baseContent);
                    }
                    return Flux.fromIterable(requirements)
                            .flatMap(requirement -> traceabilityService.getRequirementLinksWithDocuments(requirement.getId())
                                    .map(TraceabilityService.TraceabilityLinkWithDocument::document)
                                    .filter(Objects::nonNull)
                                    .collectList()
                                    .map(documents -> new RequirementContext(requirement, deduplicateDocuments(documents))))
                            .collectList()
                            .map(related -> appendRelatedContext(baseContent, related));
                })
                .onErrorResume(e -> {
                    log.warn("Не удалось обогатить контент детализации для source {}: {}", source.getId(), e.getMessage());
                    return Mono.just(baseContent);
                });
    }

    private Mono<List<Requirement>> loadRelatedRequirements(TestCaseSource source) {
        Requirement.SourceType requirementSourceType = mapToRequirementSourceType(source.getSourceType());
        if (requirementSourceType == null) {
            return Mono.just(List.of());
        }

        Mono<List<Requirement>> bySourceId = requirementRepository
                .findBySourceIdAndSourceType(source.getId(), requirementSourceType.name())
                .collectList();

        if (source.getSourceType() != TestCaseSource.SourceType.KNOWLEDGE_PAGE
                || source.getKnowledgePageId() == null
                || source.getKnowledgePageId().isBlank()) {
            return bySourceId;
        }

        UUID knowledgePageId;
        try {
            knowledgePageId = UUID.fromString(source.getKnowledgePageId());
        } catch (IllegalArgumentException e) {
            return bySourceId;
        }

        Mono<List<Requirement>> byKnowledgePage = requirementRepository
                .findBySourceIdAndSourceType(knowledgePageId, Requirement.SourceType.KNOWLEDGE_BASE.name())
                .collectList();

        return Mono.zip(bySourceId, byKnowledgePage)
                .map(tuple -> {
                    Map<UUID, Requirement> merged = new LinkedHashMap<>();
                    tuple.getT1().forEach(requirement -> merged.put(requirement.getId(), requirement));
                    tuple.getT2().forEach(requirement -> merged.put(requirement.getId(), requirement));
                    return List.copyOf(merged.values());
                });
    }

    private Requirement.SourceType mapToRequirementSourceType(TestCaseSource.SourceType sourceType) {
        if (sourceType == null) {
            return null;
        }
        return switch (sourceType) {
            case MANUAL -> Requirement.SourceType.MANUAL;
            case FILE -> Requirement.SourceType.FILE;
            case KNOWLEDGE_PAGE -> Requirement.SourceType.KNOWLEDGE_BASE;
        };
    }

    private List<DocumentRegistry> deduplicateDocuments(List<DocumentRegistry> documents) {
        if (documents == null || documents.isEmpty()) {
            return List.of();
        }
        Map<UUID, DocumentRegistry> unique = new LinkedHashMap<>();
        documents.forEach(document -> unique.put(document.getId(), document));
        return List.copyOf(unique.values());
    }

    private String appendRelatedContext(String baseContent, List<RequirementContext> relatedRequirements) {
        if (relatedRequirements == null || relatedRequirements.isEmpty()) {
            return baseContent;
        }

        StringBuilder enriched = new StringBuilder();
        if (baseContent != null && !baseContent.isBlank()) {
            enriched.append(baseContent.trim()).append("\n\n");
        }
        enriched.append("=== Related Requirements and Documents ===\n");

        int index = 1;
        for (RequirementContext context : relatedRequirements) {
            Requirement requirement = context.requirement();
            enriched.append(index++).append(". Requirement: ")
                    .append(normalize(requirement.getTitle()))
                    .append('\n');
            if (requirement.getDescription() != null && !requirement.getDescription().isBlank()) {
                enriched.append("Description: ")
                        .append(limit(normalize(requirement.getDescription()), MAX_TEXT_LENGTH))
                        .append('\n');
            }
            enriched.append("Type: ").append(requirement.getType())
                    .append("; Priority: ").append(requirement.getPriority())
                    .append("; Status: ").append(requirement.getStatus())
                    .append('\n');

            List<DocumentRegistry> documents = context.documents();
            if (documents == null || documents.isEmpty()) {
                enriched.append("Linked documents: none\n\n");
                continue;
            }

            enriched.append("Linked documents:\n");
            int documentsCount = 0;
            for (DocumentRegistry document : documents) {
                if (documentsCount++ >= MAX_DOCUMENTS_PER_REQUIREMENT) {
                    break;
                }
                enriched.append("- ")
                        .append(normalize(document.getTitle()))
                        .append(" [")
                        .append(document.getSourceSystem())
                        .append(']');
                if (document.getSourceUrl() != null && !document.getSourceUrl().isBlank()) {
                    enriched.append(" ").append(document.getSourceUrl());
                }
                enriched.append('\n');
                if (document.getContent() != null && !document.getContent().isBlank()) {
                    enriched.append("  Context: ")
                            .append(limit(normalize(document.getContent()), MAX_TEXT_LENGTH))
                            .append('\n');
                }
            }
            enriched.append('\n');
        }

        return enriched.toString().trim();
    }

    private String normalize(String value) {
        if (value == null || value.isBlank()) {
            return "";
        }
        return value.replace('\n', ' ').replace('\r', ' ').trim();
    }

    private String limit(String value, int maxLength) {
        if (value == null) {
            return "";
        }
        if (value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength) + "...";
    }

    private record RequirementContext(Requirement requirement, List<DocumentRegistry> documents) {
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

        // Теперь агент возвращает testCaseIds вместо полных объектов TestCase
        @SuppressWarnings("unchecked")
        List<String> testCaseIds = (List<String>) result.details().get("testCaseIds");

        if (testCaseIds == null || testCaseIds.isEmpty()) {
            return handleWorkflowError(workflowId, initiatedBy, "Агент не вернул ID тест-кейсов")
                    .then(Mono.error(new RuntimeException("Агент не вернул ID тест-кейсов")));
        }

        // Загружаем созданные тест-кейсы из БД по их ID
        return Flux.fromIterable(testCaseIds)
                .flatMap(testCaseId -> managementService.getTestCaseEntity(UUID.fromString(testCaseId))
                        .flatMap(tc -> {
                            // Десериализация JSON полей
                            List<TestCaseStep> steps = List.of();
                            Map<String, Object> testData = Map.of();
                            try {
                                if (tc.getStepsJson() != null && tc.getStepsJson().asString() != null) {
                                    steps = objectMapper.readValue(tc.getStepsJson().asString(), new TypeReference<List<TestCaseStep>>() {
                                    });
                                }
                                if (tc.getTestDataJson() != null && tc.getTestDataJson().asString() != null) {
                                    testData = objectMapper.readValue(tc.getTestDataJson().asString(), new TypeReference<Map<String, Object>>() {
                                    });
                                }
                            } catch (Exception e) {
                                log.error("Ошибка десериализации JSON полей тест-кейса {}: {}", testCaseId, e.getMessage());
                            }

                            var createRequest = new CreateTestCaseRequest(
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
                                    testData
                            );
                            return managementService.createTestCase(createRequest, "test-case-detail-agent")
                                    .onErrorResume(e -> {
                                        log.error("Ошибка сохранения тест-кейса '{}': {}", tc.getTitle(), e.getMessage());
                                        return Mono.empty();
                                    });
                        })
                        .onErrorResume(e -> {
                            log.error("Ошибка загрузки тест-кейса {}: {}", testCaseId, e.getMessage());
                            return Mono.empty();
                        })
                )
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
                    // Сохраняем причину отклонения в метаданных (если есть поле metadata)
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
