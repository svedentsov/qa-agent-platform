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

import java.util.Collections;
import java.util.List;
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
        String classDefinition = (String) context.payload().get("classDefinition");
        Integer count = (Integer) context.payload().get("count");

        log.info("SyntheticDataBuilderAgent: запуск генерации {} мок-объектов.", count);

        return promptService.renderAsync("syntheticDataBuilderPrompt", Map.of(
                        "classDefinition", classDefinition,
                        "count", count
                )).flatMap(promptString -> {
                    return llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true);
                }).map(tuple -> parseLlmResponse(tuple.getT1()))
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
}
