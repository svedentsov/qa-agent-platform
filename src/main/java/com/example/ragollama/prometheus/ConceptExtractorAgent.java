package com.example.ragollama.prometheus;

import com.example.ragollama.agent.*;
import com.example.ragollama.agent.knowledgegraph.domain.GraphStorageService;
import com.example.ragollama.agent.knowledgegraph.model.GraphNode;
import com.example.ragollama.shared.exception.ProcessingException;
import com.example.ragollama.shared.llm.LlmClient;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.prompts.PromptService;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;

/**
 * L3 Агент-Специалист, извлекающий абстрактные концепты из текста
 * и связывающий их с сущностями в Графе Знаний.
 */
@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L3)
@RequiredArgsConstructor
public class ConceptExtractorAgent implements ToolAgent {

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;
    private final GraphStorageService graphStorageService;

    @Override
    public String getName() {
        return "concept-extractor-agent";
    }

    @Override
    public String getDescription() {
        return "Извлекает абстрактные концепты из текста и обновляет гипер-граф знаний.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("text_content") && context.payload().containsKey("entity_id");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String textContent = (String) context.payload().get("text_content");
        String entityId = (String) context.payload().get("entity_id");
        String entityType = (String) context.payload().getOrDefault("entity_type", "GenericEntity");

        String promptString = promptService.render("conceptExtractorPrompt", Map.of("text_content", textContent));

        return llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true)
                .map(tuple -> parseLlmResponse(tuple.getT1()))
                .flatMap(concepts -> {
                    if (concepts.isEmpty()) {
                        return Mono.just(new AgentResult(getName(), AgentResult.Status.SUCCESS, "Концепты не извлечены.", Map.of()));
                    }

                    GraphNode entityNode = new GraphNode(entityId, entityType, Map.of("entityId", entityId));
                    // Убедимся, что узел сущности существует (на случай, если он новый)
                    graphStorageService.createNode(entityNode);

                    // Для каждого извлеченного концепта создаем узел и связь
                    return Flux.fromIterable(concepts)
                            .flatMap(conceptName -> Mono.fromRunnable(() -> {
                                GraphNode conceptNode = new GraphNode(conceptName, "Concept", Map.of("name", conceptName));
                                graphStorageService.createNode(conceptNode);
                                graphStorageService.createRelationship(entityNode, conceptNode, "IS_AN_INSTANCE_OF");
                            }))
                            .then(Mono.just(new AgentResult(
                                    getName(),
                                    AgentResult.Status.SUCCESS,
                                    "Извлечено и связано концептов: " + concepts.size(),
                                    Map.of("extracted_concepts", concepts)
                            )));
                });
    }

    private List<String> parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            Map<String, List<String>> result = objectMapper.readValue(cleanedJson, new TypeReference<>() {
            });
            return result.getOrDefault("concepts", List.of());
        } catch (JsonProcessingException e) {
            throw new ProcessingException("ConceptExtractorAgent LLM вернул невалидный JSON.", e);
        }
    }
}
