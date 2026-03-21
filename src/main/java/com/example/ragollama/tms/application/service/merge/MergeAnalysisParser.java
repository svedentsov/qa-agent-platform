package com.example.ragollama.tms.application.service.merge;

import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.api.dto.MergeDtos.ConflictValueDto;
import com.example.ragollama.tms.api.dto.MergeDtos.MergeConflictDto;
import com.example.ragollama.tms.api.dto.MergeDtos.MergeRecommendationDto;
import com.example.ragollama.tms.api.dto.MergeDtos.MergedStepDto;
import com.example.ragollama.tms.domain.testcase.model.Priority;
import com.example.ragollama.tms.domain.testcase.model.TestType;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.*;

/**
 * Парсер результатов анализа LLM для объединения тест-кейсов.
 * <p>
 * Отвечает за:
 * - Извлечение JSON из ответа LLM
 * - Парсинг шагов, конфликтов, рекомендаций
 * - Валидацию структуры ответа
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MergeAnalysisParser {

    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    /**
     * Парсит ответ LLM в структурированный результат анализа.
     *
     * @param llmResponse сырой ответ от LLM
     * @return структурированный результат анализа
     */
    public MergeAnalysisResult parse(String llmResponse) {
        if (llmResponse == null || llmResponse.isBlank()) {
            log.warn("Пустой ответ от LLM");
            return getDefaultResult();
        }

        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(llmResponse);
            if (cleanedJson.isEmpty()) {
                log.warn("Не удалось извлечь JSON из ответа LLM. Ответ: {}",
                        llmResponse.length() > 500 ? llmResponse.substring(0, 500) + "..." : llmResponse);
                return getDefaultResult();
            }

            log.debug("Извлечённый JSON (первые 1000 символов): {}",
                    cleanedJson.length() > 1000 ? cleanedJson.substring(0, 1000) + "..." : cleanedJson);

            Map<String, Object> result = objectMapper.readValue(cleanedJson, new TypeReference<>() {
            });

            // Логируем ключевые поля для диагностики
            log.info("Парсинг ответа LLM: proposedTitle={}, proposedDescription length={}, mergedSteps count={}",
                    result.get("proposedTitle"),
                    result.get("proposedDescription") != null ? result.get("proposedDescription").toString().length() : 0,
                    result.get("mergedSteps") instanceof List ? ((List<?>) result.get("mergedSteps")).size() : 0);

            MergeAnalysisResult analysisResult = MergeAnalysisResult.builder()
                    .proposedTitle(parseString(result, "proposedTitle", "Объединённый тест-кейс"))
                    .proposedDescription(parseString(result, "proposedDescription", ""))
                    .proposedType(parseTestType((String) result.get("proposedType")))
                    .proposedPriority(parsePriority((String) result.get("proposedPriority")))
                    .mergedSteps(parseSteps(result.get("mergedSteps")))
                    .mergedPreconditions(parseString(result, "mergedPreconditions", ""))
                    .mergedExpectedResult(parseString(result, "mergedExpectedResult", ""))
                    .mergedTestData(parseTestData(result.get("mergedTestData")))
                    .conflicts(parseConflicts(result.get("conflicts")))
                    .recommendation(parseRecommendation(result.get("recommendation")))
                    .build();

            log.info("Результат парсинга: title='{}', description length={}, steps count={}, preconditions length={}",
                    analysisResult.proposedTitle(),
                    analysisResult.proposedDescription().length(),
                    analysisResult.mergedSteps().size(),
                    analysisResult.mergedPreconditions().length());

            return analysisResult;

        } catch (Exception e) {
            log.error("Ошибка парсинга ответа LLM: {}", e.getMessage(), e);
            return getDefaultResult();
        }
    }

    // ==================== Private Parsing Methods ====================

    private String parseString(Map<String, Object> map, String key, String defaultValue) {
        Object value = map.get(key);
        return value != null ? value.toString() : defaultValue;
    }

    private List<MergedStepDto> parseSteps(Object stepsObj) {
        if (!(stepsObj instanceof List<?> stepsList)) {
            log.debug("mergedSteps не является списком: {}", stepsObj != null ? stepsObj.getClass().getSimpleName() : "null");
            return List.of();
        }

        List<MergedStepDto> steps = new ArrayList<>();
        int order = 1;

        for (Object item : stepsList) {
            if (item instanceof Map<?, ?> m) {
                // Поддержка обоих форматов: "step" (новый) и "action" (старый)
                String stepText = extractString(m, "step");
                if (stepText == null) {
                    stepText = extractString(m, "action");
                }

                // Логируем каждый шаг для диагностики
                log.debug("Парсинг шага {}: step={}, testData={}, expectedResult={}",
                        order, stepText, extractString(m, "testData"), extractString(m, "expectedResult"));

                steps.add(new MergedStepDto(
                        order++,
                        stepText,
                        extractString(m, "testData"),
                        extractString(m, "expectedResult"),
                        parseStringList(m.get("sourceTestCases")),
                        Boolean.TRUE.equals(m.get("isMerged")),
                        extractString(m, "mergeNote")
                ));
            }
        }

        log.info("Распарсено {} шагов из ответа LLM", steps.size());
        return steps;
    }

    private List<MergeConflictDto> parseConflicts(Object conflictsObj) {
        if (!(conflictsObj instanceof List<?> conflictsList)) {
            return List.of();
        }

        List<MergeConflictDto> conflicts = new ArrayList<>();

        for (Object item : conflictsList) {
            if (item instanceof Map<?, ?> m) {
                conflicts.add(new MergeConflictDto(
                        extractString(m, "field"),
                        extractString(m, "fieldLabel"),
                        parseConflictValues(m.get("values")),
                        extractString(m, "proposedResolution"),
                        Boolean.TRUE.equals(m.get("autoResolvable"))
                ));
            }
        }

        return conflicts;
    }

    private List<ConflictValueDto> parseConflictValues(Object obj) {
        if (!(obj instanceof List<?> list)) {
            return List.of();
        }

        return list.stream()
                .filter(item -> item instanceof Map)
                .map(item -> {
                    Map<?, ?> m = (Map<?, ?>) item;
                    return new ConflictValueDto(
                            parseUUID(m.get("testCaseId")),
                            extractString(m, "testCaseTitle"),
                            extractString(m, "value")
                    );
                })
                .toList();
    }

    @SuppressWarnings("unchecked")
    private MergeRecommendationDto parseRecommendation(Object recObj) {
        if (!(recObj instanceof Map<?, ?> recMap)) {
            return new MergeRecommendationDto(true, 0.5, "Автоматическое объединение", List.of());
        }

        Object confidenceObj = recMap.get("confidence");
        double confidence = confidenceObj != null
                ? ((Number) confidenceObj).doubleValue()
                : 0.5;

        return new MergeRecommendationDto(
                Boolean.TRUE.equals(recMap.get("shouldMerge")),
                confidence,
                recMap.get("reasoning") != null ? recMap.get("reasoning").toString() : "",
                parseStringList(recMap.get("warnings"))
        );
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseTestData(Object testDataObj) {
        if (testDataObj instanceof Map<?, ?> map) {
            Map<String, Object> result = new HashMap<>();
            map.forEach((k, v) -> result.put(k != null ? k.toString() : "", v));
            return result;
        }

        if (testDataObj instanceof List<?> list) {
            Map<String, Object> result = new HashMap<>();
            for (int i = 0; i < list.size(); i++) {
                result.put("item_" + i, list.get(i));
            }
            return result;
        }

        return Map.of();
    }

    private List<String> parseStringList(Object obj) {
        if (!(obj instanceof List<?> list)) {
            return List.of();
        }

        return list.stream()
                .map(Object::toString)
                .toList();
    }

    private TestType parseTestType(String value) {
        if (value == null) return TestType.POSITIVE;
        try {
            return TestType.valueOf(value);
        } catch (IllegalArgumentException e) {
            log.debug("Неизвестный тип теста: {}", value);
            return TestType.POSITIVE;
        }
    }

    private Priority parsePriority(String value) {
        if (value == null) return Priority.MEDIUM;
        try {
            return Priority.valueOf(value);
        } catch (IllegalArgumentException e) {
            log.debug("Неизвестный приоритет: {}", value);
            return Priority.MEDIUM;
        }
    }

    private UUID parseUUID(Object obj) {
        if (obj == null) return null;
        try {
            return UUID.fromString(obj.toString());
        } catch (IllegalArgumentException e) {
            log.debug("Некорректный UUID: {}", obj);
            return null;
        }
    }

    private String extractString(Map<?, ?> map, String key) {
        Object value = map.get(key);
        return value != null ? value.toString() : null;
    }

    private MergeAnalysisResult getDefaultResult() {
        return MergeAnalysisResult.builder()
                .proposedTitle("Объединённый тест-кейс")
                .proposedDescription("")
                .proposedType(TestType.POSITIVE)
                .proposedPriority(Priority.MEDIUM)
                .mergedSteps(List.of())
                .mergedPreconditions("")
                .mergedExpectedResult("")
                .mergedTestData(Map.of())
                .conflicts(List.of())
                .recommendation(new MergeRecommendationDto(true, 0.5, "Автоматическое объединение", List.of()))
                .build();
    }

    // ==================== Result Record ====================

    /**
     * Результат анализа LLM для объединения.
     */
    public record MergeAnalysisResult(
            String proposedTitle,
            String proposedDescription,
            TestType proposedType,
            Priority proposedPriority,
            List<MergedStepDto> mergedSteps,
            String mergedPreconditions,
            String mergedExpectedResult,
            Map<String, Object> mergedTestData,
            List<MergeConflictDto> conflicts,
            MergeRecommendationDto recommendation
    ) {
        public static Builder builder() {
            return new Builder();
        }

        public static class Builder {
            private String proposedTitle;
            private String proposedDescription;
            private TestType proposedType;
            private Priority proposedPriority;
            private List<MergedStepDto> mergedSteps = List.of();
            private String mergedPreconditions;
            private String mergedExpectedResult;
            private Map<String, Object> mergedTestData = Map.of();
            private List<MergeConflictDto> conflicts = List.of();
            private MergeRecommendationDto recommendation;

            public Builder proposedTitle(String title) {
                this.proposedTitle = title;
                return this;
            }

            public Builder proposedDescription(String desc) {
                this.proposedDescription = desc;
                return this;
            }

            public Builder proposedType(TestType type) {
                this.proposedType = type;
                return this;
            }

            public Builder proposedPriority(Priority priority) {
                this.proposedPriority = priority;
                return this;
            }

            public Builder mergedSteps(List<MergedStepDto> steps) {
                this.mergedSteps = steps;
                return this;
            }

            public Builder mergedPreconditions(String preconditions) {
                this.mergedPreconditions = preconditions;
                return this;
            }

            public Builder mergedExpectedResult(String result) {
                this.mergedExpectedResult = result;
                return this;
            }

            public Builder mergedTestData(Map<String, Object> data) {
                this.mergedTestData = data;
                return this;
            }

            public Builder conflicts(List<MergeConflictDto> conflicts) {
                this.conflicts = conflicts;
                return this;
            }

            public Builder recommendation(MergeRecommendationDto rec) {
                this.recommendation = rec;
                return this;
            }

            public MergeAnalysisResult build() {
                return new MergeAnalysisResult(
                        proposedTitle, proposedDescription, proposedType, proposedPriority,
                        mergedSteps, mergedPreconditions, mergedExpectedResult,
                        mergedTestData, conflicts, recommendation
                );
            }
        }
    }
}