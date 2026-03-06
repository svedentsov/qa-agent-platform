package com.example.ragollama.tms.application.service.agents;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.application.service.AgentCollaborationEventService;
import com.example.ragollama.tms.application.service.agents.skills.AgentSkill;
import com.example.ragollama.tms.application.service.agents.tools.AgentTool;
import com.example.ragollama.tms.domain.model.BulkOperationResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.*;
import java.util.stream.Collectors;

/**
 * L3 Specialist Agent для массовых операций над тест-кейсами.
 * <p>
 * Мигрирован на UnifiedTmsAgent с доменом ANALYSIS.
 * <p>
 * Поддерживаемые операции:
 * - DUPLICATE_DETECTION - поиск дубликатов
 * - MERGE_TAGS - объединение тегов
 * - STATUS_CHANGE - изменение статуса
 * - PRIORITY_CHANGE - изменение приоритета
 */
@Slf4j
@Component
@UnifiedTmsAgent.UnifiedAgentConfig(
        domain = UnifiedTmsAgent.AgentDomain.ANALYSIS,
        name = "test-case-bulk-operations",
        description = "Агент для массовых операций над тест-кейсами: дубликаты, теги, статусы, приоритеты",
        skills = {
                "DuplicateDetectionSkill",
                "TagMergingSkill",
                "BulkStatusChangeSkill",
                "BulkPriorityChangeSkill"
        },
        defaultMode = UnifiedTmsAgent.Mode.SINGLE,
        adaptiveEnrichment = true,
        ragEnabled = false,
        historyEnabled = false,
        examplesEnabled = true)
public class TestCaseBulkOperationsAgent extends UnifiedTmsAgent {

    public static final String TEST_CASES_KEY = "testCases";
    public static final String OPERATION_TYPE_KEY = "operationType";
    public static final String TARGET_VALUE_KEY = "targetValue";
    public static final String OPTIONS_KEY = "options";

    public TestCaseBulkOperationsAgent(
            AgentCollaborationEventService eventService,
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            Map<String, AgentSkill<?, ?>> skillRegistry,
            Map<String, AgentTool<?, ?>> toolRegistry) {
        super(eventService, llmClient, objectMapper, jsonExtractorUtil, skillRegistry, toolRegistry);
    }

    @Override
    protected Mono<AgentResult> doExecute(AgentContext context) {
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> testCases = (List<Map<String, Object>>) context.getInput(TEST_CASES_KEY);
        String operationType = (String) context.getInput(OPERATION_TYPE_KEY);
        String targetValue = (String) context.getInput(TARGET_VALUE_KEY);
        @SuppressWarnings("unchecked")
        Map<String, Object> options = (Map<String, Object>) context.getInputOrDefault(OPTIONS_KEY, new HashMap<>());

        if (testCases == null || testCases.isEmpty()) {
            return Mono.just(AgentResult.failure(getAgentName(), "testCases is required and cannot be empty"));
        }
        if (operationType == null) {
            return Mono.just(AgentResult.failure(getAgentName(), "operationType is required"));
        }

        log.info("TestCaseBulkOperationsAgent: операция {} для {} тест-кейсов",
                operationType, testCases.size());

        BulkOperationResult.OperationType opType;
        try {
            opType = BulkOperationResult.OperationType.valueOf(operationType.toUpperCase());
        } catch (IllegalArgumentException e) {
            return Mono.just(new AgentResult(
                    getName(),
                    AgentResult.Status.FAILURE,
                    "Неизвестный тип операции: " + operationType,
                    Map.of()
            ));
        }

        // Определяем skill и обогащаем контекст
        String skillName = resolveSkillNameFromOperation(opType);
        Map<String, Object> modifiedPayload = new HashMap<>(context.payload() != null ? context.payload() : Map.of());
        modifiedPayload.put("skillName", skillName);
        modifiedPayload.put("testCases", testCases);
        modifiedPayload.put("targetValue", targetValue);
        modifiedPayload.put("options", options);
        modifiedPayload.put("operationType", operationType);

        AgentContext enrichedContext = AgentContext.builder()
                .payload(modifiedPayload)
                .build();

        // Проверяем наличие skill
        if (hasSkill(skillName)) {
            return super.doExecute(enrichedContext);
        }

        // Fallback - выполняем напрямую
        return switch (opType) {
            case DUPLICATE_DETECTION -> findDuplicates(testCases, options);
            case MERGE_TAGS -> mergeTags(testCases, targetValue, options);
            case STATUS_CHANGE -> validateStatusChange(testCases, targetValue);
            case PRIORITY_CHANGE -> validatePriorityChange(testCases, targetValue);
            default -> Mono.just(createUnsupportedResult(opType));
        };
    }

