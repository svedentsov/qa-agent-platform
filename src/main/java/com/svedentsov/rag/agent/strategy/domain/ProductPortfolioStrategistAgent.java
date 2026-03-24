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
import java.util.stream.Collectors;

@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L5, category = AgentCategory.EXECUTIVE, tags = {"product-strategy", "portfolio", "roadmap", "strategic-planning"})
@RequiredArgsConstructor
public class ProductPortfolioStrategistAgent implements ToolAgent {

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return "product-portfolio-strategist";
    }

    @Override
    public String getDescription() {
        return "Агрегирует анализ рынка и фидбэка в единую продуктовую стратегию.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("clusteredFeedback") &&
                context.payload().entrySet().stream().anyMatch(e -> e.getKey().startsWith("featureGapReport_"));
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        Map<String, Object> strategicInputs = context.payload().entrySet().stream()
                .filter(entry -> entry.getKey().startsWith("featureGapReport_") || entry.getKey().equals("clusteredFeedback"))
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));

        try {
            String inputsJson = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(strategicInputs);
            return promptService.renderAsync("productPortfolioStrategist", Map.of("strategic_inputs_json", inputsJson))
                    .flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true))
                    .map(tuple -> parseLlmResponse(tuple.getT1()))
                    .map(report -> new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            report.quarterlyGoal(),
                            Map.of("productStrategyReport", report)
                    ));
        } catch (JsonProcessingException e) {
            return Mono.error(new ProcessingException("Ошибка сериализации стратегических данных.", e));
        }
    }

    private PortfolioStrategyReport parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            return objectMapper.readValue(cleanedJson, PortfolioStrategyReport.class);
        } catch (JsonProcessingException e) {
            throw new ProcessingException("ProductPortfolioStrategistAgent LLM вернул невалидный JSON.", e);
        }
    }
}
