package com.example.ragollama.agent.strategy.domain;

import com.example.ragollama.agent.*;
import com.example.ragollama.shared.exception.ProcessingException;
import com.example.ragollama.shared.llm.LlmClient;
import com.example.ragollama.shared.llm.ModelCapability;
import com.example.ragollama.shared.prompts.PromptService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.document.Document;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

/**
 * L3 Агент-специалист, который вычисляет "Индекс Ценности Знаний" (KVI)
 * для документа и генерирует человекочитаемое обоснование.
 */
@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L3)
@RequiredArgsConstructor
public class KnowledgeValueAssessorAgent implements ToolAgent {

    private final KnowledgeValueScoringService scoringService;
    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;

    /**
     * {@inheritDoc}
     */
    @Override
    public String getName() {
        return "knowledge-value-assessor-agent";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public String getDescription() {
        return "Оценивает ценность и важность документа на основе его связей, источника и актуальности.";
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().get("document") instanceof Document;
    }

    /**
     * {@inheritDoc}
     */
    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        Document document = (Document) context.payload().get("document");
        log.info("Запуск оценки ценности для документа: {}", document.getMetadata().get("source"));

        return scoringService.calculateValueScore(document)
                .flatMap(score -> {
                    try {
                        String scoreJson = objectMapper.writeValueAsString(score);
                        String promptString = promptService.render("knowledgeValueAssessorPrompt", Map.of(
                                "document_metadata_json", objectMapper.writeValueAsString(document.getMetadata()),
                                "value_assessment_json", scoreJson
                        ));
                        return llmClient.callChat(new Prompt(promptString), ModelCapability.FASTEST)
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
}
