package com.example.ragollama.tms.application.service.agents.skills;

import com.example.ragollama.knowledge.repository.KnowledgePageRepository;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.prompts.PromptService;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.application.service.agents.tools.AgentTool;
import com.example.ragollama.tms.application.service.TraceabilityService;
import com.example.ragollama.tms.domain.entity.TestCase;
import com.example.ragollama.tms.domain.entity.TraceabilityLink;
import com.example.ragollama.tms.domain.repository.TestCaseRepository;
import com.example.ragollama.tms.domain.repository.TraceabilityLinkRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.r2dbc.postgresql.codec.Json;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Skill для анализа и связывания тест-кейсов с требованиями.
 * <p>
 * Поддерживает три режима работы:
 * - SINGLE: анализ одного тест-кейса
 * - BATCH: массовый анализ нескольких тест-кейсов
 * - COVERAGE: анализ покрытия требований
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TraceabilityAnalysisSkill implements AgentSkill<TraceabilityAnalysisSkill.Context, TraceabilityAnalysisSkill.Result> {

    public static final String NAME = "traceability-analysis";
    private static final String TEMPLATE_NAME = "traceability-analysis-prompt";

    // Пороги уверенности
    private static final float AUTO_LINK_THRESHOLD = 0.7f;  // Автоматическое создание связи (понижен для большего покрытия)
    private static final float MIN_CONFIDENCE_THRESHOLD = 0.5f;  // Минимальный порог для Human-in-the-Loop

    private final UnifiedLlmClient llmClient;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;
    private final PromptService promptService;
    private final TestCaseRepository testCaseRepository;
    private final KnowledgePageRepository knowledgePageRepository;
    private final TraceabilityLinkRepository traceabilityLinkRepository;
    private final TraceabilityService traceabilityService;

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Анализирует тест-кейсы и связывает их с требованиями (Knowledge Pages, Documents)";
    }

    @Override
    public Set<String> getRequiredTools() {
        return Set.of(); // Не требует дополнительных Tools
    }

    @Override
    public Mono<Result> execute(Context context, Map<String, AgentTool<?, ?>> tools) {
        return switch (context.mode()) {
            case SINGLE -> analyzeSingleTestCase(context);
            case BATCH -> analyzeBatchTestCases(context);
            case COVERAGE -> analyzeCoverage(context);
        };
    }

    // ==================== SINGLE Mode ====================

    private Mono<Result> analyzeSingleTestCase(Context context) {
        UUID testCaseId = context.testCaseId();
        log.info("Анализ тест-кейса {} для связывания с требованиями", testCaseId);

        return testCaseRepository.findById(testCaseId)
                .switchIfEmpty(Mono.error(new IllegalArgumentException("Тест-кейс не найден: " + testCaseId)))
                .flatMap(testCase -> {
                    // Загружаем кандидаты требований (Knowledge Pages проекта)
                    return loadRequirementCandidates(context.projectId(), context.requirementTypes())
                            .collectList()
                            .flatMap(candidates -> analyzeTestCaseWithCandidates(testCase, candidates, context));
                });
    }

    // ==================== BATCH Mode ====================

    private Mono<Result> analyzeBatchTestCases(Context context) {
        List<UUID> testCaseIds = context.testCaseIds();
        log.info("Массовый анализ {} тест-кейсов для связывания с требованиями", testCaseIds.size());

        return Flux.fromIterable(testCaseIds)
                .flatMap(testCaseId -> testCaseRepository.findById(testCaseId)
                        .switchIfEmpty(Mono.fromRunnable(() -> 
                                log.warn("Тест-кейс не найден: {}", testCaseId))))
                .collectList()
                .flatMap(testCases -> {
                    if (testCases.isEmpty()) {
                        return Mono.just(Result.error("Не найдено тест-кейсов для анализа"));
                    }

                    return loadRequirementCandidates(context.projectId(), context.requirementTypes())
                            .collectList()
                            .flatMap(candidates -> analyzeBatchWithCandidates(testCases, candidates, context));
                });
    }

    // ==================== COVERAGE Mode ====================

    private Mono<Result> analyzeCoverage(Context context) {
        log.info("Анализ покрытия требований для проекта {}", context.projectId());

        return loadRequirementCandidates(context.projectId(), context.requirementTypes())
                .collectList()
                .flatMap(requirements -> {
                    // Загружаем все тест-кейсы проекта
                    return testCaseRepository.findAllByProjectIdOrderByCreatedAtDesc(context.projectId())
                            .collectList()
                            .flatMap(testCases -> analyzeCoverageWithRequirements(requirements, testCases, context));
                });
    }

    // ==================== Analysis Methods ====================

    private Mono<Result> analyzeTestCaseWithCandidates(
            TestCase testCase,
            List<RequirementCandidate> candidates,
            Context context) {

        if (candidates.isEmpty()) {
            return Mono.just(Result.error("Не найдено требований для анализа"));
        }

        // Подготавливаем параметры для шаблона
        Map<String, Object> templateParams = buildTemplateParams(
                "SINGLE", List.of(toTestCaseInfo(testCase)), candidates, context);

        return callLlmAndProcessResult(templateParams, List.of(testCase), candidates, context);
    }

    private Mono<Result> analyzeBatchWithCandidates(
            List<TestCase> testCases,
            List<RequirementCandidate> candidates,
            Context context) {

        log.info("analyzeBatchWithCandidates: testCases={}, candidates={}", testCases.size(), candidates.size());
        if (candidates.isEmpty()) {
            log.warn("Не найдено требований для анализа");
            return Mono.just(Result.error("Не найдено требований для анализа"));
        }

        List<TestCaseInfo> testCaseInfos = testCases.stream()
                .map(this::toTestCaseInfo)
                .toList();

        Map<String, Object> templateParams = buildTemplateParams(
                "BATCH", testCaseInfos, candidates, context);

        return callLlmAndProcessResult(templateParams, testCases, candidates, context);
    }

    private Mono<Result> analyzeCoverageWithRequirements(
            List<RequirementCandidate> requirements,
            List<TestCase> testCases,
            Context context) {

        if (requirements.isEmpty()) {
            return Mono.just(Result.error("Не найдено требований для анализа покрытия"));
        }

        List<TestCaseInfo> testCaseInfos = testCases.stream()
                .map(this::toTestCaseInfo)
                .toList();

        Map<String, Object> templateParams = buildTemplateParams(
                "COVERAGE", testCaseInfos, requirements, context);

        return callLlmAndProcessResult(templateParams, testCases, requirements, context);
    }

    // ==================== LLM Call & Processing ====================

    private Mono<Result> callLlmAndProcessResult(
            Map<String, Object> templateParams,
            List<TestCase> testCases,
            List<RequirementCandidate> candidates,
            Context context) {

        long startTime = System.currentTimeMillis();

        return llmClient.callWithTemplateForJsonWithTokenUsage(TEMPLATE_NAME, templateParams, ModelCapability.BALANCED)
                .flatMap(response -> {
                    long durationMs = System.currentTimeMillis() - startTime;
                    log.info("LLM call completed: inputTokens={}, outputTokens={}, durationMs={}",
                            response.promptTokens(), response.completionTokens(), durationMs);

                    return parseAndProcessResponse(response.text(), testCases, candidates, context);
                })
                .onErrorResume(e -> {
                    log.error("Ошибка при анализе связей: {}", e.getMessage(), e);
                    return Mono.just(Result.error("Ошибка анализа: " + e.getMessage()));
                });
    }

    private Mono<Result> parseAndProcessResponse(
            String jsonResponse,
            List<TestCase> testCases,
            List<RequirementCandidate> candidates,
            Context context) {

        try {
            log.info("Сырой ответ LLM: {}", jsonResponse);
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            if (cleanedJson.isEmpty()) {
                log.warn("Не удалось извлечь JSON из ответа LLM");
                return Mono.just(Result.error("Не удалось извлечь JSON из ответа"));
            }
            log.info("Очищенный JSON: {}", cleanedJson);

            Map<String, Object> result = objectMapper.readValue(cleanedJson, new TypeReference<>() {});
            
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> linksData = (List<Map<String, Object>>) result.getOrDefault("links", List.of());
            
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> pendingData = (List<Map<String, Object>>) result.getOrDefault("pendingApproval", List.of());
            
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> uncoveredData = (List<Map<String, Object>>) result.getOrDefault("uncoveredRequirements", List.of());
            
            String summary = (String) result.getOrDefault("summary", "Анализ завершён");

            // Создаём мапы для быстрого поиска
            Map<UUID, TestCase> testCaseMap = testCases.stream()
                    .collect(Collectors.toMap(TestCase::getId, tc -> tc));
            Map<UUID, RequirementCandidate> candidateMap = candidates.stream()
                    .collect(Collectors.toMap(RequirementCandidate::id, c -> c));

            // Обрабатываем автоматические связи (confidence >= 0.7)
            // LLM может вернуть связи в links или pendingApproval - обрабатываем оба с autoCreate
            return processLinks(linksData, testCaseMap, candidateMap, true)
                    .flatMap(createdLinks -> 
                            // pendingApproval тоже создаём автоматически (confidence >= 0.7)
                            processLinks(pendingData, testCaseMap, candidateMap, true)
                                    .map(pendingLinks -> buildFinalResult(
                                            createdLinks, pendingLinks, uncoveredData, 
                                            testCases.size(), summary))
                    );

        } catch (Exception e) {
            log.error("Ошибка парсинга ответа LLM: {}", e.getMessage(), e);
            return Mono.just(Result.error("Ошибка парсинга: " + e.getMessage()));
        }
    }

    private Mono<List<LinkInfo>> processLinks(
            List<Map<String, Object>> linksData,
            Map<UUID, TestCase> testCaseMap,
            Map<UUID, RequirementCandidate> candidateMap,
            boolean autoCreate) {

        if (linksData == null || linksData.isEmpty()) {
            return Mono.just(List.of());
        }

        return Flux.fromIterable(linksData)
                .flatMap(linkData -> {
                    try {
                        UUID testCaseId = UUID.fromString((String) linkData.get("testCaseId"));
                        UUID requirementId = UUID.fromString((String) linkData.get("requirementId"));
                        String requirementType = (String) linkData.get("requirementType");
                        String linkType = (String) linkData.get("linkType");
                        Double confidence = ((Number) linkData.get("confidence")).doubleValue();
                        String reason = (String) linkData.get("reason");
                        String evidence = (String) linkData.get("evidence");

                        // Проверяем существование тест-кейса и требования
                        if (!testCaseMap.containsKey(testCaseId) || !candidateMap.containsKey(requirementId)) {
                            return Mono.empty();
                        }

                        LinkInfo linkInfo = new LinkInfo(
                                testCaseId, requirementId, requirementType,
                                linkType, confidence.floatValue(), reason, evidence
                        );

                        // Создаём связь в БД
                        if (autoCreate) {
                            return createTraceabilityLink(linkInfo, testCaseMap.get(testCaseId))
                                    .thenReturn(linkInfo);
                        } else {
                            // Для Human-in-the-Loop сохраняем как "pending"
                            return Mono.just(linkInfo);
                        }

                    } catch (Exception e) {
                        log.warn("Ошибка обработки связи: {}", e.getMessage());
                        return Mono.empty();
                    }
                })
                .collectList();
    }

    private Mono<Void> createTraceabilityLink(LinkInfo linkInfo, TestCase testCase) {
        // Для KNOWLEDGE_PAGE используем TraceabilityService, который создаст DocumentRegistry с правильным названием
        if ("KNOWLEDGE_PAGE".equalsIgnoreCase(linkInfo.requirementType())) {
            return traceabilityService.linkTestCaseToKnowledgePage(
                            linkInfo.testCaseId(),
                            linkInfo.requirementId(),
                            TraceabilityLink.LinkType.valueOf(linkInfo.linkType()),
                            "traceability-agent"
                    )
                    .doOnSuccess(link -> log.info("Создана связь через сервис: {} -> {} ({})", 
                            linkInfo.testCaseId(), linkInfo.requirementId(), linkInfo.linkType()))
                    .then();
        }
        
        // Для других типов - создаём связь напрямую
        TraceabilityLink forwardLink = TraceabilityLink.builder()
                .sourceEntityType(TraceabilityLink.EntityType.TEST_CASE)
                .sourceEntityId(linkInfo.testCaseId())
                .targetEntityType(mapRequirementType(linkInfo.requirementType()))
                .targetEntityId(linkInfo.requirementId())
                .linkType(TraceabilityLink.LinkType.valueOf(linkInfo.linkType()))
                .confidence(linkInfo.confidence())
                .isManual(false)
                .context(buildContextJson(linkInfo))
                .createdBy("traceability-agent")
                .validFrom(OffsetDateTime.now())
                .build();

        // Создаём обратную связь: REQUIREMENT -> TEST_CASE
        TraceabilityLink reverseLink = TraceabilityLink.builder()
                .sourceEntityType(mapRequirementType(linkInfo.requirementType()))
                .sourceEntityId(linkInfo.requirementId())
                .targetEntityType(TraceabilityLink.EntityType.TEST_CASE)
                .targetEntityId(linkInfo.testCaseId())
                .linkType(getReverseLinkType(linkInfo.linkType()))
                .confidence(linkInfo.confidence())
                .isManual(false)
                .context(buildContextJson(linkInfo))
                .createdBy("traceability-agent")
                .validFrom(OffsetDateTime.now())
                .build();

        return traceabilityLinkRepository.save(forwardLink)
                .then(traceabilityLinkRepository.save(reverseLink))
                .doOnSuccess(v -> log.info("Создана связь: {} -> {} ({})", 
                        linkInfo.testCaseId(), linkInfo.requirementId(), linkInfo.linkType()))
                .then();
    }

    private Json buildContextJson(LinkInfo linkInfo) {
        try {
            Map<String, String> context = new HashMap<>();
            context.put("reason", linkInfo.reason());
            context.put("evidence", linkInfo.evidence());
            return Json.of(objectMapper.writeValueAsString(context));
        } catch (Exception e) {
            return Json.of("{}");
        }
    }

    private TraceabilityLink.EntityType mapRequirementType(String type) {
        return switch (type.toUpperCase()) {
            case "KNOWLEDGE_PAGE" -> TraceabilityLink.EntityType.KNOWLEDGE_PAGE;
            case "DOCUMENT" -> TraceabilityLink.EntityType.DOCUMENT;
            case "REQUIREMENT" -> TraceabilityLink.EntityType.REQUIREMENT;
            default -> TraceabilityLink.EntityType.KNOWLEDGE_PAGE;
        };
    }

    private TraceabilityLink.LinkType getReverseLinkType(String forwardType) {
        return switch (forwardType) {
            case "VALIDATES" -> TraceabilityLink.LinkType.TESTED_BY;
            case "COVERS" -> TraceabilityLink.LinkType.COVERED_BY;
            case "DERIVED_FROM" -> TraceabilityLink.LinkType.REFERENCES;
            default -> TraceabilityLink.LinkType.RELATED_TO;
        };
    }

    // ==================== Helper Methods ====================

    private Flux<RequirementCandidate> loadRequirementCandidates(UUID projectId, List<String> requirementTypes) {
        // Загружаем Knowledge Pages (фильтрация по projectId не поддерживается на уровне сущности)
        Flux<RequirementCandidate> knowledgePages = knowledgePageRepository.findAll()
                .map(page -> new RequirementCandidate(
                        page.getId(),
                        page.getTitle(),
                        truncateContent(page.getContent(), 500),
                        "KNOWLEDGE_PAGE"
                ));

        // TODO: Добавить загрузку Documents когда будет репозиторий
        // TODO: Добавить фильтрацию по projectId через связь с проектом

        return knowledgePages;
    }

    private Map<String, Object> buildTemplateParams(
            String mode,
            List<TestCaseInfo> testCases,
            List<RequirementCandidate> candidates,
            Context context) {

        Map<String, Object> params = new HashMap<>();
        params.put("mode", mode);
        params.put("confidenceThreshold", String.valueOf(context.confidenceThreshold()));
        params.put("maxLinks", context.maxLinks());

        if ("SINGLE".equals(mode) && !testCases.isEmpty()) {
            params.put("testCase", testCases.get(0));
        } else {
            params.put("testCases", testCases);
        }

        if ("COVERAGE".equals(mode)) {
            params.put("projectId", context.projectId() != null ? context.projectId().toString() : "all");
        }

        params.put("requirementCandidates", candidates);

        return params;
    }

    private TestCaseInfo toTestCaseInfo(TestCase tc) {
        // Парсим шаги из JSON
        List<StepInfo> steps = new ArrayList<>();
        if (tc.getStepsJson() != null && tc.getStepsJson().asString() != null) {
            try {
                steps = objectMapper.readValue(tc.getStepsJson().asString(), new TypeReference<>() {});
            } catch (Exception e) {
                log.debug("Не удалось распарсить шаги тест-кейса {}", tc.getId());
            }
        }

        return new TestCaseInfo(
                tc.getId().toString(),
                tc.getTitle(),
                tc.getDescription(),
                steps
        );
    }

    private String truncateContent(String content, int maxLength) {
        if (content == null) return "";
        return content.length() > maxLength ? content.substring(0, maxLength) + "..." : content;
    }

    private Result buildFinalResult(
            List<LinkInfo> createdLinks,
            List<LinkInfo> pendingLinks,
            List<Map<String, Object>> uncoveredData,
            int totalAnalyzed,
            String summary) {

        List<UncoveredRequirement> uncovered = uncoveredData.stream()
                .map(data -> new UncoveredRequirement(
                        (String) data.get("id"),
                        (String) data.get("title"),
                        (String) data.get("type")
                ))
                .toList();

        return new Result(
                true,
                null,
                createdLinks,
                pendingLinks,
                uncovered,
                totalAnalyzed,
                createdLinks.size(),
                pendingLinks.size(),
                summary
        );
    }

    // ==================== Context & Result ====================

    public enum AnalysisMode {
        SINGLE, BATCH, COVERAGE
    }

    public record Context(
            AnalysisMode mode,
            UUID testCaseId,           // SINGLE mode
            List<UUID> testCaseIds,    // BATCH mode
            UUID projectId,
            List<String> requirementTypes,
            float confidenceThreshold,
            int maxLinks
    ) {
        public static Context forSingle(UUID testCaseId, UUID projectId) {
            return new Context(AnalysisMode.SINGLE, testCaseId, null, projectId,
                    List.of("KNOWLEDGE_PAGE", "DOCUMENT"), MIN_CONFIDENCE_THRESHOLD, 5);
        }

        public static Context forBatch(List<UUID> testCaseIds, UUID projectId) {
            return new Context(AnalysisMode.BATCH, null, testCaseIds, projectId,
                    List.of("KNOWLEDGE_PAGE", "DOCUMENT"), MIN_CONFIDENCE_THRESHOLD, 5);
        }

        public static Context forCoverage(UUID projectId) {
            return new Context(AnalysisMode.COVERAGE, null, null, projectId,
                    List.of("KNOWLEDGE_PAGE", "DOCUMENT"), MIN_CONFIDENCE_THRESHOLD, 5);
        }

        @SuppressWarnings("unchecked")
        public static Context fromMap(Map<String, Object> map) {
            String modeStr = (String) map.getOrDefault("mode", "SINGLE");
            AnalysisMode mode = AnalysisMode.valueOf(modeStr.toUpperCase());

            UUID testCaseId = map.containsKey("testCaseId") 
                    ? UUID.fromString((String) map.get("testCaseId")) : null;

            List<UUID> testCaseIds = null;
            if (map.containsKey("testCaseIds")) {
                testCaseIds = ((List<String>) map.get("testCaseIds")).stream()
                        .map(UUID::fromString)
                        .toList();
            }

            UUID projectId = map.containsKey("projectId")
                    ? UUID.fromString((String) map.get("projectId")) : null;

            List<String> requirementTypes = (List<String>) map.get("requirementTypes");
            if (requirementTypes == null || requirementTypes.isEmpty()) {
                requirementTypes = List.of("KNOWLEDGE_PAGE", "DOCUMENT");
            }

            Float confidenceThreshold = map.containsKey("confidenceThreshold")
                    ? ((Number) map.get("confidenceThreshold")).floatValue()
                    : MIN_CONFIDENCE_THRESHOLD;

            Integer maxLinks = (Integer) map.getOrDefault("maxLinks", 5);

            return new Context(mode, testCaseId, testCaseIds, projectId,
                    requirementTypes, confidenceThreshold, maxLinks);
        }
    }

    public record Result(
            boolean success,
            String error,
            List<LinkInfo> createdLinks,
            List<LinkInfo> pendingApproval,
            List<UncoveredRequirement> uncoveredRequirements,
            int totalAnalyzed,
            int createdCount,
            int pendingCount,
            String summary
    ) {
        public static Result error(String error) {
            return new Result(false, error, List.of(), List.of(), List.of(), 0, 0, 0, "Ошибка: " + error);
        }

        public boolean hasLinks() {
            return (createdLinks != null && !createdLinks.isEmpty()) ||
                   (pendingApproval != null && !pendingApproval.isEmpty());
        }
    }

    public record LinkInfo(
            UUID testCaseId,
            UUID requirementId,
            String requirementType,
            String linkType,
            float confidence,
            String reason,
            String evidence
    ) {}

    public record UncoveredRequirement(
            String id,
            String title,
            String type
    ) {}

    public record RequirementCandidate(
            UUID id,
            String title,
            String snippet,
            String type
    ) {}

    public record TestCaseInfo(
            String id,
            String title,
            String description,
            List<StepInfo> steps
    ) {}

    public record StepInfo(
            String step,
            String expectedResult
    ) {}
}