package com.example.ragollama.tms.application.service.agents;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.tms.application.service.AgentCollaborationEventService;
import com.example.ragollama.tms.domain.model.BulkOperationResult;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.*;
import java.util.stream.Collectors;

/**
 * L3 Specialist Agent для массовых операций над тест-кейсами.
 * Анализирует набор тест-кейсов и предлагает оптимизации.
 */
@Slf4j
@Component
@AgentMetadata(
        level = AgentLevel.L3,
        categories = {"TESTING", "BULK_OPERATIONS"},
        requiresApproval = false
)
public class TestCaseBulkOperationsAgent extends TestCaseAgent {

    public static final String TEST_CASES_KEY = "testCases";
    public static final String OPERATION_TYPE_KEY = "operationType";
    public static final String TARGET_VALUE_KEY = "targetValue";
    public static final String OPTIONS_KEY = "options";

    public TestCaseBulkOperationsAgent(AgentCollaborationEventService eventService) {
        super(eventService);
    }

    @Override
    public AgentMetadata getMetadata() {
        return this.getClass().getAnnotation(AgentMetadata.class);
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

        return switch (opType) {
            case DUPLICATE_DETECTION -> findDuplicates(testCases, options);
            case MERGE_TAGS -> mergeTags(testCases, targetValue, options);
            case STATUS_CHANGE -> validateStatusChange(testCases, targetValue);
            case PRIORITY_CHANGE -> validatePriorityChange(testCases, targetValue);
            default -> Mono.just(createUnsupportedResult(opType));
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

        return Mono.just(new AgentResult(
                getName(),
                AgentResult.Status.SUCCESS,
                summary,
                Map.of("result", result, "duplicates", duplicates)
        ));
    }

    private Mono<AgentResult> mergeTags(List<Map<String, Object>> testCases, String targetValue, Map<String, Object> options) {
        @SuppressWarnings("unchecked")
        List<String> tagsToMerge = targetValue != null ?
                Arrays.asList(targetValue.split(",")) :
                (List<String>) options.getOrDefault("tagsToMerge", List.of());

        String newTag = (String) options.getOrDefault("newTag", "merged");

        Set<String> uniqueTags = new HashSet<>();
        for (Map<String, Object> tc : testCases) {
            Object tags = tc.get("tags");
            if (tags instanceof List<?>) {
                ((List<?>) tags).forEach(t -> uniqueTags.add(t.toString()));
            }
        }

        List<String> canonicalTags = uniqueTags.stream()
                .filter(tag -> !tagsToMerge.contains(tag))
                .collect(Collectors.toList());
        if (!tagsToMerge.isEmpty()) {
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

        return Mono.just(new AgentResult(
                getName(),
                AgentResult.Status.SUCCESS,
                String.format("Теги объединены. Уникальных тегов: %d → %d", uniqueTags.size(), canonicalTags.size()),
                Map.of("result", result, "canonicalTags", canonicalTags)
        ));
    }

    private Mono<AgentResult> validateStatusChange(List<Map<String, Object>> testCases, String targetStatus) {
        List<BulkOperationResult.OperationError> errors = new ArrayList<>();
        int validCount = 0;

        for (Map<String, Object> tc : testCases) {
            String id = (String) tc.get("id");
            String currentStatus = (String) tc.get("status");

            // Проверка валидности перехода статуса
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

        return Mono.just(new AgentResult(
                getName(),
                errors.isEmpty() ? AgentResult.Status.SUCCESS : AgentResult.Status.FAILURE,
                summary,
                Map.of("result", result)
        ));
    }

    private Mono<AgentResult> validatePriorityChange(List<Map<String, Object>> testCases, String targetPriority) {
        List<String> validPriorities = List.of("HIGH", "MEDIUM", "LOW");

        if (!validPriorities.contains(targetPriority.toUpperCase())) {
            return Mono.just(new AgentResult(
                    getName(),
                    AgentResult.Status.FAILURE,
                    "Недопустимый приоритет: " + targetPriority,
                    Map.of("validPriorities", validPriorities)
            ));
        }

        BulkOperationResult result = BulkOperationResult.builder(BulkOperationResult.OperationType.PRIORITY_CHANGE)
                .totalProcessed(testCases.size())
                .successCount(testCases.size())
                .errorCount(0)
                .metadata(Map.of("targetPriority", targetPriority.toUpperCase()))
                .build();

        return Mono.just(new AgentResult(
                getName(),
                AgentResult.Status.SUCCESS,
                String.format("Приоритет %s может быть установлен для %d тест-кейсов",
                        targetPriority, testCases.size()),
                Map.of("result", result)
        ));
    }

    private boolean isValidStatusTransition(String from, String to) {
        // Упрощенная логика валидации переходов статусов
        return switch (from) {
            case "DRAFT" -> !to.equals("ACTIVE");
            case "ACTIVE" -> !to.equals("DRAFT");
            case "ARCHIVED" -> to.equals("ACTIVE") || to.equals("DRAFT");
            default -> true;
        };
    }

    private double calculateSimilarity(String s1, String s2) {
        if (s1 == null || s2 == null) return 0.0;

        // Упрощенная метрика схожести (Jaccard similarity для слов)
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
        return new AgentResult(
                getName(),
                AgentResult.Status.FAILURE,
                "Операция " + opType + " не поддерживается",
                Map.of("supportedOperations", List.of("DUPLICATE_DETECTION", "MERGE_TAGS", "STATUS_CHANGE", "PRIORITY_CHANGE"))
        );
    }
}
