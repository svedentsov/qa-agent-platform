package com.svedentsov.rag.agent.ux.domain;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.rag.agent.*;
import com.svedentsov.rag.agent.ux.model.UxHeuristicsReport;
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
@AgentMetadata(level = AgentLevel.L3, category = AgentCategory.UX_UI, tags = {"ux", "heuristics", "nielsen", "usability"})
@RequiredArgsConstructor
public class UxHeuristicsEvaluatorAgent implements ToolAgent {

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return "ux-heuristics-evaluator";
    }

    @Override
    public String getDescription() {
        return "Оценивает HTML-код на соответствие 10 эвристикам юзабилити Якоба Нильсена.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("htmlContent");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String htmlContent = (String) context.payload().get("htmlContent");
        return promptService.renderAsync("uxHeuristicsEvaluatorPrompt", Map.of("html_content", htmlContent))
                .flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true))
                .map(tuple -> parseLlmResponse(tuple.getT1()))
                .map(report -> new AgentResult(
                        getName(),
                        AgentResult.Status.SUCCESS,
                        report.summary(),
                        Map.of("uxHeuristicsReport", report)
                ));
    }

    private UxHeuristicsReport parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            return objectMapper.readValue(cleanedJson, UxHeuristicsReport.class);
        } catch (JsonProcessingException e) {
            log.error("Не удалось распарсить JSON-ответ от UX Evaluator LLM: {}", jsonResponse, e);
            throw new ProcessingException("UX Evaluator LLM вернул невалидный JSON.", e);
        }
    }
}
