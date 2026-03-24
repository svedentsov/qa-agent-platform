package com.svedentsov.rag.agent.strategy.domain;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.rag.agent.*;
import com.svedentsov.rag.agent.strategy.model.PortfolioStrategyReport;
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
@AgentMetadata(level = AgentLevel.L5, category = AgentCategory.STRATEGY, tags = {"strategic-planning", "quarterly", "initiatives", "roadmap"})
@RequiredArgsConstructor
public class StrategicInitiativePlannerAgent implements ToolAgent {

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return "strategic-initiative-planner";
    }

    @Override
    public String getDescription() {
        return "Анализирует федеративный отчет и формирует стратегический план на квартал.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("federatedReport");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        Object federatedReport = context.payload().get("federatedReport");

        try {
            String reportJson = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(federatedReport);
            return promptService.renderAsync("strategicInitiativePlannerPrompt", Map.of("federated_report_json", reportJson))
                    .flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true))
                    .map(tuple -> parseLlmResponse(tuple.getT1()))
                    .map(plan -> new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            plan.quarterlyGoal(),
                            Map.of("portfolioStrategyReport", plan)
                    ));
        } catch (JsonProcessingException e) {
            return Mono.error(new ProcessingException("Ошибка сериализации федеративного отчета", e));
        }
    }

    private PortfolioStrategyReport parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            return objectMapper.readValue(cleanedJson, PortfolioStrategyReport.class);
        } catch (JsonProcessingException e) {
            throw new ProcessingException("Strategic Initiative Planner LLM вернул невалидный JSON.", e);
        }
    }
}
