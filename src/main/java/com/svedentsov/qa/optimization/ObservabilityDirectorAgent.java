package com.svedentsov.qa.optimization;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.ToolAgent;
import com.svedentsov.qa.optimization.model.TraceAnalysisReport;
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
@RequiredArgsConstructor
public class ObservabilityDirectorAgent implements ToolAgent {

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return "observability-director";
    }

    @Override
    public String getDescription() {
        return "Анализирует данные распределенной трассировки и находит узкие места.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("traceData");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        Object traceData = context.payload().get("traceData");

        try {
            String traceJson = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(traceData);
            return promptService.renderAsync("observabilityDirectorPrompt", Map.of("trace_json", traceJson))
                    .flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true))
                    .map(tuple -> parseLlmResponse(tuple.getT1()))
                    .map(report -> new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            fallbackSummary(report.summary(), "Trace analysis completed."),
                            Map.of("traceAnalysisReport", report)
                    ));

        } catch (JsonProcessingException e) {
            return Mono.error(new ProcessingException("Ошибка сериализации данных трассировки.", e));
        }
    }

    private TraceAnalysisReport parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            JsonNode root = objectMapper.readTree(cleanedJson);
            JsonNode reportNode = unwrapReportNode(root);
            return objectMapper.treeToValue(reportNode, TraceAnalysisReport.class);
        } catch (JsonProcessingException e) {
            throw new ProcessingException("ObservabilityDirectorAgent LLM вернул невалидный JSON.", e);
        }
    }
    private JsonNode unwrapReportNode(JsonNode root) {
        for (String field : java.util.List.of("traceAnalysisReport", "report", "analysis", "result", "data")) {
            JsonNode node = root.get(field);
            if (node != null && node.isObject()) {
                return node;
            }
        }
        return root;
    }

    private String fallbackSummary(String summary, String fallback) {
        return summary == null || summary.isBlank() ? fallback : summary;
    }
}