    /**
     * Определяет имя skill на основе типа операции.
     */
    private String resolveSkillNameFromOperation(BulkOperationResult.OperationType opType) {
        return switch (opType) {
            case DUPLICATE_DETECTION -> "DuplicateDetectionSkill";
            case MERGE_TAGS -> "TagMergingSkill";
            case STATUS_CHANGE -> "BulkStatusChangeSkill";
            case PRIORITY_CHANGE -> "BulkPriorityChangeSkill";
            default -> "DuplicateDetectionSkill";
        };
    }

    private Mono<AgentResult> findDuplicates(List<Map<String, Object>> testCases, Map<String, Object> options) {
        double threshold = ((Number) options.getOrDefault("threshold", 0.85)).doubleValue();

        List<BulkOperationResult.OperationError> errors = new ArrayList<>();
        List<Map<String, Object>> duplicates = new ArrayList<>();

        // Простой алгоритм поиска дубликатов по схожести названий и шагов
        for (int i = 0; i < testCases.size(); i++) {
            Map<String, Object> tc1 = testCases.get(i);
            String title1 = normalize((String) tc1.get("title"));

            for (int j = i + 1; j < testCases.size(); j++) {
                Map<String, Object> tc2 = testCases.get(j);
                String title2 = normalize((String) tc2.get("title"));

                double similarity = calculateSimilarity(title1, title2);

                if (similarity >= threshold) {
                    duplicates.add(Map.of(
                            "testCase1", tc1,
                            "testCase2", tc2,
                            "similarityScore", similarity,
                            "reason", "Похожие названия"
                    ));
                }
            }
        }

        BulkOperationResult result = BulkOperationResult.builder(BulkOperationResult.OperationType.DUPLICATE_DETECTION)
                .totalProcessed(testCases.size())
                .successCount(testCases.size())
                .errorCount(errors.size())
                .skippedCount(0)
                .errors(errors)
                .metadata(Map.of(
                        "potentialDuplicates", duplicates,
                        "duplicatePairs", duplicates.size(),
                        "threshold", threshold
                ))
                .build();

        String summary = String.format("Анализ завершен. Найдено %d потенциальных пар дубликатов",
                duplicates.size());

        return Mono.just(resultBuilder()
                .data("result", result)
                .data("summary", summary)
                .data("duplicates", duplicates)
                .data("duplicatePairs", duplicates.size())
                .metric("duplicatePairs", duplicates.size())
                .metric("threshold", threshold)
                .analyzedAt()
                .buildWithTiming());
    }

    private Mono<AgentResult> mergeTags(List<Map<String, Object>> testCases, String targetValue, Map<String, Object> options) {
        @SuppressWarnings("unchecked")
        List<String> tagsToMerge = (List<String>) options.get("tagsToMerge");
        String newTag = targetValue;

        Set<String> uniqueTags = new HashSet<>();
        for (Map<String, Object> tc : testCases) {
            Object tags = tc.get("tags");
            if (tags instanceof List) {
                @SuppressWarnings("unchecked")
                List<String> tagList = (List<String>) tags;
                uniqueTags.addAll(tagList);
            }
        }

        List<String> canonicalTags = uniqueTags.stream()
                .filter(tag -> !tagsToMerge.contains(tag))
                .collect(Collectors.toList());

        if (newTag != null && !newTag.isBlank()) {
            canonicalTags.add(newTag);
        }

        BulkOperationResult result = BulkOperationResult.builder(BulkOperationResult.OperationType.MERGE_TAGS)
                .totalProcessed(testCases.size())
                .successCount(testCases.size())
                .errorCount(0)
                .skippedCount(0)
                .metadata(Map.of(
                        "originalTagCount", uniqueTags.size(),
                        "canonicalTags", canonicalTags,
                        "mergedTags", tagsToMerge,
                        "newTag", newTag
                ))
                .build();

        return Mono.just(resultBuilder()
                .data("result", result)
                .data("canonicalTags", canonicalTags)
                .data("summary", String.format("Теги объединены. Уникальных тегов: %d → %d",
                        uniqueTags.size(), canonicalTags.size()))
                .metric("originalTagCount", uniqueTags.size())
                .metric("newTagCount", canonicalTags.size())
                .analyzedAt()
                .buildWithTiming());
    }

