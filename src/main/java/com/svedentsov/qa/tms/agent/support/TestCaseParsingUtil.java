package com.svedentsov.qa.tms.agent.support;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.tms.api.dto.TestCaseStep;
import com.svedentsov.qa.tms.domain.testcase.model.Priority;
import com.svedentsov.qa.tms.domain.testcase.model.TestCaseStatus;
import com.svedentsov.qa.tms.domain.testcase.model.TestType;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Утилитный класс для парсинга ответов LLM при работе с тест-кейсами.
 * <p>
 * Выделен из Skills для:
 * - Устранения дублирования кода
 * - Централизации логики парсинга
 * - Упрощения тестирования
 * <p>
 * Используется:
 * - TestCaseEnrichmentSkill
 * - TestCaseEnrichmentSkill
 * - TestCaseDraftSkill
 */
@Slf4j
public final class TestCaseParsingUtil {
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private TestCaseParsingUtil() {
        // Utility class
    }

    // ==================== Test Type & Priority Parsing ====================

    /**
     * Парсит тип теста из строки.
     *
     * @param typeStr строка с типом теста
     * @return TestType или POSITIVE по умолчанию
     */
    public static TestType parseTestType(String typeStr) {
        if (typeStr == null || typeStr.isBlank()) {
            return TestType.POSITIVE;
        }
        try {
            return TestType.valueOf(typeStr.toUpperCase().replace("-", "_"));
        } catch (IllegalArgumentException e) {
            log.debug("Unknown test type: {}, using POSITIVE", typeStr);
            return TestType.POSITIVE;
        }
    }

    public static TestType parseTestTypeStrict(String typeStr) {
        if (typeStr == null || typeStr.isBlank()) {
            throw new IllegalArgumentException("Test case type value is required");
        }
        try {
            return TestType.valueOf(typeStr.toUpperCase().replace("-", "_"));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid test case type value: " + typeStr);
        }
    }

    /**
     * Парсит приоритет из строки.
     *
     * @param priorityStr строка с приоритетом
     * @return Priority или MEDIUM по умолчанию
     */
    public static Priority parsePriority(String priorityStr) {
        if (priorityStr == null || priorityStr.isBlank()) {
            return Priority.MEDIUM;
        }
        try {
            return Priority.valueOf(priorityStr.toUpperCase());
        } catch (IllegalArgumentException e) {
            log.debug("Unknown priority: {}, using MEDIUM", priorityStr);
            return Priority.MEDIUM;
        }
    }

