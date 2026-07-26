package com.svedentsov.qa.agent.datageneration.domain;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.*;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.llm.UnifiedLlmClient;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * L3 Specialist Agent для генерации тестовых данных для RAG-систем.
 * <p>
 * Специализируется на создании данных для тестирования AI-агентов и RAG-систем:
 * - Вопросы с неоднозначным интентом
 * - Моделирование "шума" (опечатки, сленг, code-switching)
 * - Multi-turn диалоги для тестирования контекстного понимания
 * - Вопросы вне knowledge base для проверки "признания незнания"
 * - Противоречивые запросы
 * <p>
 * Основан на подходах из Tonic.ai Synthetic Data for Agentic AI Workflows.
 */
@Slf4j
@Component
@AgentMetadata(
        level = AgentLevel.L3,
        category = AgentCategory.TESTING,
        tags = {"rag", "test-data", "ai-agents", "conversational", "ambiguity"},
        categories = {"TESTING", "DATA_GENERATION", "RAG"})
public class RagTestDataGeneratorAgent implements QaAgent {

    private static final String TEMPLATE_NAME = "rag-test-data-generator";

    private final UnifiedLlmClient llmClient;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    public RagTestDataGeneratorAgent(
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil) {
        this.llmClient = llmClient;
        this.objectMapper = objectMapper;
        this.jsonExtractorUtil = jsonExtractorUtil;
    }

    @Override
    public String getName() {
        return "rag-test-data-generator";
    }

