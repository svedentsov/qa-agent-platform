package com.svedentsov.qa.tms.agent.skills;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.shared.llm.UnifiedLlmClient;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import com.svedentsov.qa.tms.agent.tools.AgentTool;
import com.svedentsov.qa.tms.api.dto.TestCaseStep;
import com.svedentsov.qa.tms.domain.requirement.entity.Requirement;
import com.svedentsov.qa.tms.domain.requirement.entity.RequirementTestCaseLink;
import com.svedentsov.qa.tms.domain.requirement.repository.RequirementRepository;
import com.svedentsov.qa.tms.domain.requirement.repository.RequirementTestCaseLinkRepository;
import com.svedentsov.qa.tms.domain.requirement.service.RequirementMatchingTaskService;
import com.svedentsov.qa.tms.domain.testcase.entity.TestCase;
import com.svedentsov.qa.tms.domain.testcase.model.TestCaseStatus;
import com.svedentsov.qa.tms.domain.testcase.repository.TestCaseRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.*;

/**
 * Skill для сопоставления требований с тест-кейсами.
 * <p>
 * Использует LLM для анализа семантической близости требований и тест-кейсов,
 * создавая связи с указанием типа покрытия и уверенности.
 */
@Slf4j
@Component
public class RequirementMatchingSkill extends AbstractSkill<RequirementMatchingSkill.Context> {

    public static final String NAME = "requirement-matching";
    private static final String TEMPLATE_NAME = "requirement-matching-prompt";

    private static final float AUTO_LINK_THRESHOLD = 0.7f;

    private final RequirementRepository requirementRepository;
    private final TestCaseRepository testCaseRepository;
    private final RequirementTestCaseLinkRepository linkRepository;
    private final RequirementMatchingTaskService taskService;