    public static Priority parsePriorityStrict(String priorityStr) {
        if (priorityStr == null || priorityStr.isBlank()) {
            throw new IllegalArgumentException("Quick edit priority value is required");
        }
        try {
            return Priority.valueOf(priorityStr.toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid priority value: " + priorityStr);
        }
    }

    public static TestCaseStatus parseTestStatus(String statusStr) {
        if (statusStr == null || statusStr.isBlank()) {
            throw new IllegalArgumentException("Quick edit status value is required");
        }
        try {
            return TestCaseStatus.valueOf(statusStr.toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid status value: " + statusStr);
        }
    }

    // ==================== List Parsing ====================

    /**
     * Парсит объект в список строк.
     *
     * @param data объект для парсинга (обычно List или null)
     * @return список строк или пустой список
     */
    @SuppressWarnings("unchecked")
    public static List<String> parseStringList(Object data) {
        if (data == null) {
            return List.of();
        }
        if (data instanceof List<?> list) {
            return list.stream()
                    .filter(Objects::nonNull)
                    .map(Object::toString)
                    .collect(Collectors.toList());
        }
        if (data instanceof String str && !str.isBlank()) {
            return List.of(str);
        }
        return List.of();
    }

    // ==================== Steps Parsing ====================

    /**
     * Парсит шаги тест-кейса из различных форматов.
     * <p>
     * Поддерживаемые форматы:
     * - List<Map<String, Object>> - стандартный формат от LLM
     * - List<String> - простой список строк
     * - String - JSON строка
     *
     * @param stepsData данные шагов
     * @return список TestCaseStep
     */
    @SuppressWarnings("unchecked")
    public static List<TestCaseStep> parseSteps(Object stepsData) {
        if (stepsData == null) {
            return List.of();
        }

        List<TestCaseStep> steps = new ArrayList<>();

        if (stepsData instanceof List<?> stepsList) {
            for (Object stepObj : stepsList) {
                if (stepObj instanceof Map<?, ?> stepMap) {
                    // Проверяем, что это реальный шаг, а не ключи объекта
                    // (защита от случая когда LLM вернул один объект вместо массива)
                    if (isValidStepMap(stepMap)) {
                        String action = convertToString(stepMap.get("action"));
                        String testData = convertToString(stepMap.get("testData"));
                        String expectedResult = convertToString(stepMap.get("expectedResult"));
                        Integer order = stepMap.get("order") != null
                                ? ((Number) stepMap.get("order")).intValue() : null;

                        ParsedEmbeddedStep embedded = parseEmbeddedStep(action);
                        if (embedded != null) {
                            action = firstNonBlank(embedded.action(), action);
                            testData = firstNonBlank(testData, embedded.testData());
                            expectedResult = firstNonBlank(expectedResult, embedded.expectedResult());
                            order = order != null ? order : embedded.order();
                        }

                        if (order != null) {
                            steps.add(new TestCaseStep(order, action, testData, expectedResult));
                        } else {
                            steps.add(new TestCaseStep(action, testData, expectedResult));
                        }
                    }
                } else if (stepObj instanceof String str && !str.isBlank()) {
                    ParsedEmbeddedStep embedded = parseEmbeddedStep(str);
                    if (embedded != null) {
                        if (embedded.order() != null) {
                            steps.add(new TestCaseStep(
                                    embedded.order(),
                                    embedded.action(),
                                    embedded.testData(),
                                    embedded.expectedResult()
                            ));
                        } else {
                            steps.add(new TestCaseStep(
                                    embedded.action(),
                                    embedded.testData(),
                                    embedded.expectedResult()
                            ));
                        }
                    } else {
                        steps.add(new TestCaseStep(str));
                    }
                }
            }
        } else if (stepsData instanceof Map<?, ?> map) {
            // Если LLM вернул один объект вместо массива - проверяем валидность
            if (isValidStepMap(map)) {
                String action = convertToString(map.get("action"));
                String testData = convertToString(map.get("testData"));
                String expectedResult = convertToString(map.get("expectedResult"));
                Integer order = map.get("order") != null
                        ? ((Number) map.get("order")).intValue() : null;

                ParsedEmbeddedStep embedded = parseEmbeddedStep(action);
                if (embedded != null) {
                    action = firstNonBlank(embedded.action(), action);
                    testData = firstNonBlank(testData, embedded.testData());
                    expectedResult = firstNonBlank(expectedResult, embedded.expectedResult());
                    order = order != null ? order : embedded.order();
                }

                if (order != null) {
                    steps.add(new TestCaseStep(order, action, testData, expectedResult));
                } else {
                    steps.add(new TestCaseStep(action, testData, expectedResult));
                }
            }
            // Иначе игнорируем - это невалидный формат
        }

        return steps;
    }

    /**
     * Проверяет, что Map содержит валидные данные шага.
     * <p>
     * Валидный шаг должен содержать ключ "action" с непустым значением,
     * которое не является названием полей (order, action, testData, expectedResult).
     *
     * @param map Map для проверки
     * @return true если это валидный шаг
     */
    private static boolean isValidStepMap(Map<?, ?> map) {
        Object actionValue = map.get("action");
        if (actionValue == null) {
            return false;
        }
        String actionStr = convertToString(actionValue);
        // Защита от случая когда LLM вернул ключи как значения
        if (actionStr == null || actionStr.isBlank()) {
            return false;
        }
        // Проверяем, что значение не является названием поля
        String lowerAction = actionStr.toLowerCase().trim();
        return !"order".equals(lowerAction)
                && !"action".equals(lowerAction)
                && !"testdata".equals(lowerAction)
                && !"expectedresult".equals(lowerAction);
    }

    /**
     * Парсит шаги из JSON строки.
     *
     * @param stepsJson    JSON строка со шагами
     * @param objectMapper ObjectMapper для парсинга
     * @return список TestCaseStep
     */
    private static ParsedEmbeddedStep parseEmbeddedStep(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        if (!(trimmed.startsWith("{") && trimmed.endsWith("}"))) {
            return null;
        }

        try {
            Map<String, Object> parsed = OBJECT_MAPPER.readValue(trimmed, new TypeReference<>() {
            });
            String action = firstNonBlank(
                    convertToString(parsed.get("action")),
                    convertToString(parsed.get("step"))
            );
            if (action == null || action.isBlank()) {
                return null;
            }

            Integer order = null;
            Object orderObj = parsed.get("order");
            if (orderObj instanceof Number number) {
                order = number.intValue();
            } else if (orderObj != null) {
                try {
                    order = Integer.parseInt(orderObj.toString());
                } catch (NumberFormatException ignored) {
                    // leave null
                }
            }

            return new ParsedEmbeddedStep(
                    order,
                    action,
                    convertToString(parsed.get("testData")),
                    convertToString(parsed.get("expectedResult"))
            );
        } catch (Exception ignored) {
            return null;
        }
    }

    private static String firstNonBlank(String... values) {
        if (values == null) {
            return null;
        }
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private record ParsedEmbeddedStep(
            Integer order,
            String action,
            String testData,
            String expectedResult
    ) {
    }

    public static List<TestCaseStep> parseStepsFromJson(String stepsJson, ObjectMapper objectMapper) {
        if (stepsJson == null || stepsJson.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(stepsJson,
                    objectMapper.getTypeFactory().constructCollectionType(List.class, TestCaseStep.class));
        } catch (JsonProcessingException e) {
            log.warn("Failed to parse steps from JSON: {}", e.getMessage());
            return List.of();
        }
    }

    // ==================== Test Data Parsing ====================

    /**
     * Парсит тестовые данные из различных форматов.
     *
     * @param data объект с тестовыми данными
     * @return Map с тестовыми данными
     */
    @SuppressWarnings("unchecked")
    public static Map<String, Object> parseTestData(Object data) {
        if (data == null) {
            return Map.of();
        }
        if (data instanceof Map<?, ?> map) {
            return (Map<String, Object>) map;
        }
        if (data instanceof String str && !str.isBlank()) {
            return Map.of("value", str);
        }
        return Map.of();
    }

    // ==================== String Conversion ====================

    /**
     * Конвертирует объект в строку.
     *
     * @param value объект для конвертации
     * @return строковое представление или null
     */
    public static String convertToString(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof String str) {
            return str;
        }
        return value.toString();
    }

    /**
     * Конвертирует объект в JSON строку.
     *
     * @param value        объект для конвертации
     * @param objectMapper ObjectMapper для сериализации
     * @return JSON строка или null
     */
    public static String convertToJsonString(Object value, ObjectMapper objectMapper) {
        if (value == null) {
            return null;
        }
        if (value instanceof String str) {
            return str;
        }
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            log.warn("Failed to convert to JSON: {}", e.getMessage());
            return value.toString();
        }
    }

    // ==================== Response Validation ====================

    /**
     * Проверяет, что ответ LLM содержит минимально необходимые данные.
     *
     * @param responseData распарсенный ответ LLM
     * @return true если ответ валиден
     */
    public static boolean isValidTestCaseResponse(Map<String, Object> responseData) {
        if (responseData == null || responseData.isEmpty()) {
            return false;
        }

        // Должен быть хотя бы title
        String title = (String) responseData.get("title");
        return title != null && !title.isBlank();
    }

    /**
     * Извлекает ожидаемый результат, с fallback на последний шаг.
     *
     * @param responseData данные ответа
     * @return ожидаемый результат
     */
    public static String extractExpectedResult(Map<String, Object> responseData) {
        String expectedResult = (String) responseData.get("expectedResult");

        if (expectedResult == null || expectedResult.isBlank()) {
            // Fallback: берём из последнего шага
            List<TestCaseStep> steps = parseSteps(responseData.get("steps"));
            if (!steps.isEmpty()) {
                TestCaseStep lastStep = steps.get(steps.size() - 1);
                if (lastStep.expectedResult() != null && !lastStep.expectedResult().isBlank()) {
                    return lastStep.expectedResult();
                }
            }
            return "Успешное выполнение тест-кейса";
        }

        return expectedResult;
    }

    // ==================== Preconditions Parsing ====================

    /**
     * Парсит предусловия и объединяет их в строку.
     *
     * @param data объект с предусловиями
     * @return строка с предусловиями (разделёнными переносом строки) или пустая строка
     */
    public static String parsePreconditions(Object data) {
        List<String> preconditions = parseStringList(data);
        if (preconditions.isEmpty()) {
            return "";
        }
        return String.join("\n", preconditions);
    }
}
