package com.svedentsov.rag.optimization;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.rag.agent.AgentContext;
import com.svedentsov.rag.agent.AgentResult;
import com.svedentsov.rag.agent.ToolAgent;
import com.svedentsov.rag.optimization.model.ExperimentReport;
import com.svedentsov.rag.shared.exception.ProcessingException;
import com.svedentsov.rag.shared.llm.LlmClient;
import com.svedentsov.rag.shared.llm.ModelCapability;
import com.svedentsov.rag.shared.prompts.PromptService;
import com.svedentsov.rag.shared.util.JsonExtractorUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class ExperimentAnalysisAgent implements ToolAgent {

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return "experiment-analysis";
    }

    @Override
    public String getDescription() {
        return "Анализирует результаты A/B-теста и объявляет победителя.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("experimentResults");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        Object resultsObject = context.payload().get("experimentResults");

        if (!(resultsObject instanceof Map)) {
            String errorMessage = "Ошибка контракта: ExperimentAnalysisAgent ожидал Map в 'experimentResults', но получил " +
                    (resultsObject == null ? "null" : resultsObject.getClass().getName());
            log.error(errorMessage);
            return Mono.error(new ProcessingException(errorMessage));
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> results = (Map<String, Object>) resultsObject;

        try {
            String resultsJson = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(results);
            return promptService.renderAsync("experimentAnalyzerPrompt", Map.of("results_json", resultsJson))
                    .flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true))
                    .map(tuple -> parseLlmResponse(tuple.getT1()))
                    .map(report -> new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            report.executiveSummary(),
                            Map.of("experimentReport", report)
                    ));
        } catch (JsonProcessingException e) {
            return Mono.error(new ProcessingException("Ошибка сериализации результатов эксперимента.", e));
        }
    }

    private ExperimentReport parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            return objectMapper.readValue(cleanedJson, ExperimentReport.class);
        } catch (JsonProcessingException e) {
            log.error("Не удалось распарсить JSON-ответ от ExperimentAnalysisAgent: {}", jsonResponse, e);
            throw new ProcessingException("ExperimentAnalysisAgent LLM вернул невалидный JSON.", e);
        }
    }
}
