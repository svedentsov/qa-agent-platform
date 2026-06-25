package com.svedentsov.qa.agent.datageneration.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.*;
import com.svedentsov.qa.agent.datageneration.model.ConversationalDataSession;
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
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * L3 Specialist Agent для связывания тест-кейсов с тестовыми данными.
 * <p>
 * Анализирует тест-кейс и предлагает подходящие тестовые данные:
 * - Анализ полей и требований тест-кейса
 * - Подбор существующих датасетов
 * - Генерация новых данных при необходимости
 * - Создание data-driven вариаций тест-кейса
 */
@Slf4j
@Component
@AgentMetadata(
        level = AgentLevel.L3,
        category = AgentCategory.TESTING,
        tags = {"test-data", "binding", "test-case", "data-driven"},
        categories = {"TESTING", "DATA_GENERATION"})
public class TestDataBindingAgent implements QaAgent {

    private static final String BINDING_TEMPLATE = "test-data-binding";

    private final UnifiedLlmClient llmClient;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;
    private final TestDataConversationalAgent conversationalAgent;

    public TestDataBindingAgent(
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            TestDataConversationalAgent conversationalAgent) {
        this.llmClient = llmClient;
        this.objectMapper = objectMapper;
        this.jsonExtractorUtil = jsonExtractorUtil;
        this.conversationalAgent = conversationalAgent;
    }

    @Override
    public String getName() {
        return "test-data-binding";
    }

