package com.svedentsov.qa.agent.executive.domain;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.*;
import com.svedentsov.qa.agent.executive.model.EngineeringEfficiencyReport;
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

import java.util.Map;

@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L5, category = AgentCategory.EXECUTIVE, tags = {"engineering-velocity", "sdlc", "dora", "efficiency"})
@RequiredArgsConstructor
public class EngineeringVelocityGovernorAgent implements ToolAgent {

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return "engineering-velocity-governor";
    }

    @Override
    public String getDescription() {
        return "Анализирует метрики SDLC и генерирует отчет об эффективности.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("doraMetrics") &&
                context.payload().containsKey("gitMetrics") &&
                context.payload().containsKey("jiraMetrics");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        try {
            String metricsJson = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(context.payload());
            return promptService.renderAsync("engineeringVelocityGovernorPrompt", Map.of("metrics_json", metricsJson))
                    .flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true))
                    .map(tuple -> parseLlmResponse(tuple.getT1()))
                    .map(report -> new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            report.summary() != null ? report.summary() : "Engineering velocity report generated.",
                            Map.of("engineeringEfficiencyReport", report)
                    ));
        } catch (JsonProcessingException e) {
            return Mono.error(new ProcessingException("Ошибка сериализации инженерных метрик", e));
        }
    }

    private EngineeringEfficiencyReport parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            JsonNode root = objectMapper.readTree(cleanedJson);
            JsonNode reportNode = unwrapReportNode(root);
            return objectMapper.treeToValue(reportNode, EngineeringEfficiencyReport.class);
        } catch (JsonProcessingException | IllegalArgumentException e) {
            throw new ProcessingException("Engineering Velocity Governor LLM вернул невалидный JSON.", e);
        }
    }

    private JsonNode unwrapReportNode(JsonNode root) {
        if (root == null || root.isNull()) {
            throw new ProcessingException("Engineering Velocity Governor LLM returned empty JSON.");
        }
        if (root.isArray() && !root.isEmpty()) {
            return root.get(0);
        }
        for (String field : java.util.List.of("engineeringEfficiencyReport", "report", "analysis", "result")) {
            JsonNode node = root.get(field);
            if (node != null && node.isObject()) {
                return node;
            }
        }
        return root;
    }
}
