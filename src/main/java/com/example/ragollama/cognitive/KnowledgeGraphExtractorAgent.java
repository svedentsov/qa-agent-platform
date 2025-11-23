package com.example.ragollama.cognitive;

import com.example.ragollama.agent.*;
import com.example.ragollama.shared.exception.LlmJsonResponseParseException;
import com.example.ragollama.shared.llm.LlmClient;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.prompts.PromptService;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * L3 Агент-Специалист, который извлекает из текста структурированные знания
 * в виде графа (сущности и связи) для загрузки в Neo4j.
 */
@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L3)
@RequiredArgsConstructor
public class KnowledgeGraphExtractorAgent implements ToolAgent {

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    /**
     * DTO для представления графа знаний, извлеченного из текста.
     *
     * @param nodes         Список узлов (сущностей).
     * @param relationships Список связей между узлами.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record KnowledgeGraph(List<GraphNode> nodes, List<GraphRelationship> relationships) {
    }

    /**
     * DTO для одного узла в графе.
     *
     * @param id         Уникальный идентификатор узла.
     * @param label      Тип узла (e.g., "Component").
     * @param properties Карта свойств узла.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record GraphNode(String id, String label, Map<String, Object> properties) {
    }

    /**
     * DTO для одной связи в графе.
     *
     * @param source ID исходного узла.
     * @param target ID целевого узла.
     * @param type   Тип связи (e.g., "USES").
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record GraphRelationship(String source, String target, String type) {
    }


    /**
     * {@inheritDoc}
     */
    @Override
    public String getName() {
        return "knowledge-graph-extractor";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String getDescription() {
        return "Извлекает из текста сущности и связи для построения графа знаний.";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("text_content");
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String textContent = (String) context.payload().get("text_content");
        return promptService.renderAsync("knowledgeGraphExtractorPrompt", Map.of("text_content", textContent))
                .flatMap(promptString -> {
                    return llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true);
                })
                .map(tuple -> parseLlmResponse(tuple.getT1()))
                .map(graph -> new AgentResult(
                        getName(),
                        AgentResult.Status.SUCCESS,
                        "Граф знаний успешно извлечен из текста.",
                        Map.of("knowledgeGraph", graph)
                ));
    }

    private KnowledgeGraph parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            if (cleanedJson.isEmpty()) {
                return new KnowledgeGraph(Collections.emptyList(), Collections.emptyList());
            }
            return objectMapper.readValue(cleanedJson, new TypeReference<>() {
            });
        } catch (JsonProcessingException e) {
            throw new LlmJsonResponseParseException("KnowledgeGraphExtractorAgent LLM вернул невалидный JSON.", e, jsonResponse);
        }
    }
}
