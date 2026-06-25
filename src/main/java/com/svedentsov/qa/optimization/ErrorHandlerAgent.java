package com.svedentsov.qa.optimization;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.*;
import com.svedentsov.qa.optimization.model.RemediationPlan;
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

import java.util.HashMap;
import java.util.Map;

@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L3, category = AgentCategory.ANALYTICS, tags = {"error-handling", "diagnostics", "remediation"})
@RequiredArgsConstructor
public class ErrorHandlerAgent implements ToolAgent {

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return "error-handler";
    }

    @Override
    public String getDescription() {
        return "Диагностирует ошибку в работе другого агента и генерирует план по ее исправлению.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("failedAgentName") && context.payload().containsKey("errorMessage");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        Map<String, Object> promptParams = new HashMap<>(context.payload());
        promptParams.put("inputArguments", inputArgumentsJson(context.payload()));
        return promptService.renderAsync("errorHandlerPrompt", promptParams)
                .flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true))
                .map(tuple -> parseLlmResponse(tuple.getT1()))
                .map(plan -> {
                    log.info("ErrorHandlerAgent сгенерировал план исправления: {}", plan.action());
                    return new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            "План исправления сгенерирован: " + plan.action(),
                            Map.of("remediationPlan", plan)
                    );
                });
    }

    private String inputArgumentsJson(Map<String, Object> payload) {
        Object inputArguments = payload.getOrDefault("inputArguments", payload.getOrDefault("context", Map.of()));
        try {
            return objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(inputArguments);
        } catch (JsonProcessingException e) {
            return String.valueOf(inputArguments);
        }
    }

    private RemediationPlan parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            return objectMapper.readValue(cleanedJson, RemediationPlan.class);
        } catch (JsonProcessingException e) {
            throw new ProcessingException("ErrorHandlerAgent LLM вернул невалидный JSON.", e);
        }
    }
}
