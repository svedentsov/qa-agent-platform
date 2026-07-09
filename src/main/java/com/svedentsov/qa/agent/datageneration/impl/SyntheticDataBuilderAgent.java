package com.svedentsov.qa.agent.datageneration.impl;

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

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L2, category = AgentCategory.DATA, tags = {"synthetic-data", "mock", "json", "test-data"})
@RequiredArgsConstructor
public class SyntheticDataBuilderAgent implements ToolAgent {

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return "synthetic-data-builder";
    }

    @Override
    public String getDescription() {
        return "Генерирует реалистичные моковые данные в формате JSON на основе определения Java-класса.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("classDefinition") && context.payload().containsKey("count");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String classDefinition = String.valueOf(context.payload().get("classDefinition"));
        int count = requestedCount(context.payload().get("count"));

        log.info("SyntheticDataBuilderAgent: запуск генерации {} мок-объектов.", count);

        return promptService.renderAsync("syntheticDataBuilderPrompt", Map.of(
                        "classDefinition", classDefinition,
                        "count", count
                )).flatMap(promptString -> {
                    return llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true);
                }).map(tuple -> normalizeRecordCount(parseLlmResponse(tuple.getT1()), count))
                .map(mockData -> new AgentResult(
                        getName(),
                        AgentResult.Status.SUCCESS,
                        String.format("Успешно сгенерировано %d мок-объектов.", mockData.size()),
                        Map.of("mockData", mockData)
                ));
    }

    private List<Map<String, Object>> parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            if (cleanedJson.isEmpty()) {
                log.warn("Не удалось извлечь JSON из ответа LLM. Ответ: {}", jsonResponse);
                return Collections.emptyList();
            }
            JsonNode root = objectMapper.readTree(cleanedJson);
            if (root.isArray()) {
                return objectMapper.convertValue(root, new TypeReference<>() {
                });
            }
            if (root.isObject()) {
                for (String fieldName : List.of("mockData", "syntheticData", "data", "records", "items", "objects", "users")) {
                    JsonNode candidate = root.get(fieldName);
                    if (candidate != null && candidate.isArray()) {
                        return objectMapper.convertValue(candidate, new TypeReference<>() {
                        });
                    }
                }
                Map<String, Object> singleRecord = objectMapper.convertValue(root, new TypeReference<>() {
                });
                return List.of(singleRecord);
            }
            throw new ProcessingException("LLM JSON для SyntheticData должен быть массивом или объектом.");
        } catch (JsonProcessingException e) {
            log.error("Не удалось распарсить JSON-ответ от LLM для SyntheticData: {}", jsonResponse, e);
            throw new ProcessingException("LLM вернула невалидный JSON для SyntheticData.", e);
        }
    }

    private int requestedCount(Object rawCount) {
        if (rawCount instanceof Number number) {
            return Math.max(0, number.intValue());
        }
        if (rawCount instanceof String text) {
            try {
                return Math.max(0, Integer.parseInt(text.trim()));
            } catch (NumberFormatException e) {
                throw new ProcessingException("count must be an integer.", e);
            }
        }
        throw new ProcessingException("count must be an integer.");
    }

    private List<Map<String, Object>> normalizeRecordCount(List<Map<String, Object>> mockData, int requestedCount) {
        if (requestedCount <= 0) {
            return List.of();
        }
        if (mockData == null || mockData.isEmpty()) {
            return List.of();
        }
        List<Map<String, Object>> normalized = new ArrayList<>(requestedCount);
        int directCount = Math.min(mockData.size(), requestedCount);
        for (int i = 0; i < directCount; i++) {
            normalized.add(new LinkedHashMap<>(mockData.get(i)));
        }
        while (normalized.size() < requestedCount) {
            Map<String, Object> variant = new LinkedHashMap<>(mockData.get(normalized.size() % mockData.size()));
            mutateGeneratedVariant(variant, normalized.size() + 1);
            normalized.add(variant);
        }
        return normalized;
    }

    private void mutateGeneratedVariant(Map<String, Object> record, int oneBasedIndex) {
        record.replaceAll((key, value) -> variantValue(String.valueOf(key), value, oneBasedIndex));
    }

    private Object variantValue(String key, Object value, int oneBasedIndex) {
        if (value instanceof String text) {
            String normalizedKey = key.toLowerCase(Locale.ROOT);
            if (normalizedKey.contains("id") || normalizedKey.contains("token") || normalizedKey.contains("email")) {
                return text + "-v" + oneBasedIndex;
            }
        }
        if (value instanceof BigDecimal decimal) {
            return decimal.add(BigDecimal.valueOf(oneBasedIndex));
        }
        if (value instanceof Integer integer) {
            return integer + oneBasedIndex;
        }
        if (value instanceof Long longValue) {
            return longValue + oneBasedIndex;
        }
        if (value instanceof Double doubleValue) {
            return doubleValue + oneBasedIndex;
        }
        if (value instanceof Float floatValue) {
            return floatValue + oneBasedIndex;
        }
        return value;
    }
}