    @Override
    public String getDescription() {
        return "Связывает тест-кейсы с подходящими тестовыми данными для data-driven тестирования.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("testCaseId")
                || context.payload().containsKey("testCase");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        UUID testCaseId = parseUuid(context.payload().get("testCaseId"));
        Map<String, Object> testCase = (Map<String, Object>) context.payload().get("testCase");
        List<Map<String, Object>> existingDatasets =
                (List<Map<String, Object>>) context.payload().getOrDefault("existingDatasets", List.of());

        log.info("TestDataBindingAgent: анализ тест-кейса {}", testCaseId);

        return analyzeAndBind(testCaseId, testCase, existingDatasets)
                .map(binding -> {
                    Map<String, Object> details = new LinkedHashMap<>();
                    details.put("binding", binding);
                    if (testCaseId != null) {
                        details.put("testCaseId", testCaseId);
                    }
                    return new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            binding.getSummary(),
                            details
                    );
                })
                .onErrorResume(e -> {
                    log.error("TestDataBindingAgent: ошибка связывания", e);
                    return Mono.just(new AgentResult(
                            getName(),
                            AgentResult.Status.FAILURE,
                            "Ошибка связывания: " + e.getMessage(),
                            Map.of("error", e.getMessage())
                    ));
                });
    }

    private UUID parseUuid(Object value) {
        if (value instanceof UUID uuid) {
            return uuid;
        }
        if (value instanceof String stringValue && !stringValue.isBlank()) {
            return UUID.fromString(stringValue);
        }
        return null;
    }

    /**
     * Анализирует тест-кейс и создаёт привязку к данным.
     */
    private Mono<DataBinding> analyzeAndBind(
            UUID testCaseId,
            Map<String, Object> testCase,
            List<Map<String, Object>> existingDatasets) {

        Map<String, Object> promptParams = new HashMap<>();
        promptParams.put("testCase", toJson(testCase != null ? testCase : Map.of()));
        promptParams.put("existingDatasets", existingDatasets == null || existingDatasets.isEmpty()
                ? ""
                : toJson(existingDatasets));

        return llmClient.callWithTemplateForJson(BINDING_TEMPLATE, promptParams, ModelCapability.BALANCED)
                .map(this::parseBindingResponse)
                .map(response -> buildDataBinding(testCaseId, testCase, response));
    }

    /**
     * Парсит ответ LLM.
     */
    private Map<String, Object> parseBindingResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            return objectMapper.readValue(cleanedJson, new TypeReference<>() {
            });
        } catch (JsonProcessingException e) {
            log.error("Не удалось распарсить ответ LLM: {}", jsonResponse, e);
            return Map.of("error", e.getMessage());
        }
    }

    /**
     * Строит объект привязки данных.
     */
    private DataBinding buildDataBinding(
            UUID testCaseId,
            Map<String, Object> testCase,
            Map<String, Object> response) {

        return DataBinding.builder()
                .bindingId(UUID.randomUUID())
                .testCaseId(testCaseId)
                .requiredFields(extractRequiredFields(response))
                .suggestedDatasets(extractSuggestedDatasets(response))
                .dataVariations(extractDataVariations(response))
                .generationNeeded(isGenerationNeeded(response))
                .summary(buildSummary(response))
                .build();
    }

    /**
     * Извлекает обязательные поля из ответа.
     */
    @SuppressWarnings("unchecked")
    private List<FieldRequirement> extractRequiredFields(Map<String, Object> response) {
        List<Map<String, Object>> fields = (List<Map<String, Object>>) response.get("requiredFields");
        if (fields == null) return List.of();

        return fields.stream()
                .map(f -> FieldRequirement.builder()
                        .name((String) f.get("name"))
                        .type((String) f.get("type"))
                        .constraints((String) f.get("constraints"))
                        .source(parseDataSource(f.get("source")))
                        .build())
                .collect(Collectors.toList());
    }

    /**
     * Извлекает предложенные датасеты.
     */
    @SuppressWarnings("unchecked")
    private List<DatasetReference> extractSuggestedDatasets(Map<String, Object> response) {
        List<Map<String, Object>> datasets = (List<Map<String, Object>>) response.get("suggestedDatasets");
        if (datasets == null) return List.of();

        return datasets.stream()
                .map(d -> DatasetReference.builder()
                        .datasetId(parseUuidOrRandom(d.get("datasetId")))
                        .name((String) d.get("name"))
                        .relevanceScore(((Number) d.getOrDefault("relevanceScore", 0.0)).doubleValue())
                        .matchingFields((List<String>) d.getOrDefault("matchingFields", List.of()))
                        .build())
                .collect(Collectors.toList());
    }

    /**
     * Извлекает вариации данных.
     */
    @SuppressWarnings("unchecked")
    private List<DataVariation> extractDataVariations(Map<String, Object> response) {
        List<Map<String, Object>> variations = (List<Map<String, Object>>) response.get("dataVariations");
        if (variations == null) return List.of();

        return variations.stream()
                .map(v -> DataVariation.builder()
                        .name((String) v.get("name"))
                        .type(parseVariationType(v.get("type")))
                        .data((Map<String, Object>) v.get("data"))
                        .description((String) v.get("description"))
                        .build())
                .collect(Collectors.toList());
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            log.warn("TestDataBindingAgent: не удалось сериализовать параметры промпта", e);
            return "{}";
        }
    }

    private FieldRequirement.DataSource parseDataSource(Object value) {
        if (value == null) {
            return FieldRequirement.DataSource.GENERATE;
        }
        try {
            return FieldRequirement.DataSource.valueOf(String.valueOf(value).trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            return FieldRequirement.DataSource.GENERATE;
        }
    }

    private UUID parseUuidOrRandom(Object value) {
        try {
            return value == null ? UUID.randomUUID() : UUID.fromString(String.valueOf(value));
        } catch (IllegalArgumentException e) {
            return UUID.randomUUID();
        }
    }

    private DataVariationType parseVariationType(Object value) {
        if (value == null) {
            return DataVariationType.POSITIVE;
        }
        try {
            return DataVariationType.valueOf(String.valueOf(value).trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            return DataVariationType.POSITIVE;
        }
    }

    private boolean isGenerationNeeded(Map<String, Object> response) {
        return Boolean.TRUE.equals(response.get("generationNeeded"));
    }

    private String buildSummary(Map<String, Object> response) {
        return (String) response.getOrDefault("summary", "Привязка данных выполнена");
    }

    /**
     * Генерирует данные для тест-кейса.
     */
    public Mono<AgentResult> generateDataForTestCase(
            UUID testCaseId,
            Map<String, Object> testCase,
            int variationCount) {

        return analyzeAndBind(testCaseId, testCase, List.of())
                .flatMap(binding -> {
                    if (!binding.isGenerationNeeded()) {
                        return Mono.just(new AgentResult(
                                getName(),
                                AgentResult.Status.SUCCESS,
                                "Существующие датасеты подходят",
                                Map.of("binding", binding)
                        ));
                    }

                    // Генерируем данные через конверсационный агент
                    return generateTestData(binding, variationCount)
                            .map(data -> new AgentResult(
                                    getName(),
                                    AgentResult.Status.SUCCESS,
                                    String.format("Сгенерировано %d вариаций данных", data.size()),
                                    Map.of(
                                            "binding", binding,
                                            "generatedData", data
                                    )
                            ));
                });
    }

    /**
     * Генерирует тестовые данные на основе требований.
     */
    private Mono<List<Map<String, Object>>> generateTestData(
            DataBinding binding,
            int count) {

        // Строим описание для генерации
        StringBuilder description = new StringBuilder();
        description.append("Сгенерируй тестовые данные для тест-кейса.\n");
        description.append("Требуемые поля:\n");

        for (FieldRequirement field : binding.getRequiredFields()) {
            description.append(String.format("- %s (%s): %s\n",
                    field.getName(),
                    field.getType(),
                    field.getConstraints() != null ? field.getConstraints() : "без ограничений"));
        }

        // Создаём сессию генерации
        AgentContext context = AgentContext.builder()
                .payload(Map.of(
                        "userMessage", description.toString(),
                        "userId", 0L
                ))
                .build();

        return conversationalAgent.execute(context)
                .flatMap(result -> {
                    if (result.status() == AgentResult.Status.SUCCESS) {
                        Map<String, Object> data = result.data();
                        ConversationalDataSession session = (ConversationalDataSession) data.get("session");
                        if (session != null && session.isReadyForGeneration()) {
                            return conversationalAgent.generateFullDataset(session)
                                    .map(genResult -> {
                                        if (genResult.status() == AgentResult.Status.SUCCESS) {
                                            @SuppressWarnings("unchecked")
                                            List<Map<String, Object>> generatedData =
                                                    (List<Map<String, Object>>) genResult.data().get("data");
                                            return generatedData != null ? generatedData : List.<Map<String, Object>>of();
                                        }
                                        return List.<Map<String, Object>>of();
                                    });
                        }
                    }
                    return Mono.just(List.<Map<String, Object>>of());
                });
    }

    // ==================== Data Classes ====================

    @lombok.Data
    @lombok.Builder
    @lombok.NoArgsConstructor
    @lombok.AllArgsConstructor
    public static class DataBinding {
        private UUID bindingId;
        private UUID testCaseId;
        private List<FieldRequirement> requiredFields;
        private List<DatasetReference> suggestedDatasets;
        private List<DataVariation> dataVariations;
        private boolean generationNeeded;
        private String summary;
    }

    @lombok.Data
    @lombok.Builder
    @lombok.NoArgsConstructor
    @lombok.AllArgsConstructor
    public static class FieldRequirement {
        private String name;
        private String type;
        private String constraints;
        private DataSource source;

        public enum DataSource {
            EXISTING,
            GENERATE,
            MANUAL
        }
    }

    @lombok.Data
    @lombok.Builder
    @lombok.NoArgsConstructor
    @lombok.AllArgsConstructor
    public static class DatasetReference {
        private UUID datasetId;
        private String name;
        private double relevanceScore;
        private List<String> matchingFields;
    }

    @lombok.Data
    @lombok.Builder
    @lombok.NoArgsConstructor
    @lombok.AllArgsConstructor
    public static class DataVariation {
        private String name;
        private DataVariationType type;
        private Map<String, Object> data;
        private String description;
    }

    public enum DataVariationType {
        POSITIVE,
        NEGATIVE,
        BOUNDARY,
        EDGE_CASE
    }
}
