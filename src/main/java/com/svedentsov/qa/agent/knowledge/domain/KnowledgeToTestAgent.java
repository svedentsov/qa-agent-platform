package com.svedentsov.qa.agent.knowledge.domain;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.agent.*;
import com.svedentsov.qa.agent.testanalysis.model.TestCase;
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
 * Специализированный агент для генерации тест-кейсов из документации Knowledge Base.
 * Анализирует документацию, извлекает требования и генерирует структурированные тесты.
 */
@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L3, category = AgentCategory.TESTING, tags = {"knowledge", "test-generation", "documentation"})
@RequiredArgsConstructor
public class KnowledgeToTestAgent implements ToolAgent {

    public static final String DOCUMENT_CONTENT_KEY = "documentContent";
    public static final String DOCUMENT_TITLE_KEY = "documentTitle";
    public static final String DOCUMENT_TYPE_KEY = "documentType";
    public static final String TEST_TYPES_KEY = "testTypes";
    public static final String COUNT_KEY = "count";
    public static final String PROJECT_ID_KEY = "projectId";
    public static final String KNOWLEDGE_PAGE_ID_KEY = "knowledgePageId";

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return "knowledge-to-test-agent";
    }

    @Override
    public String getDescription() {
        return "Анализирует документацию из Knowledge Base и генерирует структурированные тест-кейсы. " +
                "Поддерживает различные типы документов: требования, API спецификации, user stories.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey(DOCUMENT_CONTENT_KEY);
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String documentContent = (String) context.payload().get(DOCUMENT_CONTENT_KEY);
        String documentTitle = (String) context.payload().getOrDefault(DOCUMENT_TITLE_KEY, "Untitled Document");
        String documentType = (String) context.payload().getOrDefault(DOCUMENT_TYPE_KEY, "REQUIREMENTS");

        @SuppressWarnings("unchecked")
        List<String> testTypes = (List<String>) context.payload().getOrDefault(
                TEST_TYPES_KEY, List.of("POSITIVE", "NEGATIVE", "EDGE_CASE"));

        int count = ((Number) context.payload().getOrDefault(COUNT_KEY, 5)).intValue();

        log.info("KnowledgeToTestAgent: генерация тестов из документа '{}' типа {}",
                documentTitle, documentType);

        // Выбираем промпт в зависимости от типа документа
        String promptTemplate = selectPromptTemplate(documentType);

        Map<String, Object> promptParams = Map.of(
                "documentContent", documentContent,
                "documentTitle", documentTitle,
                "documentType", documentType,
                "testTypes", String.join(", ", testTypes),
                "count", count
        );

        return promptService.renderAsync(promptTemplate, promptParams)
                .flatMap(promptString -> llmClient.callChat(
                        new Prompt(promptString),
                        ModelCapability.BALANCED,
                        true
                ))
                .map(tuple -> parseLlmResponse(tuple.getT1()))
                .map(testCases -> buildSuccessResult(testCases, documentTitle))
                .onErrorResume(e -> {
                    log.error("KnowledgeToTestAgent: ошибка генерации", e);
                    return Mono.just(new AgentResult(
                            getName(),
                            AgentResult.Status.FAILURE,
                            "Ошибка генерации тестов из документации: " + e.getMessage(),
                            Map.of()
                    ));
                });
    }

    /**
     * Выбирает шаблон промпта в зависимости от типа документа.
     */
    private String selectPromptTemplate(String documentType) {
        return switch (documentType.toUpperCase()) {
            case "API_SPEC", "OPENAPI" -> "apiSpecToTestPrompt";
            case "USER_STORY", "USERSTORY" -> "userStoryToTestPrompt";
            case "GHERKIN" -> "gherkinToTestPrompt";
            default -> "knowledgeToTestPrompt";
        };
    }

    /**
     * Парсит ответ LLM в список тест-кейсов.
     */
    private List<TestCase> parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            if (cleanedJson.isEmpty()) {
                log.warn("Не удалось извлечь JSON из ответа LLM. Ответ: {}", jsonResponse);
                return Collections.emptyList();
            }
            JsonNode root = objectMapper.readTree(cleanedJson);
            if (root.isArray()) {
                return convertTestCases(root);
            }
            if (root.isObject()) {
                for (String fieldName : List.of("testCases", "tests", "items", "cases")) {
                    JsonNode candidate = root.get(fieldName);
                    if (candidate != null && candidate.isArray()) {
                        return convertTestCases(candidate);
                    }
                }
                return convertTestCases(objectMapper.createArrayNode().add(normalizeTestCaseNode(root)));
            }
            throw new ProcessingException("KnowledgeToTestAgent LLM JSON must be an array or object.");
        } catch (JsonProcessingException e) {
            log.error("Не удалось распарсить JSON-ответ от LLM: {}", jsonResponse, e);
            throw new ProcessingException("LLM вернула невалидный JSON для тест-кейсов.", e);
        }
    }

    /**
     * Строит успешный результат выполнения агента.
     */
    private List<TestCase> convertTestCases(JsonNode testCasesNode) {
        ArrayNode normalizedCases = objectMapper.createArrayNode();
        testCasesNode.forEach(testCaseNode -> normalizedCases.add(normalizeTestCaseNode(testCaseNode)));
        return objectMapper.convertValue(normalizedCases, new TypeReference<>() {
        });
    }

    private JsonNode normalizeTestCaseNode(JsonNode testCaseNode) {
        if (!testCaseNode.isObject()) {
            return testCaseNode;
        }
        ObjectNode objectNode = (ObjectNode) testCaseNode;
        JsonNode stepsNode = objectNode.get("steps");
        if (stepsNode == null || !stepsNode.isArray()) {
            return objectNode;
        }
        ArrayNode normalizedSteps = objectMapper.createArrayNode();
        stepsNode.forEach(stepNode -> {
            if (stepNode.isTextual()) {
                normalizedSteps.add(stepNode.asText());
                return;
            }
            String step = readText(stepNode, "step");
            String testData = readText(stepNode, "testData");
            String expectedResult = readText(stepNode, "expectedResult");
            StringBuilder line = new StringBuilder(step.isBlank() ? stepNode.toString() : step);
            if (!testData.isBlank()) {
                line.append(" | Test data: ").append(testData);
            }
            if (!expectedResult.isBlank()) {
                line.append(" | Expected: ").append(expectedResult);
            }
            normalizedSteps.add(line.toString());
        });
        objectNode.set("steps", normalizedSteps);
        return objectNode;
    }

    private String readText(JsonNode node, String fieldName) {
        JsonNode value = node.get(fieldName);
        if (value == null || value.isNull()) {
            return "";
        }
        return value.isTextual() ? value.asText() : value.toString();
    }

    private AgentResult buildSuccessResult(List<TestCase> testCases, String documentTitle) {
        // Подсчет по типам
        long positiveCount = testCases.stream()
                .filter(tc -> "POSITIVE".equalsIgnoreCase(tc.type()))
                .count();
        long negativeCount = testCases.stream()
                .filter(tc -> "NEGATIVE".equalsIgnoreCase(tc.type()))
                .count();
        long edgeCount = testCases.stream()
                .filter(tc -> "EDGE_CASE".equalsIgnoreCase(tc.type()))
                .count();

        String summary = String.format(
                "Сгенерировано %d тест-кейсов из документа '%s': %d positive, %d negative, %d edge case",
                testCases.size(), documentTitle, positiveCount, negativeCount, edgeCount);

        log.info(summary);

        return new AgentResult(
                getName(),
                AgentResult.Status.SUCCESS,
                summary,
                Map.of(
                        "testCases", testCases,
                        "count", testCases.size(),
                        "positiveCount", positiveCount,
                        "negativeCount", negativeCount,
                        "edgeCaseCount", edgeCount,
                        "sourceDocument", documentTitle
                )
        );
    }
}