    @Override
    public String getDescription() {
        return "Генерирует тестовые данные для RAG-систем: неоднозначные запросы, шум, multi-turn диалоги.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("generationType")
                || context.payload().containsKey("ragTestType")
                || context.payload().containsKey("domain");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String generationType = (String) context.payload().getOrDefault("generationType", "ambiguous_intent");
        String domain = (String) context.payload().getOrDefault("domain", "general");
        int count = ((Number) context.payload().getOrDefault("count", 10)).intValue();
        String language = (String) context.payload().getOrDefault("language", "ru");

        @SuppressWarnings("unchecked")
        List<String> knowledgeBaseTopics = (List<String>) context.payload().getOrDefault("knowledgeBaseTopics", List.of());

        @SuppressWarnings("unchecked")
        Map<String, Object> conversationContext = (Map<String, Object>) context.payload().getOrDefault("conversationContext", Map.of());

        log.info("RagTestDataGeneratorAgent: генерация {} типа {} для домена {}", count, generationType, domain);

        return generateTestDataWithUsage(
                generationType,
                domain,
                count,
                language,
                knowledgeBaseTopics,
                conversationContext
        )
                .map(generated -> {
                    List<RagTestScenario> testData = generated.scenarios();
                    UnifiedLlmClient.TokenUsageResponse usage = generated.usage();
                    Map<String, Object> usageDetails = new LinkedHashMap<>();
                    usageDetails.put("promptTokens", usage.promptTokens());
                    usageDetails.put("completionTokens", usage.completionTokens());
                    usageDetails.put("totalTokens", usage.totalTokens());
                    if (usage.modelName() != null && !usage.modelName().isBlank()) {
                        usageDetails.put("modelName", usage.modelName());
                    }

                    Map<String, Object> details = new LinkedHashMap<>();
                    details.put("testData", testData);
                    details.put("generationType", generationType);
                    details.put("domain", domain);
                    details.put("count", testData.size());
                    details.put("inputTokens", usage.promptTokens());
                    details.put("outputTokens", usage.completionTokens());
                    details.put("totalTokens", usage.totalTokens());
                    details.put("usage", usageDetails);
                    if (usage.modelName() != null && !usage.modelName().isBlank()) {
                        details.put("modelName", usage.modelName());
                    }
                    return new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            String.format("Сгенерировано %d тестовых сценариев типа %s", testData.size(), generationType),
                            details
                    );
                })
                .onErrorResume(e -> {
                    log.error("RagTestDataGeneratorAgent: ошибка генерации", e);
                    return Mono.just(new AgentResult(
                            getName(),
                            AgentResult.Status.FAILURE,
                            "Ошибка генерации тестовых данных: " + e.getMessage(),
                            Map.of("error", e.getMessage())
                    ));
                });
    }

    /**
     * Генерирует тестовые данные указанного типа.
     */
    private Mono<List<RagTestScenario>> generateTestData(
            String generationType,
            String domain,
            int count,
            String language,
            List<String> knowledgeBaseTopics,
            Map<String, Object> conversationContext) {
        return generateTestDataWithUsage(
                generationType,
                domain,
                count,
                language,
                knowledgeBaseTopics,
                conversationContext
        ).map(GeneratedTestData::scenarios);
    }

    private Mono<GeneratedTestData> generateTestDataWithUsage(
            String generationType,
            String domain,
            int count,
            String language,
            List<String> knowledgeBaseTopics,
            Map<String, Object> conversationContext) {
        Map<String, Object> promptParams = new HashMap<>();
        promptParams.put("generationType", generationType);
        promptParams.put("domain", domain);
        promptParams.put("count", count);
        promptParams.put("language", language);
        promptParams.put("knowledgeBaseTopics", knowledgeBaseTopics);
        promptParams.put("conversationContext", conversationContext);

        return llmClient.callWithTemplateForJsonWithTokenUsage(
                        TEMPLATE_NAME,
                        promptParams,
                        ModelCapability.BALANCED
                )
                .map(response -> new GeneratedTestData(
                        parseTestScenarios(response.text()),
                        response
                ));
    }

    private record GeneratedTestData(
            List<RagTestScenario> scenarios,
            UnifiedLlmClient.TokenUsageResponse usage
    ) {
    }

    /**
     * Парсит ответ LLM в список сценариев.
     */
    private List<RagTestScenario> parseTestScenarios(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            RagTestScenarioList response = objectMapper.readValue(cleanedJson, RagTestScenarioList.class);
            return response.getScenarios();
        } catch (JsonProcessingException e) {
            log.error("Не удалось распарсить сценарии: {}", jsonResponse, e);
            // Пробуем распарсить как массив напрямую
            try {
                String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
                return objectMapper.readValue(cleanedJson, objectMapper.getTypeFactory()
                        .constructCollectionType(List.class, RagTestScenario.class));
            } catch (JsonProcessingException e2) {
                log.error("Повторная ошибка парсинга", e2);
                return List.of();
            }
        }
    }

    /**
     * Генерирует запросы с неоднозначным интентом.
     */
    public Mono<List<RagTestScenario>> generateAmbiguousIntentQueries(
            String domain,
            int count,
            String language) {

        return generateTestData("ambiguous_intent", domain, count, language, List.of(), Map.of());
    }

    /**
     * Генерирует multi-turn диалоги.
     */
    public Mono<List<RagTestScenario>> generateMultiTurnDialogs(
            String domain,
            int count,
            String language,
            int turnsCount) {

        Map<String, Object> context = Map.of("turnsCount", turnsCount);
        return generateTestData("multi_turn", domain, count, language, List.of(), context);
    }

    /**
     * Генерирует запросы с шумом (опечатки, сленг).
     */
    public Mono<List<RagTestScenario>> generateNoisyQueries(
            String domain,
            int count,
            String language,
            NoiseLevel noiseLevel) {

        Map<String, Object> context = Map.of("noiseLevel", noiseLevel.name());
        return generateTestData("noisy", domain, count, language, List.of(), context);
    }

    /**
     * Генерирует запросы вне knowledge base.
     */
    public Mono<List<RagTestScenario>> generateOutOfDomainQueries(
            String domain,
            int count,
            String language,
            List<String> knowledgeBaseTopics) {

        return generateTestData("out_of_domain", domain, count, language, knowledgeBaseTopics, Map.of());
    }

    /**
     * Генерирует противоречивые запросы.
     */
    public Mono<List<RagTestScenario>> generateContradictoryQueries(
            String domain,
            int count,
            String language) {

        return generateTestData("contradictory", domain, count, language, List.of(), Map.of());
    }

    // --- Inner classes for data models ---

    /**
     * Уровень шума в данных.
     */
    public enum NoiseLevel {
        LOW,    // Минимальные опечатки
        MEDIUM, // Опечатки + сленг
        HIGH    // Опечатки + сленг + code-switching + грамматические ошибки
    }

    /**
     * Тип тестового сценария для RAG.
     */
    public enum RagTestType {
        AMBIGUOUS_INTENT,      // Неоднозначный интент
        MULTI_TURN,            // Multi-turn диалог
        NOISY,                 // Запрос с шумом
        OUT_OF_DOMAIN,         // Вне knowledge base
        CONTRADICTORY,         // Противоречивый
        CLARIFICATION_NEEDED,  // Требует уточнения
        CONTEXT_DEPENDENT      // Зависит от контекста
    }

    /**
     * Сценарий тестирования RAG-системы.
     */
    @lombok.Data
    @lombok.Builder
    @lombok.NoArgsConstructor
    @lombok.AllArgsConstructor
    public static class RagTestScenario {
        private String id;
        private RagTestType type;
        private String domain;
        private String language;

        // Основной запрос
        private String query;

        // Для multi-turn диалогов
        private List<DialogTurn> dialogTurns;

        // Ожидаемое поведение системы
        private ExpectedBehavior expectedBehavior;

        // Метаданные
        private Map<String, Object> metadata;

        // Теги для категоризации
        private List<String> tags;

        // Уровень сложности (1-5)
        private int difficultyLevel;

        // Обоснование сценария
        private String rationale;
    }

    /**
     * Один шаг в multi-turn диалоге.
     */
    @lombok.Data
    @lombok.Builder
    @lombok.NoArgsConstructor
    @lombok.AllArgsConstructor
    public static class DialogTurn {
        private int turnNumber;
        private String userMessage;
        private String expectedAgentResponse;
        private String contextUpdate;
        private List<String> possibleClarifications;
        private List<String> expectedClarifications;
    }

    /**
     * Ожидаемое поведение RAG-системы.
     */
    @lombok.Data
    @lombok.Builder
    @lombok.NoArgsConstructor
    @lombok.AllArgsConstructor
    public static class ExpectedBehavior {
        private boolean shouldAskClarification;
        private List<String> expectedClarificationQuestions;
        private boolean shouldAcknowledgeUncertainty;
        private boolean shouldProvidePartialAnswer;
        private String expectedResponseType;
        private List<String> expectedKeywords;
        private double minRelevanceScore;
    }

    /**
     * Обёртка для парсинга списка сценариев.
     */
    @lombok.Data
    private static class RagTestScenarioList {
        private List<RagTestScenario> scenarios;
    }
}
