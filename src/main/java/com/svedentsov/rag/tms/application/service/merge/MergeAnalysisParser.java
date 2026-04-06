package com.svedentsov.rag.tms.application.service.merge;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.rag.shared.util.JsonExtractorUtil;
import com.svedentsov.rag.tms.agent.support.TestCaseParsingUtil;
import com.svedentsov.rag.tms.api.dto.MergeDtos.ConflictValueDto;
import com.svedentsov.rag.tms.api.dto.MergeDtos.MergeConflictDto;
import com.svedentsov.rag.tms.api.dto.MergeDtos.MergeRecommendationDto;
import com.svedentsov.rag.tms.api.dto.MergeDtos.MergedStepDto;
import com.svedentsov.rag.tms.domain.testcase.model.Priority;
import com.svedentsov.rag.tms.domain.testcase.model.TestType;
import lombok.Builder;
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
                log.warn("Не удалось извлечь JSON из ответа LLM. Ответ: {}", llmResponse.length() > 500 ? llmResponse.substring(0, 500) + "..." : llmResponse);
                return getDefaultResult();
            }

            log.debug("Извлечённый JSON (первые 1000 символов): {}", cleanedJson.length() > 1000 ? cleanedJson.substring(0, 1000) + "..." : cleanedJson);

            Map<String, Object> result;
            
            // LLM может вернуть либо объект, либо массив шагов
            if (cleanedJson.trim().startsWith("[")) {
                // LLM вернул только массив шагов - оборачиваем в объект
                List<?> stepsArray = objectMapper.readValue(cleanedJson, new TypeReference<List<?>>() {});
                result = new HashMap<>();
                result.put("mergedSteps", stepsArray);
                result.put("proposedTitle", "Объединённый тест-кейс");
                log.warn("LLM вернул только массив шагов, оборачиваем в объект");
            } else {
                result = objectMapper.readValue(cleanedJson, new TypeReference<>() {
                });
            }

            // Логируем ключевые поля для диагностики
            log.info("Парсинг ответа LLM: proposedTitle={}, proposedDescription length={}, mergedSteps count={}",
                    result.get("proposedTitle"),
                    result.get("proposedDescription") != null ? result.get("proposedDescription").toString().length() : 0,
                    result.get("mergedSteps") instanceof List ? ((List<?>) result.get("mergedSteps")).size() : 0);

            MergeAnalysisResult analysisResult = MergeAnalysisResult.builder()
                    .proposedTitle(parseString(result, "proposedTitle", "Объединённый тест-кейс"))
                    .proposedDescription(parseString(result, "proposedDescription", ""))
                    .proposedType(TestCaseParsingUtil.parseTestType((String) result.get("proposedType")))
                    .proposedPriority(TestCaseParsingUtil.parsePriority((String) result.get("proposedPriority")))
                    .mergedSteps(parseSteps(result.get("mergedSteps")))
                    .mergedPreconditions(parseString(result, "mergedPreconditions", ""))
                    .mergedExpectedResult(parseString(result, "mergedExpectedResult", ""))
                    .mergedTestData(parseTestData(result.get("mergedTestData")))
                    .conflicts(parseConflicts(result.get("conflicts")))
                    .recommendation(parseRecommendation(result.get("recommendation")))
                    .build();

            log.info("Результат парсинга: title='{}', description length={}, steps count={}, preconditions length={}",
                    analysisResult.getProposedTitle(),
                    analysisResult.getProposedDescription().length(),
                    analysisResult.getMergedSteps().size(),
                    analysisResult.getMergedPreconditions().length());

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
            Map<?, ?> m = null;
            
            if (item instanceof Map<?, ?> mapItem) {
                m = mapItem;
            } else if (item instanceof String strItem) {
                // LLM иногда возвращает шаги как строки JSON - пытаемся распарсить
                try {
                    m = objectMapper.readValue(strItem, new TypeReference<Map<String, Object>>() {});
                    log.debug("Распаршен строковый шаг: {}", strItem.substring(0, Math.min(100, strItem.length())));
                } catch (Exception e) {
                    log.warn("Не удалось распарсить строковый шаг: {}", e.getMessage());
                    continue;
                }
            }
            
            if (m != null) {
                String actionText = extractString(m, "action");

                // Логируем каждый шаг для диагностики
                log.debug("Парсинг шага {}: action={}, testData={}, expectedResult={}", order, actionText, extractString(m, "testData"), extractString(m, "expectedResult"));

                steps.add(new MergedStepDto(
                        order++,
                        actionText,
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

    // ==================== Result Class ====================

    /**
     * Результат анализа LLM для объединения.
     */
    @lombok.Getter
    @lombok.AllArgsConstructor
    @Builder
    public static class MergeAnalysisResult {
        private final String proposedTitle;
        private final String proposedDescription;
        private final TestType proposedType;
        private final Priority proposedPriority;
        @Builder.Default
        private final List<MergedStepDto> mergedSteps = List.of();
        private final String mergedPreconditions;
        private final String mergedExpectedResult;
        @Builder.Default
        private final Map<String, Object> mergedTestData = Map.of();
        @Builder.Default
        private final List<MergeConflictDto> conflicts = List.of();
        private final MergeRecommendationDto recommendation;
    }
}
