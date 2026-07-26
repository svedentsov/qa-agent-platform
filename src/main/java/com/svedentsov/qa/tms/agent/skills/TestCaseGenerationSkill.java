package com.svedentsov.qa.tms.agent.skills;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.llm.UnifiedLlmClient;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import com.svedentsov.qa.tms.agent.support.TestCaseParsingUtil;
import com.svedentsov.qa.tms.agent.tools.AgentTool;
import com.svedentsov.qa.tms.api.dto.TestCaseStep;
import com.svedentsov.qa.tms.application.service.TestCasePersistenceService;
import com.svedentsov.qa.tms.domain.testcase.entity.TestCase;
import com.svedentsov.qa.tms.domain.testcase.model.TestCaseGenerationResult;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Skill для генерации тест-кейсов на основе требований.
 * <p>
 * Комбинирует:
 * - LLM для генерации тест-кейсов
 * - JsonExtractorUtil для парсинга ответов
 * <p>
 * Поддерживает генерацию различных типов тестов:
 * - POSITIVE - позитивные сценарии
 * - NEGATIVE - негативные сценарии
 * - EDGE_CASE - граничные случаи
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TestCaseGenerationSkill implements AgentSkill<TestCaseGenerationSkill.Context> {

    public static final String NAME = "test-case-generation";
    private static final Duration LLM_GENERATION_TIMEOUT = Duration.ofMinutes(2);
    private static final Pattern STEP_PREFIX_PATTERN = Pattern.compile("^\\s*(\\d{1,3})[\\.)]?\\s*(.*)$");
    private static final Pattern MARKER_PATTERN = Pattern.compile("\\b[A-Z][A-Z0-9_\\-]{6,}\\b");
    private static final Pattern QUOTED_FUNCTIONALITY_PATTERN = Pattern.compile(
            "(?iU)(?:functionality|feature|функционал\\S*)\\s*[\\\"«](.+?)[\\\"»]"
    );

    private final UnifiedLlmClient llmClient;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;
    private TestCasePersistenceService persistenceService;

    @Autowired(required = false)
    void setPersistenceService(TestCasePersistenceService persistenceService) {
        this.persistenceService = persistenceService;
    }

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Генерирует тест-кейсы на основе требований";
    }

    @Override
    public Set<String> getRequiredTools() {
        return Set.of(); // Не требует дополнительных Tools, только LLM
    }

    @Override
    public Mono<AgentSkillResult> execute(Context context, Map<String, AgentTool<?, ?>> tools) {
        return generateTestCases(context);
    }

    /**
     * Генерирует тест-кейсы через LLM.
     */
    private Mono<AgentSkillResult> generateTestCases(Context context) {
        String prompt = buildGenerationPrompt(context);

        return llmClient.callForJsonWithTokenUsage(prompt, ModelCapability.BALANCED)
                .timeout(LLM_GENERATION_TIMEOUT)
                .flatMap(response -> {
                    List<TestCaseGenerationResult> testCases = parseGeneratedTestCases(response.text(), context);
                    if (testCases.isEmpty() && context.count() > 0) {
                        if (!canFallbackGenerate(context)) {
                            return Mono.just(withTokenUsage(
                                    AgentSkillResult.failure(NAME, "Generation produced zero test cases"),
                                    response
                            ));
                        }
                        return fallbackGenerationResult(context, "Generation produced zero test cases")
                                .map(result -> withTokenUsage(result, response));
                    }
                    return persistGeneratedTestCases(testCases, context)
                            .map(savedTestCases -> withTokenUsage(
                                    buildResult(testCases, savedTestCases),
                                    response
                            ));
                })
                .onErrorResume(e -> {
                    log.warn("Test case generation failed", e);
                    return fallbackGenerationResult(context, e);
                });
    }

    private AgentSkillResult withTokenUsage(
            AgentSkillResult result,
            UnifiedLlmClient.TokenUsageResponse response
    ) {
        if (result == null || response == null) {
            return result;
        }
        if (result.getData() == null) {
            result.setData(new LinkedHashMap<>());
        }

        Map<String, Object> usage = new LinkedHashMap<>();
        usage.put("promptTokens", response.promptTokens());
        usage.put("completionTokens", response.completionTokens());
        usage.put("totalTokens", response.totalTokens());
        if (response.modelName() != null && !response.modelName().isBlank()) {
            usage.put("modelName", response.modelName());
            result.getData().put("modelName", response.modelName());
        }

        result.getData().put("usage", usage);
        result.getData().put("promptTokens", response.promptTokens());
        result.getData().put("completionTokens", response.completionTokens());
        result.getData().put("inputTokens", response.promptTokens());
        result.getData().put("outputTokens", response.completionTokens());
        result.getData().put("totalTokens", response.totalTokens());
        return result;
    }

    private Mono<AgentSkillResult> fallbackGenerationResult(Context context, Throwable error) {
        String reason = error == null ? "Generation failed" : error.getClass().getSimpleName() + ": " + error.getMessage();
        return fallbackGenerationResult(context, reason);
    }

    private Mono<AgentSkillResult> fallbackGenerationResult(Context context, String reason) {
        List<TestCaseGenerationResult> testCases = deterministicTestCases(context);
        if (testCases.isEmpty()) {
            return Mono.just(AgentSkillResult.failure(NAME, "Generation failed: " + reason));
        }
        return persistGeneratedTestCases(testCases, context)
                .map(savedTestCases -> {
                    AgentSkillResult result = buildResult(testCases, savedTestCases);
                    result.getData().put("fallbackGeneration", true);
                    result.getData().put("fallbackReason", reason);
                    return result;
                });
    }

    private boolean canFallbackGenerate(Context context) {
        return context != null && context.projectId() != null && hasText(context.requirements());
    }

    private List<TestCaseGenerationResult> deterministicTestCases(Context context) {
        if (context == null || context.projectId() == null || !hasText(context.requirements())) {
            return List.of();
        }
        int count = Math.max(1, Math.min(context.count() <= 0 ? 1 : context.count(), 10));
        List<String> types = normalizedTypes(context.testTypes());
        String functionality = extractFunctionality(context.requirements());
        String marker = extractMarker(context.requirements());
        List<TestCaseGenerationResult> generated = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            String type = types.get(index % types.size());
            generated.add(deterministicTestCase(type, functionality, marker, index + 1, context));
        }
        return generated;
    }

    private List<String> normalizedTypes(List<String> testTypes) {
        List<String> types = testTypes == null ? List.of() : testTypes.stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .map(value -> value.toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_'))
                .map(value -> "NEGATIVE".equals(value) || "POSITIVE".equals(value) || "EDGE_CASE".equals(value)
                        ? value
                        : null)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        return types.isEmpty() ? List.of("POSITIVE", "NEGATIVE", "EDGE_CASE") : types;
    }

    private TestCaseGenerationResult deterministicTestCase(
            String type,
            String functionality,
            String marker,
            int index,
            Context context) {
        String titlePrefix = marker.isBlank() ? "" : marker + " ";
        String suffix = index > 1 ? " #" + index : "";
        String title = switch (type) {
            case "NEGATIVE" -> titlePrefix + "Отказ при проверке: " + functionality + suffix;
            case "EDGE_CASE" -> titlePrefix + "Граничный сценарий: " + functionality + suffix;
            default -> titlePrefix + "Успешный сценарий: " + functionality + suffix;
        };
        String expected = switch (type) {
            case "NEGATIVE" -> "Система не завершает операцию, сохраняет корректное состояние и показывает понятную ошибку.";
            case "EDGE_CASE" -> "Система корректно обрабатывает граничное условие без потери данных.";
            default -> "Система успешно завершает сценарий и показывает пользователю подтверждение результата.";
        };
        List<String> steps = switch (type) {
            case "NEGATIVE" -> List.of(
                    "1. Открыть функциональность: " + functionality + " -> Форма или действие доступны пользователю",
                    "2. Выполнить действие с некорректным или отклоненным условием -> Система валидирует ввод",
                    "3. Подтвердить выполнение операции -> " + expected
            );
            case "EDGE_CASE" -> List.of(
                    "1. Открыть функциональность: " + functionality + " -> Форма или действие доступны пользователю",
                    "2. Заполнить данные на границе допустимых значений -> Система принимает данные к проверке",
                    "3. Завершить сценарий -> " + expected
            );
            default -> List.of(
                    "1. Открыть функциональность: " + functionality + " -> Форма или действие доступны пользователю",
                    "2. Заполнить валидные данные -> Система принимает данные без ошибок",
                    "3. Подтвердить выполнение операции -> " + expected
            );
        };
        return TestCaseGenerationResult.full(
                title,
                type,
                "MEDIUM",
                "Сгенерировано агентом из явного запроса: " + context.requirements(),
                "Пользователь авторизован и имеет доступ к функциональности.",
                steps,
                expected,
                List.of("agent-chat", "enhanced-generation", type.toLowerCase(Locale.ROOT)),
                context.projectId()
        );
    }

    private String extractFunctionality(String requirements) {
        Matcher matcher = QUOTED_FUNCTIONALITY_PATTERN.matcher(requirements == null ? "" : requirements);
        if (matcher.find() && hasText(matcher.group(1))) {
            return matcher.group(1).trim();
        }
        String normalized = requirements == null ? "" : requirements.replaceAll("\\s+", " ").trim();
        if (normalized.length() > 120) {
            return normalized.substring(0, 120).trim();
        }
        return normalized.isBlank() ? "проверяемая функциональность" : normalized;
    }

    private String extractMarker(String requirements) {
        Matcher matcher = MARKER_PATTERN.matcher(requirements == null ? "" : requirements);
        return matcher.find() ? matcher.group() : "";
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    /**
     * Строит промпт для генерации.
     */
    private String buildGenerationPrompt(Context context) {
        StringBuilder prompt = new StringBuilder();
        prompt.append("Ты - эксперт по тестированию ПО. Твоя задача - сгенерировать тест-кейсы на основе требований.\n\n");

        prompt.append("## Требования:\n");
        prompt.append(context.requirements()).append("\n\n");

        if (context.additionalContext() != null && !context.additionalContext().isEmpty()) {
            prompt.append("## Дополнительный контекст:\n");
            prompt.append(context.additionalContext()).append("\n\n");
        }

        prompt.append("## Параметры генерации:\n");
        prompt.append("- Количество тест-кейсов: ").append(context.count()).append("\n");
        prompt.append("- Типы тестов: ").append(String.join(", ", context.testTypes())).append("\n\n");

        prompt.append("## Задача:\n");
        prompt.append("Сгенерируй тест-кейсы в формате JSON:\n");
        prompt.append("```json\n");
        prompt.append("[\n");
        prompt.append("  {\n");
        prompt.append("    \"title\": \"Название тест-кейса\",\n");
        prompt.append("    \"type\": \"POSITIVE|NEGATIVE|EDGE_CASE\",\n");
        prompt.append("    \"priority\": \"CRITICAL|HIGH|MEDIUM|LOW\",\n");
        prompt.append("    \"description\": \"Описание тест-кейса\",\n");
        prompt.append("    \"preconditions\": \"Предусловия\",\n");
        prompt.append("    \"steps\": [\n");
        prompt.append("      {\"step\": 1, \"action\": \"Действие\", \"expected\": \"Ожидаемый результат\"}\n");
        prompt.append("    ],\n");
        prompt.append("    \"expectedResult\": \"Общий ожидаемый результат\",\n");
        prompt.append("    \"tags\": [\"тег1\", \"тег2\"]\n");
        prompt.append("  }\n");
        prompt.append("]\n");
        prompt.append("```\n\n");

        prompt.append("Требования к тест-кейсам:\n");
        prompt.append("1. Каждый тест-кейс должен быть атомарным и проверять одну конкретную функцию\n");
        prompt.append("2. Шаги должны быть чёткими и воспроизводимыми\n");
        prompt.append("3. Ожидаемые результаты должны быть проверяемыми\n");
        prompt.append("4. Покрой разные сценарии: позитивные, негативные, граничные случаи\n\n");

        prompt.append("Верни только JSON массив без дополнительного текста.");

        return prompt.toString();
    }

    /**
     * Парсит сгенерированные тест-кейсы.
     */
    private List<TestCaseGenerationResult> parseGeneratedTestCases(String response, Context context) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(response);
            if (cleanedJson.isEmpty()) {
                log.warn("Не удалось извлечь JSON из ответа LLM");
                return Collections.emptyList();
            }

            JsonNode testCasesNode = testCasesNode(objectMapper.readTree(cleanedJson));
            if (testCasesNode == null || !testCasesNode.isArray()) {
                log.warn("Не удалось найти массив тест-кейсов в JSON-ответе LLM: {}", response);
                return Collections.emptyList();
            }

            List<TestCaseGenerationResult> testCases = objectMapper.convertValue(
                    normalizeTestCasesNode(testCasesNode),
                    new TypeReference<>() {
                    }
            );

            // Если есть projectId в контексте, пересоздаём тест-кейсы с projectId
            if (context.projectId() != null) {
                testCases = testCases.stream()
                        .map(tc -> TestCaseGenerationResult.full(
                                tc.title(),
                                tc.type(),
                                tc.priority(),
                                tc.description(),
                                tc.preconditions(),
                                tc.steps(),
                                tc.expectedResult(),
                                tc.tags(),
                                context.projectId()
                        ))
                        .toList();
            }

            return testCases;
        } catch (JsonProcessingException e) {
            log.error("Не удалось распарсить JSON-ответ от LLM: {}", response, e);
            return Collections.emptyList();
        }
    }

    private JsonNode testCasesNode(JsonNode root) {
        if (root == null) {
            return null;
        }
        if (root.isArray()) {
            return root;
        }
        if (!root.isObject()) {
            return null;
        }
        if (isSingleTestCaseObject((ObjectNode) root)) {
            ArrayNode array = objectMapper.createArrayNode();
            array.add(root);
            return array;
        }
        for (String field : List.of("testCases", "tests", "items", "cases")) {
            JsonNode node = root.get(field);
            if (node != null && node.isArray()) {
                return node;
            }
        }
        return null;
    }

    private boolean isSingleTestCaseObject(ObjectNode root) {
        return hasText(root, "title")
                && (root.has("steps") || hasText(root, "expectedResult") || hasText(root, "description"));
    }

    private boolean hasText(ObjectNode node, String field) {
        JsonNode value = node.get(field);
        return value != null && !value.asText("").trim().isBlank();
    }

    private JsonNode normalizeTestCasesNode(JsonNode testCasesNode) {
        if (testCasesNode == null || !testCasesNode.isArray()) {
            return testCasesNode;
        }
        ArrayNode normalized = objectMapper.createArrayNode();
        for (JsonNode item : testCasesNode) {
            if (!item.isObject()) {
                normalized.add(item);
                continue;
            }
            ObjectNode copy = item.deepCopy();
            JsonNode steps = copy.get("steps");
            if (steps != null && steps.isArray()) {
                copy.set("steps", normalizeSteps(steps));
            }
            normalized.add(copy);
        }
        return normalized;
    }

    private ArrayNode normalizeSteps(JsonNode steps) {
        ArrayNode normalized = objectMapper.createArrayNode();
        for (JsonNode step : steps) {
            if (step == null || step.isNull()) {
                continue;
            }
            if (step.isTextual()) {
                normalized.add(step.asText());
                continue;
            }
            if (step.isObject()) {
                normalized.add(formatStep(step));
                continue;
            }
            normalized.add(step.toString());
        }
        return normalized;
    }

    private String formatStep(JsonNode step) {
        String number = text(step, "step", "number", "id");
        String action = text(step, "action", "description", "name");
        String expected = text(step, "expected", "expectedResult", "result");
        String prefix = number.isBlank() ? "" : number + ". ";
        if (!action.isBlank() && !expected.isBlank()) {
            return prefix + action + " -> " + expected;
        }
        if (!action.isBlank()) {
            return prefix + action;
        }
        if (!expected.isBlank()) {
            return prefix + expected;
        }
        return step.toString();
    }

    private String text(JsonNode node, String... fields) {
        for (String field : fields) {
            JsonNode value = node.get(field);
            if (value != null && !value.isNull()) {
                String text = value.asText("").trim();
                if (!text.isBlank()) {
                    return text;
                }
            }
        }
        return "";
    }

    private Mono<List<TestCase>> persistGeneratedTestCases(
            List<TestCaseGenerationResult> testCases,
            Context context) {
        if (testCases == null || testCases.isEmpty() || context.projectId() == null) {
            return Mono.just(List.of());
        }
        if (persistenceService == null) {
            return Mono.error(new IllegalStateException("TestCasePersistenceService is not configured"));
        }

        List<TestCasePersistenceService.DetailedTestCaseData> data = testCases.stream()
                .map(this::toDetailedTestCaseData)
                .toList();

        return persistenceService.saveDetailedTestCases(
                data,
                context.projectId(),
                null,
                "test-case-generation-skill"
        );
    }

    private TestCasePersistenceService.DetailedTestCaseData toDetailedTestCaseData(TestCaseGenerationResult testCase) {
        return new TestCasePersistenceService.DetailedTestCaseData(
                firstNonBlank(testCase.title(), "Generated test case"),
                firstNonBlank(testCase.description(), testCase.title(), ""),
                TestCaseParsingUtil.parseTestType(testCase.type()),
                TestCaseParsingUtil.parsePriority(testCase.priority()),
                firstNonBlank(testCase.preconditions(), ""),
                toSteps(testCase.steps()),
                firstNonBlank(testCase.expectedResult(), ""),
                Map.of(
                        "source", "test-case-generation-agent",
                        "tags", testCase.tags() == null ? List.of() : testCase.tags()
                )
        );
    }

    private List<TestCaseStep> toSteps(List<String> steps) {
        if (steps == null || steps.isEmpty()) {
            return List.of();
        }
        List<TestCaseStep> result = new ArrayList<>();
        for (int i = 0; i < steps.size(); i++) {
            String rawStep = steps.get(i);
            if (rawStep == null || rawStep.isBlank()) {
                continue;
            }
            result.add(toStep(rawStep, i + 1));
        }
        return result;
    }

    private TestCaseStep toStep(String rawStep, int defaultOrder) {
        String text = rawStep.trim();
        int order = defaultOrder;
        Matcher matcher = STEP_PREFIX_PATTERN.matcher(text);
        if (matcher.matches()) {
            order = intOrDefault(matcher.group(1), defaultOrder);
            text = matcher.group(2).trim();
        }

        String action = text;
        String expected = null;
        int separator = text.indexOf(" -> ");
        if (separator >= 0) {
            action = text.substring(0, separator).trim();
            expected = text.substring(separator + 4).trim();
        }
        return new TestCaseStep(order, action, null, expected);
    }

    private int intOrDefault(String value, int defaultValue) {
        try {
            return Integer.parseInt(value);
        } catch (RuntimeException ignored) {
            return defaultValue;
        }
    }

    private String firstNonBlank(String... values) {
        if (values == null) {
            return "";
        }
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return "";
    }

    /**
     * Строит финальный результат.
     */
    private AgentSkillResult buildResult(List<TestCaseGenerationResult> testCases, List<TestCase> savedTestCases) {
        // Подсчет по типам
        long positiveCount = testCases.stream()
                .filter(tc -> "POSITIVE".equalsIgnoreCase(tc.type()))
                .count();
        long negativeCount = testCases.stream()
                .filter(tc -> "NEGATIVE".equalsIgnoreCase(tc.type()))
                .count();
        long edgeCaseCount = testCases.stream()
                .filter(tc -> "EDGE_CASE".equalsIgnoreCase(tc.type()))
                .count();

        // Подсчет по приоритетам
        long criticalCount = testCases.stream()
                .filter(tc -> "CRITICAL".equalsIgnoreCase(tc.priority()))
                .count();
        long highCount = testCases.stream()
                .filter(tc -> "HIGH".equalsIgnoreCase(tc.priority()))
                .count();

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("testCases", testCases);
        data.put("totalCount", testCases.size());
        data.put("positiveCount", positiveCount);
        data.put("negativeCount", negativeCount);
        data.put("edgeCaseCount", edgeCaseCount);
        data.put("criticalPriorityCount", criticalCount);
        data.put("highPriorityCount", highCount);
        data.put("summary", generateSummary(testCases.size(), positiveCount, negativeCount, edgeCaseCount));

        if (savedTestCases != null && !savedTestCases.isEmpty()) {
            data.put("testCaseIds", savedTestCases.stream()
                    .map(TestCase::getId)
                    .filter(Objects::nonNull)
                    .toList());
            data.put("statuses", savedTestCases.stream()
                    .map(TestCase::getStatus)
                    .filter(Objects::nonNull)
                    .map(Enum::name)
                    .distinct()
                    .toList());
            data.put("persistedCount", savedTestCases.size());
        }

        return AgentSkillResult.success(NAME, data);
    }

    /**
     * Генерирует сводку по результатам.
     */
    private String generateSummary(int total, long positive, long negative, long edgeCase) {
        return String.format(
                "Создано %d тест-кейсов: %d positive, %d negative, %d edge case",
                total, positive, negative, edgeCase
        );
    }

    // ==================== Context & Result ====================

    /**
     * Контекст генерации тест-кейсов.
     */
    public record Context(
            String requirements,
            List<String> testTypes,
            int count,
            String additionalContext,
            UUID projectId
    ) {
        /**
         * Создаёт контекст с требованиями.
         */
        public static Context fromRequirements(String requirements) {
            return new Context(
                    requirements,
                    List.of("POSITIVE", "NEGATIVE", "EDGE_CASE"),
                    5,
                    null,
                    null
            );
        }

        /**
         * Создаёт контекст с кастомными параметрами.
         */
        public static Context withParams(
                String requirements,
                List<String> testTypes,
                int count) {
            return new Context(requirements, testTypes, count, null, null);
        }

        /**
         * Создаёт полный контекст.
         */
        public static Context full(
                String requirements,
                List<String> testTypes,
                int count,
                String additionalContext,
                UUID projectId) {
            return new Context(requirements, testTypes, count, additionalContext, projectId);
        }

        /**
         * Добавляет дополнительный контекст.
         */
        public Context withAdditionalContext(String additionalContext) {
            return new Context(requirements, testTypes, count, additionalContext, projectId);
        }

        /**
         * Устанавливает проект.
         */
        public Context withProject(UUID projectId) {
            return new Context(requirements, testTypes, count, additionalContext, projectId);
        }
    }

}
