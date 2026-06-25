package com.svedentsov.qa.agent.knowledge.domain;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.*;
import com.svedentsov.qa.shared.exception.ProcessingException;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.prompts.PromptService;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Агент для извлечения тестовых сценариев из документации.
 * Поддерживает Gherkin-синтаксис, User Stories и Use Cases.
 * Преобразует их в структурированные тестовые сценарии.
 */
@Slf4j
@Component
@AgentMetadata(
        level = AgentLevel.L3,
        category = AgentCategory.TESTING,
        tags = {"scenarios", "gherkin", "user-stories", "test-extraction"},
        promptTemplateName = "testScenarioExtractionPrompt"
)
@RequiredArgsConstructor
public class TestScenarioExtractorAgent implements ToolAgent {

    public static final String DOCUMENT_CONTENT_KEY = "documentContent";
    public static final String DOCUMENT_TITLE_KEY = "documentTitle";
    public static final String EXTRACTION_TYPE_KEY = "extractionType"; // GHERKIN, USER_STORY, USE_CASE, AUTO
    public static final String INCLUDE_NEGATIVE_KEY = "includeNegative";

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return "test-scenario-extractor-agent";
    }

    @Override
    public String getDescription() {
        return "Извлекает тестовые сценарии из Gherkin, User Stories и Use Cases. " +
                "Автоматически определяет формат и конвертирует в структурированные тест-кейсы.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey(DOCUMENT_CONTENT_KEY);
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String documentContent = (String) context.payload().get(DOCUMENT_CONTENT_KEY);
        String documentTitle = (String) context.payload().getOrDefault(DOCUMENT_TITLE_KEY, "Untitled Document");
        String extractionType = (String) context.payload().getOrDefault(EXTRACTION_TYPE_KEY, "AUTO");
        boolean includeNegative = (Boolean) context.payload().getOrDefault(INCLUDE_NEGATIVE_KEY, true);

        log.info("TestScenarioExtractorAgent: извлечение сценариев из документа '{}' типа {}",
                documentTitle, extractionType);

        // Автоопределение типа контента
        String detectedType = "AUTO".equalsIgnoreCase(extractionType)
                ? detectContentType(documentContent)
                : extractionType;

        Map<String, Object> promptParams = Map.of(
                "documentContent", documentContent,
                "documentTitle", documentTitle,
                "extractionType", detectedType,
                "includeNegative", includeNegative
        );

        return promptService.renderAsync("testScenarioExtractionPrompt", promptParams)
                .flatMap(promptString -> llmClient.callChat(
                        new Prompt(promptString),
                        ModelCapability.BALANCED,
                        true
                ))
                .map(tuple -> parseLlmResponse(tuple.getT1()))
                .map(scenarios -> buildSuccessResult(scenarios, documentTitle, detectedType))
                .onErrorResume(e -> {
                    log.error("TestScenarioExtractorAgent: ошибка извлечения сценариев", e);
                    return Mono.just(new AgentResult(
                            getName(),
                            AgentResult.Status.FAILURE,
                            "Ошибка извлечения тестовых сценариев: " + e.getMessage(),
                            Map.of()
                    ));
                });
    }

    /**
     * Определяет тип контента документа.
     */
    private String detectContentType(String content) {
        String lowerContent = content.toLowerCase();

        // Проверка на Gherkin
        if (lowerContent.contains("feature:") ||
                lowerContent.contains("scenario:") ||
                lowerContent.contains("given ") ||
                lowerContent.contains("when ") ||
                lowerContent.contains("then ")) {
            return "GHERKIN";
        }

        // Проверка на User Story формат
        if (lowerContent.contains("as a ") ||
                lowerContent.contains("i want to ") ||
                lowerContent.contains("so that ") ||
                lowerContent.contains("как ") && lowerContent.contains("хочу ")) {
            return "USER_STORY";
        }

        // Проверка на Use Case формат
        if (lowerContent.contains("actor:") ||
                lowerContent.contains("precondition:") ||
                lowerContent.contains("main flow:") ||
                lowerContent.contains("alternative flow:")) {
            return "USE_CASE";
        }

        // По умолчанию - общий анализ
        return "GENERAL";
    }

    /**
     * Парсит ответ LLM в список тестовых сценариев.
     */
    private List<TestScenario> parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            if (cleanedJson.isEmpty()) {
                log.warn("Не удалось извлечь JSON из ответа LLM. Ответ: {}", jsonResponse);
                return Collections.emptyList();
            }
            JsonNode root = objectMapper.readTree(cleanedJson);
            JsonNode scenariosNode = root;
            if (root.isObject()) {
                for (String fieldName : List.of("scenarios", "testScenarios", "test_scenarios", "items")) {
                    JsonNode candidate = root.get(fieldName);
                    if (candidate != null && candidate.isArray()) {
                        scenariosNode = candidate;
                        break;
                    }
                }
            }
            if (!scenariosNode.isArray()) {
                throw new ProcessingException("LLM JSON для тестовых сценариев должен быть массивом или объектом со списком scenarios.");
            }
            return objectMapper.convertValue(scenariosNode, new TypeReference<>() {
            });
        } catch (JsonProcessingException e) {
            log.error("Не удалось распарсить JSON-ответ от LLM: {}", jsonResponse, e);
            throw new ProcessingException("LLM вернула невалидный JSON для тестовых сценариев.", e);
        }
    }

    /**
     * Строит успешный результат выполнения агента.
     */
    private AgentResult buildSuccessResult(List<TestScenario> scenarios, String documentTitle, String detectedType) {
        // Подсчет по типам
        long positiveCount = scenarios.stream()
                .filter(s -> "POSITIVE".equalsIgnoreCase(s.type()))
                .count();
        long negativeCount = scenarios.stream()
                .filter(s -> "NEGATIVE".equalsIgnoreCase(s.type()))
                .count();
        long edgeCaseCount = scenarios.stream()
                .filter(s -> "EDGE_CASE".equalsIgnoreCase(s.type()))
                .count();

        String summary = String.format(
                "Извлечено %d тестовых сценариев из документа '%s' (тип: %s): %d позитивных, %d негативных, %d граничных",
                scenarios.size(), documentTitle, detectedType, positiveCount, negativeCount, edgeCaseCount);

        log.info(summary);

        return new AgentResult(
                getName(),
                AgentResult.Status.SUCCESS,
                summary,
                Map.of(
                        "scenarios", scenarios,
                        "count", scenarios.size(),
                        "positiveCount", positiveCount,
                        "negativeCount", negativeCount,
                        "edgeCaseCount", edgeCaseCount,
                        "detectedType", detectedType,
                        "sourceDocument", documentTitle
                )
        );
    }

    /**
     * Модель тестового сценария.
     */
    public record TestScenario(
            String id,
            String title,
            String description,
            String type,           // POSITIVE, NEGATIVE, EDGE_CASE
            String priority,       // HIGH, MEDIUM, LOW
            List<String> preconditions,
            List<String> steps,
            String expectedResult,
            List<String> tags,
            String sourceReference // Ссылка на исходный элемент (Scenario, User Story и т.д.)
    ) {
        /**
         * Создает сценарий с минимальными данными.
         */
        public static TestScenario simple(String id, String title, String type, String expectedResult) {
            return new TestScenario(
                    id,
                    title,
                    title,
                    type,
                    "MEDIUM",
                    List.of(),
                    List.of(),
                    expectedResult,
                    List.of(),
                    null
            );
        }
    }
}