    public RequirementMatchingSkill(
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            RequirementRepository requirementRepository,
            TestCaseRepository testCaseRepository,
            RequirementTestCaseLinkRepository linkRepository,
            RequirementMatchingTaskService taskService) {
        super(llmClient, objectMapper, jsonExtractorUtil);
        this.requirementRepository = requirementRepository;
        this.testCaseRepository = testCaseRepository;
        this.linkRepository = linkRepository;
        this.taskService = taskService;
    }

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Сопоставляет требования с тест-кейсами для построения матрицы трассировки";
    }

    @Override
    public Mono<AgentSkillResult> execute(Context context, Map<String, AgentTool<?, ?>> tools) {
        log.info("Сопоставление требований с тест-кейсами для проекта {}", context.projectId());

        // Получаем Mono отмены задачи (если taskId задан)
        Mono<Void> cancelMono = getCancelMono(context.taskId());

        // Загружаем требования и тест-кейсы проекта
        return loadRequirements(context)
                .flatMap(requirements -> loadTestCases(context)
                        .flatMap(testCases -> performMatching(requirements, testCases, context)))
                // Прерываем выполнение при отмене
                .takeUntilOther(cancelMono.flatMap(v -> Mono.error(new TaskCancelledException("Задача отменена пользователем"))));
    }

    /**
     * Возвращает Mono, который завершится при отмене задачи.
     */
    private Mono<Void> getCancelMono(UUID taskId) {
        if (taskId == null) {
            return Mono.never();
        }
        return taskService.getCancelMono(taskId);
    }

    private Mono<List<Requirement>> loadRequirements(Context context) {
        if (context.requirementIds() != null && !context.requirementIds().isEmpty()) {
            return Flux.fromIterable(context.requirementIds())
                    .flatMap(requirementRepository::findById)
                    .collectList();
        }
        // Загружаем все требования проекта (NEW и APPROVED)
        return requirementRepository.findByProjectIdOrderByCreatedAtDesc(context.projectId())
                .collectList();
    }

    private Mono<List<TestCase>> loadTestCases(Context context) {
        if (context.testCaseIds() != null && !context.testCaseIds().isEmpty()) {
            return Flux.fromIterable(context.testCaseIds())
                    .flatMap(testCaseRepository::findById)
                    .collectList();
        }
        return testCaseRepository.findAllByProjectIdAndStatusNotOrderByCreatedAtDesc(context.projectId(), TestCaseStatus.ARCHIVED)
                .collectList();
    }

    private Mono<AgentSkillResult> performMatching(
            List<Requirement> requirements,
            List<TestCase> testCases,
            Context context) {

        if (requirements.isEmpty()) {
            return Mono.just(AgentSkillResult.failure(NAME, "Нет требований для сопоставления"));
        }

        if (testCases.isEmpty()) {
            return Mono.just(AgentSkillResult.failure(NAME, "Нет тест-кейсов для сопоставления"));
        }

        // Проверяем, не отменена ли задача
        if (isTaskCancelled(context.taskId())) {
            log.info("Задача {} отменена перед началом сопоставления", context.taskId());
            return Mono.just(AgentSkillResult.failure(NAME, "Задача отменена пользователем"));
        }

        // Подготавливаем данные для шаблона (преобразуем в Map для FreeMarker)
        List<Map<String, Object>> requirementInfos = requirements.stream()
                .map(this::toRequirementMap)
                .toList();

        List<Map<String, Object>> testCaseInfos = testCases.stream()
                .map(this::toTestCaseMap)
                .toList();

        Map<String, Object> templateParams = new HashMap<>();
        templateParams.put("requirements", requirementInfos);
        templateParams.put("testCases", testCaseInfos);
        templateParams.put("confidenceThreshold", String.valueOf(context.confidenceThreshold()));
        templateParams.put("maxLinks", context.maxLinks());

        long startTime = System.currentTimeMillis();

        return callLlmWithTemplateForJsonWithTokenUsageCircuitBreaker(TEMPLATE_NAME, templateParams)
                .flatMap(response -> {
                    long durationMs = System.currentTimeMillis() - startTime;
                    log.info("LLM call completed: inputTokens={}, outputTokens={}, durationMs={}",
                            response.promptTokens(), response.completionTokens(), durationMs);

                    // Проверяем отмену после LLM-вызова
                    if (isTaskCancelled(context.taskId())) {
                        log.info("Задача {} отменена после LLM-вызова", context.taskId());
                        return Mono.just(AgentSkillResult.failure(NAME, "Задача отменена пользователем"));
                    }

                    return parseAndProcessResponse(response.text(), requirements, testCases, context);
                })
                .onErrorResume(e -> {
                    log.error("Ошибка при сопоставлении: {}", e.getMessage(), e);
                    return Mono.just(AgentSkillResult.failure(NAME, "Ошибка сопоставления: " + e.getMessage()));
                });
    }

    /**
     * Проверяет, отменена ли задача.
     */
    private boolean isTaskCancelled(UUID taskId) {
        if (taskId == null) {
            return false;
        }
        return taskService.isCancelled(taskId);
    }

    private Mono<AgentSkillResult> parseAndProcessResponse(
            String jsonResponse,
            List<Requirement> requirements,
            List<TestCase> testCases,
            Context context) {

        try {
            String cleanedJson = extractJson(jsonResponse);
            if (cleanedJson.isEmpty()) {
                return Mono.just(AgentSkillResult.failure(NAME, "Не удалось извлечь JSON из ответа"));
            }

            Map<String, Object> result = objectMapper.readValue(cleanedJson, new TypeReference<>() {
            });

            @SuppressWarnings("unchecked")
            List<Map<String, Object>> matchesData = (List<Map<String, Object>>) result.getOrDefault("matches", List.of());

            @SuppressWarnings("unchecked")
            List<Map<String, Object>> uncoveredData = (List<Map<String, Object>>) result.getOrDefault("uncoveredRequirements", List.of());

            String summary = (String) result.getOrDefault("summary", "Сопоставление завершено");

            // Создаём мапы для быстрого поиска
            Map<UUID, Requirement> requirementMap = requirements.stream()
                    .collect(java.util.stream.Collectors.toMap(Requirement::getId, r -> r));
            Map<UUID, TestCase> testCaseMap = testCases.stream()
                    .collect(java.util.stream.Collectors.toMap(TestCase::getId, tc -> tc));

            // Обрабатываем связи
            return processMatches(matchesData, requirementMap, testCaseMap, context)
                    .map(createdLinks -> buildFinalResult(createdLinks, uncoveredData, requirements.size(), summary));

        } catch (Exception e) {
            log.error("Ошибка парсинга ответа LLM: {}", e.getMessage(), e);
            return Mono.just(AgentSkillResult.failure(NAME, "Ошибка парсинга: " + e.getMessage()));
        }
    }

    private Mono<List<LinkInfo>> processMatches(
            List<Map<String, Object>> matchesData,
            Map<UUID, Requirement> requirementMap,
            Map<UUID, TestCase> testCaseMap,
            Context context) {

        if (matchesData == null || matchesData.isEmpty()) {
            return Mono.just(List.of());
        }

        return Flux.fromIterable(matchesData)
                .flatMap(matchData -> {
                    try {
                        UUID requirementId = UUID.fromString((String) matchData.get("requirementId"));
                        UUID testCaseId = UUID.fromString((String) matchData.get("testCaseId"));
                        String linkType = (String) matchData.get("linkType");
                        Double confidence = ((Number) matchData.get("confidence")).doubleValue();
                        String reason = extractStringValue(matchData.get("reason"));
                        String evidence = extractStringValue(matchData.get("evidence"));

                        // Проверяем существование требования и тест-кейса
                        if (!requirementMap.containsKey(requirementId) || !testCaseMap.containsKey(testCaseId)) {
                            return Mono.empty();
                        }

                        // Проверяем порог уверенности
                        if (confidence < context.confidenceThreshold()) {
                            log.debug("Связь {} -> {} ниже порога уверенности: {}",
                                    requirementId, testCaseId, confidence);
                            return Mono.empty();
                        }

                        // Проверяем, существует ли уже связь
                        return linkRepository.existsByRequirementIdAndTestCaseIdAndIsActiveTrue(requirementId, testCaseId)
                                .flatMap(exists -> {
                                    if (exists) {
                                        log.debug("Связь {} -> {} уже существует, пропускаем", requirementId, testCaseId);
                                        return Mono.empty();
                                    }
                                    // Создаём связь
                                    RequirementTestCaseLink link = RequirementTestCaseLink.builder()
                                            .requirementId(requirementId)
                                            .testCaseId(testCaseId)
                                            .linkType(RequirementTestCaseLink.LinkType.valueOf(linkType))
                                            .confidence(confidence.floatValue())
                                            .linkedBy(RequirementTestCaseLink.LinkSource.AI)
                                            .reason(reason)
                                            .evidence(evidence)
                                            .isActive(true)
                                            .createdBy("requirement-matching-agent")
                                            .build();

                                    return linkRepository.save(link)
                                            .map(savedLink -> new LinkInfo(
                                                    requirementId, testCaseId, linkType,
                                                    confidence.floatValue(), reason, evidence
                                            ));
                                });

                    } catch (Exception e) {
                        log.warn("Ошибка обработки связи: {}", e.getMessage());
                        return Mono.empty();
                    }
                })
                .collectList();
    }

    private AgentSkillResult buildFinalResult(
            List<LinkInfo> createdLinks,
            List<Map<String, Object>> uncoveredData,
            int totalRequirements,
            String summary) {

        List<UncoveredRequirement> uncovered = uncoveredData.stream()
                .map(data -> new UncoveredRequirement(
                        (String) data.get("id"),
                        (String) data.get("title"),
                        (String) data.get("reason")
                ))
                .toList();

        return AgentSkillResult.success(NAME, Map.of(
                "createdLinks", createdLinks,
                "createdCount", createdLinks.size(),
                "uncoveredRequirements", uncovered,
                "uncoveredCount", uncovered.size(),
                "totalRequirements", totalRequirements,
                "summary", summary
        ));
    }

    private Map<String, Object> toRequirementMap(Requirement req) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", req.getId().toString());
        map.put("title", req.getTitle());
        map.put("description", req.getDescription());
        map.put("type", req.getType().name());
        map.put("priority", req.getPriority().name());
        return map;
    }

    private Map<String, Object> toTestCaseMap(TestCase tc) {
        List<String> steps = new ArrayList<>();
        if (tc.getStepsJson() != null && tc.getStepsJson().asString() != null) {
            try {
                List<TestCaseStep> stepObjects = objectMapper.readValue(
                        tc.getStepsJson().asString(),
                        objectMapper.getTypeFactory().constructCollectionType(List.class, TestCaseStep.class)
                );
                steps = stepObjects.stream()
                        .map(TestCaseStep::action)
                        .filter(Objects::nonNull)
                        .toList();
            } catch (Exception e) {
                log.debug("Не удалось распарсить шаги тест-кейса {}: {}", tc.getId(), e.getMessage());
            }
        }

        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", tc.getId().toString());
        map.put("title", tc.getTitle());
        map.put("description", tc.getDescription());
        map.put("steps", steps);
        return map;
    }

    /**
     * Извлекает строковое значение из объекта, который может быть строкой или списком.
     */
    @SuppressWarnings("unchecked")
    private String extractStringValue(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof String str) {
            return str;
        }
        if (value instanceof List<?> list) {
            return String.join("; ", (List<String>) list);
        }
        return value.toString();
    }

    // ==================== Context & Records ====================

    public record Context(
            UUID projectId,
            List<UUID> requirementIds,
            List<UUID> testCaseIds,
            float confidenceThreshold,
            int maxLinks,
            UUID taskId
    ) {
        public static Context forProject(UUID projectId) {
            return new Context(projectId, null, null, AUTO_LINK_THRESHOLD, 5, null);
        }

        @SuppressWarnings("unchecked")
        public static Context fromMap(Map<String, Object> map) {
            UUID projectId = map.containsKey("projectId")
                    ? UUID.fromString((String) map.get("projectId")) : null;

            List<UUID> requirementIds = null;
            if (map.containsKey("requirementIds")) {
                requirementIds = ((List<String>) map.get("requirementIds")).stream()
                        .map(UUID::fromString)
                        .toList();
            }

            List<UUID> testCaseIds = null;
            if (map.containsKey("testCaseIds")) {
                testCaseIds = ((List<String>) map.get("testCaseIds")).stream()
                        .map(UUID::fromString)
                        .toList();
            }

            Float confidenceThreshold = map.containsKey("confidenceThreshold")
                    ? ((Number) map.get("confidenceThreshold")).floatValue()
                    : AUTO_LINK_THRESHOLD;

            Integer maxLinks = (Integer) map.getOrDefault("maxLinks", 5);

            UUID taskId = null;
            if (map.containsKey("taskId")) {
                Object taskIdObj = map.get("taskId");
                if (taskIdObj instanceof UUID uuid) {
                    taskId = uuid;
                } else if (taskIdObj instanceof String str && !str.isBlank()) {
                    taskId = UUID.fromString(str);
                }
            }

            return new Context(projectId, requirementIds, testCaseIds, confidenceThreshold, maxLinks, taskId);
        }
    }

    public record LinkInfo(
            UUID requirementId,
            UUID testCaseId,
            String linkType,
            float confidence,
            String reason,
            String evidence
    ) {
    }

    public record UncoveredRequirement(
            String id,
            String title,
            String reason
    ) {
    }

    public record RequirementInfo(
            String id,
            String title,
            String description,
            String type,
            String priority
    ) {
    }

    public record TestCaseInfo(
            String id,
            String title,
            String description,
            List<String> steps
    ) {
    }

    /**
     * Исключение, выбрасываемое при отмене задачи пользователем.
     */
    public static class TaskCancelledException extends RuntimeException {
        public TaskCancelledException(String message) {
            super(message);
        }
    }
}