    private Mono<AgentResult> validateStatusChange(List<Map<String, Object>> testCases, String targetStatus) {
        List<BulkOperationResult.OperationError> errors = new ArrayList<>();
        int validCount = 0;

        for (Map<String, Object> tc : testCases) {
            String id = (String) tc.get("id");
            String currentStatus = (String) tc.get("status");

            boolean valid = isValidStatusTransition(currentStatus, targetStatus);
            if (!valid) {
                errors.add(new BulkOperationResult.OperationError(
                        id,
                        "INVALID_TRANSITION",
                        String.format("Невозможен переход из %s в %s", currentStatus, targetStatus)
                ));
            } else {
                validCount++;
            }
        }

        BulkOperationResult result = BulkOperationResult.builder(BulkOperationResult.OperationType.STATUS_CHANGE)
                .totalProcessed(testCases.size())
                .successCount(validCount)
                .errorCount(errors.size())
                .skippedCount(0)
                .errors(errors)
                .metadata(Map.of(
                        "targetStatus", targetStatus,
                        "validTransitions", validCount
                ))
                .build();

        String summary = String.format("Валидация перехода в %s: %d успешно, %d ошибок",
                targetStatus, validCount, errors.size());

        return Mono.just(resultBuilder()
                .data("result", result)
                .data("summary", summary)
                .data("validCount", validCount)
                .data("errors", errors)
                .metric("validCount", validCount)
                .metric("errorCount", errors.size())
                .analyzedAt()
                .buildWithTiming());
    }

    private Mono<AgentResult> validatePriorityChange(List<Map<String, Object>> testCases, String targetPriority) {
        List<String> validPriorities = List.of("HIGH", "MEDIUM", "LOW");

        if (!validPriorities.contains(targetPriority.toUpperCase())) {
            return Mono.just(AgentResult.failure(getAgentName(),
                    "Недопустимый приоритет: " + targetPriority));
        }

        BulkOperationResult result = BulkOperationResult.builder(BulkOperationResult.OperationType.PRIORITY_CHANGE)
                .totalProcessed(testCases.size())
                .successCount(testCases.size())
                .errorCount(0)
                .metadata(Map.of("targetPriority", targetPriority.toUpperCase()))
                .build();

        return Mono.just(resultBuilder()
                .data("result", result)
                .data("summary", String.format("Приоритет %s может быть установлен для %d тест-кейсов",
                        targetPriority, testCases.size()))
                .metric("successCount", testCases.size())
                .analyzedAt()
                .buildWithTiming());
    }

    private boolean isValidStatusTransition(String from, String to) {
        return switch (from) {
            case "DRAFT" -> !to.equals("ACTIVE");
            case "ACTIVE" -> !to.equals("DRAFT");
            case "ARCHIVED" -> to.equals("ACTIVE") || to.equals("DRAFT");
            default -> true;
        };
    }

    private double calculateSimilarity(String s1, String s2) {
        if (s1 == null || s2 == null) return 0.0;

        Set<String> words1 = new HashSet<>(Arrays.asList(s1.split("\\s+")));
        Set<String> words2 = new HashSet<>(Arrays.asList(s2.split("\\s+")));

        Set<String> intersection = new HashSet<>(words1);
        intersection.retainAll(words2);

        Set<String> union = new HashSet<>(words1);
        union.addAll(words2);

        return union.isEmpty() ? 0.0 : (double) intersection.size() / union.size();
    }

    private String normalize(String text) {
        if (text == null) return "";
        return text.toLowerCase()
                .replaceAll("[^a-zа-я0-9\\s]", "")
                .trim();
    }

    private AgentResult createUnsupportedResult(BulkOperationResult.OperationType opType) {
        return AgentResult.failure(getAgentName(),
                "Операция " + opType + " не поддерживается. " +
                        "Поддерживаемые: DUPLICATE_DETECTION, MERGE_TAGS, STATUS_CHANGE, PRIORITY_CHANGE");
    }
}