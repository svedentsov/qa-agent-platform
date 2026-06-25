package com.svedentsov.qa.agent.strategy.domain;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.*;
import com.svedentsov.qa.shared.exception.ProcessingException;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.prompts.PromptService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.document.Document;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L3, category = AgentCategory.KNOWLEDGE, tags = {"value-assessment", "kvi", "scoring", "rag"})
@RequiredArgsConstructor
public class KnowledgeValueAssessorAgent implements ToolAgent {

    private final KnowledgeValueScoringService scoringService;
    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;

    @Override
    public String getName() {
        return "knowledge-value-assessor";
    }

    @Override
    public String getDescription() {
        return "Оценивает ценность и важность документа на основе его связей, источника и актуальности.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("document");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        Document document = toDocument(context.payload().get("document"));
        log.info("Запуск оценки ценности для документа: {}", document.getMetadata().get("source"));

        return scoringService.calculateValueScore(document)
                .flatMap(score -> {
                    try {
                        String scoreJson = objectMapper.writeValueAsString(score);
                        return promptService.renderAsync("knowledgeValueAssessorPrompt", Map.of(
                                        "document_metadata_json", objectMapper.writeValueAsString(document.getMetadata()),
                                        "value_assessment_json", scoreJson
                                )).flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.FASTEST))
                                .map(tuple -> new AgentResult(
                                        getName(),
                                        AgentResult.Status.SUCCESS,
                                        tuple.getT1(), // Обоснование от LLM
                                        Map.of("valueAssessment", score)
                                ));
                    } catch (JsonProcessingException e) {
                        return Mono.error(new ProcessingException("Ошибка сериализации данных для оценки ценности.", e));
                    }
                });
    }

    @SuppressWarnings("unchecked")
    private Document toDocument(Object rawDocument) {
        if (rawDocument instanceof Document document) {
            return document;
        }
        if (rawDocument instanceof Map<?, ?> rawMap) {
            Map<String, Object> map = (Map<String, Object>) rawMap;
            Object textValue = map.containsKey("text") ? map.get("text") : map.get("content");
            String text = textValue != null ? String.valueOf(textValue) : "";
            Object metadataValue = map.getOrDefault("metadata", Map.of());
            Map<String, Object> metadata = metadataValue instanceof Map<?, ?>
                    ? objectMapper.convertValue(metadataValue, new TypeReference<Map<String, Object>>() {
            })
                    : Map.of();
            return new Document(text, metadata);
        }
        return new Document(String.valueOf(rawDocument), Map.of());
    }
}
