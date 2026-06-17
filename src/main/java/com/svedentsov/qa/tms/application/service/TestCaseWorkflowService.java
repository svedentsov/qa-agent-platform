package com.svedentsov.qa.tms.application.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentOrchestratorService;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.knowledge.domain.KnowledgePage;
import com.svedentsov.qa.knowledge.repository.KnowledgePageRepository;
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
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * РЎРµСЂРІРёСЃ РґР»СЏ СѓРїСЂР°РІР»РµРЅРёСЏ workflow РіРµРЅРµСЂР°С†РёРё С‚РµСЃС‚-РєРµР№СЃРѕРІ СЃ Human-in-the-Loop.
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
    private final ObjectMapper objectMapper;

    private static final int MAX_RETRY_ATTEMPTS = 3;
    private static final Duration RETRY_DELAY = Duration.ofSeconds(2);
    private static final int MAX_DOCUMENTS_PER_REQUIREMENT = 3;
    private static final int MAX_TEXT_LENGTH = 600;

    // ==================== Р­РўРђРџ 1: Р“РµРЅРµСЂР°С†РёСЏ Р§РµСЂРЅРѕРІРёРєР° ====================

    public Mono<ChecklistDraftResponse> startDraftGeneration(UUID sourceId, GenerateDraftRequest request, String initiatedBy) {
        log.info("Р—Р°РїСѓСЃРє РіРµРЅРµСЂР°С†РёРё С‡РµСЂРЅРѕРІРёРєР° РґР»СЏ source={} by {}", sourceId, initiatedBy);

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

                    // РџРѕР»СѓС‡Р°РµРј content СЃ fallback РЅР° Р·Р°РіСЂСѓР·РєСѓ РёР· Knowledge
                    Mono<String> contentMono;
                    if (source.getContent() != null && !source.getContent().isBlank()) {
                        contentMono = Mono.just(source.getContent());
                    } else if (source.getKnowledgePageId() != null) {
                        // Fallback: Р·Р°РіСЂСѓР¶Р°РµРј content РёР· Knowledge Page
                        log.info("Content РѕС‚СЃСѓС‚СЃС‚РІСѓРµС‚ РІ РёСЃС‚РѕС‡РЅРёРєРµ {}, Р·Р°РіСЂСѓР¶Р°РµРј РёР· Knowledge Page {}",
                                sourceId, source.getKnowledgePageId());
                        try {
                            UUID knowledgePageUuid = UUID.fromString(source.getKnowledgePageId());
                            contentMono = knowledgePageRepository.findById(knowledgePageUuid)
                                    .map(KnowledgePage::getContent)
                                    .switchIfEmpty(Mono.error(new WorkflowException(
                                            "Knowledge Page РЅРµ РЅР°Р№РґРµРЅР°: " + source.getKnowledgePageId())));
                        } catch (IllegalArgumentException e) {
                            return Mono.error(new WorkflowException(
                                    "РќРµРІРµСЂРЅС‹Р№ С„РѕСЂРјР°С‚ knowledgePageId: " + source.getKnowledgePageId()));
                        }
                    } else {
                        return Mono.error(new WorkflowException("РСЃС‚РѕС‡РЅРёРє РЅРµ СЃРѕРґРµСЂР¶РёС‚ РєРѕРЅС‚РµРЅС‚Р° (content is null)"));
                    }

                    UUID projectId = source.getProjectId();
                    if (projectId == null) {
                        return Mono.error(new WorkflowException("РСЃС‚РѕС‡РЅРёРє РЅРµ РїСЂРёРІСЏР·Р°РЅ Рє РїСЂРѕРµРєС‚Сѓ (projectId is null)"));
                    }

                    final UUID finalWorkflowId = workflowId;
                    final UUID finalProjectId = projectId;
                    return contentMono.flatMap(sourceContent -> {
                        // РЎРѕР·РґР°С‘Рј payload СЃ РїР°СЂР°РјРµС‚СЂР°РјРё РіРµРЅРµСЂР°С†РёРё РёР· Р·Р°РїСЂРѕСЃР°
                        Map<String, Object> payload = new java.util.HashMap<>(Map.of(
                                TmsDraftAgent.SOURCE_CONTENT_KEY, sourceContent,
                                TmsDraftAgent.SOURCE_ID_KEY, sourceId.toString(),
                                TmsDraftAgent.PROJECT_ID_KEY, finalProjectId.toString()
                        ));
                        // Р”РѕР±Р°РІР»СЏРµРј РїР°СЂР°РјРµС‚СЂС‹ РіРµРЅРµСЂР°С†РёРё РёР· Р·Р°РїСЂРѕСЃР°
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
                                                log.warn("РџРѕРІС‚РѕСЂРЅР°СЏ РїРѕРїС‹С‚РєР° РіРµРЅРµСЂР°С†РёРё С‡РµСЂРЅРѕРІРёРєР° (РїРѕРїС‹С‚РєР° {} РёР· {})", retrySignal.totalRetries() + 1, MAX_RETRY_ATTEMPTS)))
                                .map(List::of)
                                .flatMap(results -> processDraftGenerationResult(results, finalWorkflowId, source, request, initiatedBy))
                                .onErrorResume(e -> {
                                    log.error("РћС€РёР±РєР° РіРµРЅРµСЂР°С†РёРё С‡РµСЂРЅРѕРІРёРєР° РїРѕСЃР»Рµ {} РїРѕРїС‹С‚РѕРє: {}", MAX_RETRY_ATTEMPTS, e.getMessage(), e);
                                    return handleWorkflowError(finalWorkflowId, initiatedBy, "РћС€РёР±РєР° РіРµРЅРµСЂР°С†РёРё С‡РµСЂРЅРѕРІРёРєР°: " + e.getMessage())
                                            .then(Mono.error(new WorkflowException("РћС€РёР±РєР° РіРµРЅРµСЂР°С†РёРё С‡РµСЂРЅРѕРІРёРєР°: " + e.getMessage(), e)));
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
            return handleWorkflowError(workflowId, initiatedBy, "РђРіРµРЅС‚ РЅРµ РІРµСЂРЅСѓР» СЂРµР·СѓР»СЊС‚Р°С‚")
                    .then(Mono.error(new WorkflowException("РђРіРµРЅС‚ РЅРµ РІРµСЂРЅСѓР» СЂРµР·СѓР»СЊС‚Р°С‚")));
        }

        AgentResult result = results.get(0);

        if (result.status() == AgentResult.Status.FAILURE) {
            return handleWorkflowError(workflowId, initiatedBy, result.summary())
                    .then(Mono.error(new WorkflowException("РћС€РёР±РєР° РіРµРЅРµСЂР°С†РёРё: " + result.summary())));
        }

        @SuppressWarnings("unchecked")
        List<?> testCaseIds = null;

        // РЎРЅР°С‡Р°Р»Р° РїРѕР»СѓС‡Р°РµРј "data" РёР· details
        Map<String, Object> dataMap = (Map<String, Object>) result.details().get("data");

        if (dataMap != null) {
            // Р—Р°С‚РµРј РїРѕР»СѓС‡Р°РµРј "results" РёР· data
            Map<String, Object> resultsMap = (Map<String, Object>) dataMap.get("results");

            if (resultsMap != null && !resultsMap.isEmpty()) {
                // Р‘РµСЂС‘Рј СЂРµР·СѓР»СЊС‚Р°С‚ РїРµСЂРІРѕРіРѕ skill (РѕР±С‹С‡РЅРѕ test-case-draft)
                Object firstResult = resultsMap.values().iterator().next();
                if (firstResult instanceof Map) {
                    Map<String, Object> skillResult = (Map<String, Object>) firstResult;

                    // Р’Р°СЂРёР°РЅС‚ 1: testCaseIds РЅР°РїСЂСЏРјСѓСЋ РІ skillResult
                    Object testCaseIdsObj = skillResult.get("testCaseIds");

                    // Р’Р°СЂРёР°РЅС‚ 2: testCaseIds РІ skillResult.data
                    if (testCaseIdsObj == null) {
                        Map<String, Object> skillDataMap = (Map<String, Object>) skillResult.get("data");
                        if (skillDataMap != null) {
                            testCaseIdsObj = skillDataMap.get("testCaseIds");
                        }
                    }

                    // Р’Р°СЂРёР°РЅС‚ 3: testCaseIds РІ skillResult.skillResult.data (РІР»РѕР¶РµРЅРЅР°СЏ СЃС‚СЂСѓРєС‚СѓСЂР°)
                    if (testCaseIdsObj == null) {
                        Object nestedSkillResult = skillResult.get("skillResult");
                        if (nestedSkillResult instanceof Map) {
                            Map<String, Object> nested = (Map<String, Object>) nestedSkillResult;
                            // РџСЂСЏРјРѕ РІ skillResult
                            testCaseIdsObj = nested.get("testCaseIds");
                            // РР»Рё РІ skillResult.data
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
            return handleWorkflowError(workflowId, initiatedBy, "РђРіРµРЅС‚ РЅРµ СЃРѕР·РґР°Р» С‚РµСЃС‚-РєРµР№СЃС‹")
                    .then(Mono.error(new WorkflowException("РђРіРµРЅС‚ РЅРµ СЃРѕР·РґР°Р» С‚РµСЃС‚-РєРµР№СЃС‹")));
        }

        // Р—Р°РІРµСЂС€Р°РµРј workflow Рё РІРѕР·РІСЂР°С‰Р°РµРј РѕС‚РІРµС‚ СЃ РёРЅС„РѕСЂРјР°С†РёРµР№ Рѕ СЃРѕР·РґР°РЅРЅС‹С… С‚РµСЃС‚-РєРµР№СЃР°С…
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
                        null, // draftId Р±РѕР»СЊС€Рµ РЅРµС‚ - С‚РµСЃС‚-РєРµР№СЃС‹ СЃРѕР·РґР°РЅС‹ РЅР°РїСЂСЏРјСѓСЋ
                        sourceId != null ? UUID.fromString(sourceId) : null,
                        projectId != null ? UUID.fromString(projectId) : null,
                        null, // status - null С‚.Рє. СЌС‚Рѕ РЅРµ С‡РµСЂРЅРѕРІРёРє
                        null, // draftItems Р±РѕР»СЊС€Рµ РЅРµС‚
                        "test-draft",
                        false,
                        null,
                        null,
                        null,
                        null,
                        null,
                        generatedTestCaseIds
                )))
                .doOnSuccess(response -> log.info("РЎРѕР·РґР°РЅРѕ {} С‚РµСЃС‚-РєРµР№СЃРѕРІ (С‡РµСЂРЅРѕРІРёРєРѕРІ) РґР»СЏ source={}",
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
                .doOnSuccess(w -> log.warn("Workflow {} РѕСЃС‚Р°РЅРѕРІР»РµРЅ РёР·-Р·Р° РѕС€РёР±РєРё: {}", workflowId, errorMessage));
    }

    // ==================== Р­РўРђРџ 2: Р”РµС‚Р°Р»РёР·Р°С†РёСЏ РІ РўРµСЃС‚-РєРµР№СЃС‹ ====================

    public Mono<List<TestCaseResponse>> startTestCaseGeneration(UUID draftId, GenerateTestCasesRequest request, String initiatedBy) {
        log.info("Р—Р°РїСѓСЃРє РґРµС‚Р°Р»РёР·Р°С†РёРё С‚РµСЃС‚-РєРµР№СЃРѕРІ РґР»СЏ draft={} by {}", draftId, initiatedBy);

        return managementService.getDraftEntity(draftId)
                .flatMap(draft -> {
                    if (draft.getStatus() != ChecklistDraft.DraftStatus.APPROVED) {
                        return Mono.error(new IllegalStateException("Р§РµСЂРЅРѕРІРёРє РґРѕР»Р¶РµРЅ Р±С‹С‚СЊ РѕРґРѕР±СЂРµРЅ РїРµСЂРµРґ РґРµС‚Р°Р»РёР·Р°С†РёРµР№"));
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
                                log.error("РћС€РёР±РєР° РґРµСЃРµСЂРёР°Р»РёР·Р°С†РёРё draftItems: {}", e.getMessage());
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
                    log.warn("РќРµ СѓРґР°Р»РѕСЃСЊ РѕР±РѕРіР°С‚РёС‚СЊ РєРѕРЅС‚РµРЅС‚ РґРµС‚Р°Р»РёР·Р°С†РёРё РґР»СЏ source {}: {}", source.getId(), e.getMessage());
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
            return handleWorkflowError(workflowId, initiatedBy, "РђРіРµРЅС‚ РЅРµ РІРµСЂРЅСѓР» СЂРµР·СѓР»СЊС‚Р°С‚")
                    .then(Mono.error(new RuntimeException("РђРіРµРЅС‚ РЅРµ РІРµСЂРЅСѓР» СЂРµР·СѓР»СЊС‚Р°С‚")));
        }

        AgentResult result = results.get(0);
        if (result.status() == AgentResult.Status.FAILURE) {
            return handleWorkflowError(workflowId, initiatedBy, result.summary())
                    .then(Mono.error(new RuntimeException("РћС€РёР±РєР° РґРµС‚Р°Р»РёР·Р°С†РёРё: " + result.summary())));
        }

        // РўРµРїРµСЂСЊ Р°РіРµРЅС‚ РІРѕР·РІСЂР°С‰Р°РµС‚ testCaseIds РІРјРµСЃС‚Рѕ РїРѕР»РЅС‹С… РѕР±СЉРµРєС‚РѕРІ TestCase
        @SuppressWarnings("unchecked")
        List<String> testCaseIds = (List<String>) result.details().get("testCaseIds");

        if (testCaseIds == null || testCaseIds.isEmpty()) {
            return handleWorkflowError(workflowId, initiatedBy, "РђРіРµРЅС‚ РЅРµ РІРµСЂРЅСѓР» ID С‚РµСЃС‚-РєРµР№СЃРѕРІ")
                    .then(Mono.error(new RuntimeException("РђРіРµРЅС‚ РЅРµ РІРµСЂРЅСѓР» ID С‚РµСЃС‚-РєРµР№СЃРѕРІ")));
        }

        // Р—Р°РіСЂСѓР¶Р°РµРј СЃРѕР·РґР°РЅРЅС‹Рµ С‚РµСЃС‚-РєРµР№СЃС‹ РёР· Р‘Р” РїРѕ РёС… ID
        return Flux.fromIterable(testCaseIds)
                .flatMap(testCaseId -> managementService.getTestCaseEntity(UUID.fromString(testCaseId))
                        .flatMap(tc -> {
                            // Р”РµСЃРµСЂРёР°Р»РёР·Р°С†РёСЏ JSON РїРѕР»РµР№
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
                                log.error("РћС€РёР±РєР° РґРµСЃРµСЂРёР°Р»РёР·Р°С†РёРё JSON РїРѕР»РµР№ С‚РµСЃС‚-РєРµР№СЃР° {}: {}", testCaseId, e.getMessage());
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
                                        log.error("РћС€РёР±РєР° СЃРѕС…СЂР°РЅРµРЅРёСЏ С‚РµСЃС‚-РєРµР№СЃР° '{}': {}", tc.getTitle(), e.getMessage());
                                        return Mono.empty();
                                    });
                        })
                        .onErrorResume(e -> {
                            log.error("РћС€РёР±РєР° Р·Р°РіСЂСѓР·РєРё С‚РµСЃС‚-РєРµР№СЃР° {}: {}", testCaseId, e.getMessage());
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
                .doOnSuccess(savedTestCases -> log.info("РЎРѕР·РґР°РЅРѕ {} С‚РµСЃС‚-РєРµР№СЃРѕРІ РёР· С‡РµСЂРЅРѕРІРёРєР° {}, РѕР¶РёРґР°СЋС‚ СЂРµРІСЊСЋ",
                        savedTestCases.size(), draftId));
    }

    // ==================== Р’РѕР·РѕР±РЅРѕРІР»РµРЅРёРµ Workflow ====================

    public Mono<Void> resumeWorkflow(UUID workflowId, String resumedBy) {
        log.info("Р’РѕР·РѕР±РЅРѕРІР»РµРЅРёРµ workflow {} by {}", workflowId, resumedBy);

        return managementService.getWorkflow(workflowId)
                .flatMap(workflow -> {
                    if (workflow.getStageStatus() != TestCaseWorkflow.StageStatus.PAUSED_WAITING_HUMAN) {
                        return Mono.error(new IllegalStateException("Workflow РЅРµ РЅР°С…РѕРґРёС‚СЃСЏ РІ СЃРѕСЃС‚РѕСЏРЅРёРё РїР°СѓР·С‹"));
                    }
                    return managementService.completeWorkflow(workflowId);
                })
                .then();
    }

    // ==================== РђРІС‚РѕРјР°С‚РёС‡РµСЃРєРёРµ РїРµСЂРµС…РѕРґС‹ СЃС‚Р°С‚СѓСЃРѕРІ ====================

    /**
     * РџРµСЂРµРІРѕРґ С‚РµСЃС‚-РєРµР№СЃР° РІ СЃС‚Р°С‚СѓСЃ DETAILING РїСЂРё Р·Р°РїСѓСЃРєРµ РґРµС‚Р°Р»РёР·Р°С†РёРё.
     */
    public Mono<TestCase> startDetailing(UUID testCaseId, String userName) {
        log.info("РџРµСЂРµРІРѕРґ С‚РµСЃС‚-РєРµР№СЃР° {} РІ СЃС‚Р°С‚СѓСЃ DETAILING by {}", testCaseId, userName);

        return managementService.getTestCaseEntity(testCaseId)
                .filter(tc -> tc.getStatus() == TestCaseStatus.DRAFT)
                .flatMap(tc -> {
                    tc.setStatus(TestCaseStatus.DETAILING);
                    tc.setUpdatedBy(userName);
                    return managementService.saveTestCaseEntity(tc);
                })
                .switchIfEmpty(Mono.error(new WorkflowException(
                        "РўРµСЃС‚-РєРµР№СЃ РЅРµ РЅР°Р№РґРµРЅ РёР»Рё РЅРµ РІ СЃС‚Р°С‚СѓСЃРµ DRAFT")));
    }

    /**
     * РџРµСЂРµРІРѕРґ РІ PENDING_APPROVAL РїРѕСЃР»Рµ РіРµРЅРµСЂР°С†РёРё/РґРµС‚Р°Р»РёР·Р°С†РёРё.
     */
    public Mono<TestCase> submitForApproval(UUID testCaseId, UUID approvalId, String userName) {
        log.info("РџРµСЂРµРІРѕРґ С‚РµСЃС‚-РєРµР№СЃР° {} РІ СЃС‚Р°С‚СѓСЃ PENDING_APPROVAL by {}", testCaseId, userName);

        return managementService.getTestCaseEntity(testCaseId)
                .filter(tc -> tc.getStatus() == TestCaseStatus.DETAILING
                        || tc.getStatus() == TestCaseStatus.EDITING)
                .flatMap(tc -> {
                    tc.setStatus(TestCaseStatus.PENDING_APPROVAL);
                    tc.setUpdatedBy(userName);
                    return managementService.saveTestCaseEntity(tc)
                            .doOnSuccess(saved -> log.info(
                                    "РўРµСЃС‚-РєРµР№СЃ {} РїРµСЂРµРІРµРґС‘РЅ РІ PENDING_APPROVAL, approvalId={}",
                                    saved.getId(), approvalId));
                })
                .switchIfEmpty(Mono.error(new WorkflowException(
                        "РўРµСЃС‚-РєРµР№СЃ РЅРµ РЅР°Р№РґРµРЅ РёР»Рё РЅРµ РІ СЃС‚Р°С‚СѓСЃРµ DETAILING/EDITING")));
    }

    /**
     * РЈС‚РІРµСЂР¶РґРµРЅРёРµ С‚РµСЃС‚-РєРµР№СЃР°.
     */
    public Mono<TestCase> approve(UUID testCaseId, String approvedBy) {
        log.info("РЈС‚РІРµСЂР¶РґРµРЅРёРµ С‚РµСЃС‚-РєРµР№СЃР° {} by {}", testCaseId, approvedBy);

        return managementService.getTestCaseEntity(testCaseId)
                .filter(tc -> tc.getStatus() == TestCaseStatus.PENDING_APPROVAL)
                .flatMap(tc -> {
                    tc.setStatus(TestCaseStatus.APPROVED);
                    tc.setApprovedBy(approvedBy);
                    tc.setApprovedAt(java.time.OffsetDateTime.now());
                    tc.setUpdatedBy(approvedBy);
                    return managementService.saveTestCaseEntity(tc)
                            .doOnSuccess(saved -> log.info("РўРµСЃС‚-РєРµР№СЃ {} СѓС‚РІРµСЂР¶РґС‘РЅ", saved.getId()));
                })
                .switchIfEmpty(Mono.error(new WorkflowException(
                        "РўРµСЃС‚-РєРµР№СЃ РЅРµ РЅР°Р№РґРµРЅ РёР»Рё РЅРµ РІ СЃС‚Р°С‚СѓСЃРµ PENDING_APPROVAL")));
    }

    /**
     * РђРєС‚РёРІР°С†РёСЏ СѓС‚РІРµСЂР¶РґРµРЅРЅРѕРіРѕ С‚РµСЃС‚-РєРµР№СЃР°.
     */
    public Mono<TestCase> activate(UUID testCaseId, String userName) {
        log.info("РђРєС‚РёРІР°С†РёСЏ С‚РµСЃС‚-РєРµР№СЃР° {} by {}", testCaseId, userName);

        return managementService.getTestCaseEntity(testCaseId)
                .filter(tc -> tc.getStatus() == TestCaseStatus.APPROVED)
                .flatMap(tc -> {
                    tc.setStatus(TestCaseStatus.ACTIVE);
                    tc.setUpdatedBy(userName);
                    return managementService.saveTestCaseEntity(tc)
                            .doOnSuccess(saved -> log.info("РўРµСЃС‚-РєРµР№СЃ {} Р°РєС‚РёРІРёСЂРѕРІР°РЅ", saved.getId()));
                })
                .switchIfEmpty(Mono.error(new WorkflowException(
                        "РўРµСЃС‚-РєРµР№СЃ РЅРµ РЅР°Р№РґРµРЅ РёР»Рё РЅРµ РІ СЃС‚Р°С‚СѓСЃРµ APPROVED")));
    }

    /**
     * РћС‚РєР»РѕРЅРµРЅРёРµ СЃ РІРѕР·РІСЂР°С‚РѕРј РЅР° СЂРµРґР°РєС‚РёСЂРѕРІР°РЅРёРµ.
     */
    public Mono<TestCase> reject(UUID testCaseId, String reason, String rejectedBy) {
        log.info("РћС‚РєР»РѕРЅРµРЅРёРµ С‚РµСЃС‚-РєРµР№СЃР° {} by {}. РџСЂРёС‡РёРЅР°: {}", testCaseId, rejectedBy, reason);

        return managementService.getTestCaseEntity(testCaseId)
                .filter(tc -> tc.getStatus() == TestCaseStatus.PENDING_APPROVAL)
                .flatMap(tc -> {
                    tc.setStatus(TestCaseStatus.EDITING);
                    tc.setUpdatedBy(rejectedBy);
                    // РЎРѕС…СЂР°РЅСЏРµРј РїСЂРёС‡РёРЅСѓ РѕС‚РєР»РѕРЅРµРЅРёСЏ РІ РјРµС‚Р°РґР°РЅРЅС‹С… (РµСЃР»Рё РµСЃС‚СЊ РїРѕР»Рµ metadata)
                    return managementService.saveTestCaseEntity(tc)
                            .doOnSuccess(saved -> log.info("РўРµСЃС‚-РєРµР№СЃ {} РѕС‚РєР»РѕРЅС‘РЅ Рё РІРѕР·РІСЂР°С‰С‘РЅ РЅР° СЂРµРґР°РєС‚РёСЂРѕРІР°РЅРёРµ",
                                    saved.getId()));
                })
                .switchIfEmpty(Mono.error(new WorkflowException(
                        "РўРµСЃС‚-РєРµР№СЃ РЅРµ РЅР°Р№РґРµРЅ РёР»Рё РЅРµ РІ СЃС‚Р°С‚СѓСЃРµ PENDING_APPROVAL")));
    }

    /**
     * РџРµСЂРµРІРѕРґ С‚РµСЃС‚-РєРµР№СЃР° РІ Р°СЂС…РёРІ.
     */
    public Mono<TestCase> archive(UUID testCaseId, String userName) {
        log.info("РђСЂС…РёРІРёСЂРѕРІР°РЅРёРµ С‚РµСЃС‚-РєРµР№СЃР° {} by {}", testCaseId, userName);

        return managementService.getTestCaseEntity(testCaseId)
                .filter(tc -> tc.getStatus() != TestCaseStatus.ARCHIVED)
                .flatMap(tc -> {
                    tc.setStatus(TestCaseStatus.ARCHIVED);
                    tc.setUpdatedBy(userName);
                    return managementService.saveTestCaseEntity(tc)
                            .doOnSuccess(saved -> log.info("РўРµСЃС‚-РєРµР№СЃ {} Р°СЂС…РёРІРёСЂРѕРІР°РЅ", saved.getId()));
                })
                .switchIfEmpty(Mono.error(new WorkflowException(
                        "РўРµСЃС‚-РєРµР№СЃ РЅРµ РЅР°Р№РґРµРЅ РёР»Рё СѓР¶Рµ Р°СЂС…РёРІРёСЂРѕРІР°РЅ")));
    }

    // ==================== РЎС‚Р°С‚РёСЃС‚РёРєР° ====================

    public Mono<Map<String, Object>> getWorkflowStats(String userName) {
        return managementService.countPendingReviews(userName)
                .map(count -> Map.of(
                        "pendingReviews", count,
                        "assignedTo", userName
                ));
    }
}
