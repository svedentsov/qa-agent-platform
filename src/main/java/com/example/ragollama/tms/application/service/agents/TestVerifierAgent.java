package com.example.ragollama.tms.application.service.agents;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.shared.exception.ProcessingException;
import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.application.service.AgentCollaborationEventService;
import com.example.ragollama.agent.testanalysis.model.TestValidationResult;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

/**
 * L2 Tool Agent для верификации кода автотестов.
 * Анализирует и оценивает качество кода автотеста на Java.
 * 
 * Мигрирован на UnifiedLlmClient для унифицированных LLM вызовов.
 * 
 * @see AbstractLlmAgent
 * @see UnifiedLlmClient
 */
@Slf4j
@Component
@AgentMetadata(
        level = AgentLevel.L2,
        categories = {"TESTING", "VERIFICATION"},
        requiresApproval = false
)
public class TestVerifierAgent extends AbstractLlmAgent {

    public TestVerifierAgent(
            AgentCollaborationEventService eventService,
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil) {
        super(eventService, llmClient, objectMapper, jsonExtractorUtil);
    }

    @Override
    public AgentMetadata getMetadata() {
        return this.getClass().getAnnotation(AgentMetadata.class);
    }

    @Override
    protected Mono<AgentResult> doExecute(AgentContext context) {
        String testCode = (String) context.getInput("testCode");
        
        if (testCode == null || testCode.isBlank()) {
            return Mono.just(AgentResult.failure(getAgentName(), "testCode is required"));
        }
        
        log.info("TestVerifierAgent: запуск анализа для предоставленного кода теста.");
        
        return executeLlmCallWithTemplate("testVerifierPrompt", Map.of("testCode", testCode))
                .map(this::parseLlmResponse)
                .map(validationResult -> resultBuilder()
                        .data("validationResult", validationResult)
                        .data("summary", validationResult.summary())
                        .metric("overallScore", validationResult.overallScore())
                        .buildWithTiming())
                .onErrorResume(e -> {
                    log.error("TestVerifierAgent: ошибка анализа", e);
                    return Mono.just(AgentResult.failure(getAgentName(), 
                            "Ошибка верификации теста: " + e.getMessage()));
                });
    }

    private TestValidationResult parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = extractJson(jsonResponse);
            if (cleanedJson.isEmpty()) {
                throw new ProcessingException("LLM не вернула валидный JSON-блок.");
            }
            return objectMapper.readValue(cleanedJson, TestValidationResult.class);
        } catch (JsonProcessingException e) {
            log.error("Не удалось распарсить JSON-ответ от LLM для TestValidationResult: {}", jsonResponse, e);
            throw new ProcessingException("LLM вернула невалидный JSON для TestValidationResult.", e);
        }
    }
}