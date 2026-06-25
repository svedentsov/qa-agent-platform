package com.svedentsov.qa.agent.executive.domain;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.*;
import com.svedentsov.qa.agent.executive.model.PolicyComplianceReport;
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
@AgentMetadata(level = AgentLevel.L4, category = AgentCategory.EXECUTIVE, tags = {"policy", "compliance", "governance", "validation"})
@RequiredArgsConstructor
public class PolicyGuardianAgent implements ToolAgent {

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return "policy-guardian";
    }

    @Override
    public String getDescription() {
        return "Агрегирует все отчеты о нарушениях и выносит финальный вердикт о соответствии.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("changedFiles");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        try {
            String analysisJson = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(context.payload());
            return promptService.renderAsync("policyGuardianPrompt", Map.of("analysis_reports_json", analysisJson))
                    .flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true))
                    .map(tuple -> parseLlmResponse(tuple.getT1()))
                    .map(report -> new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            fallbackSummary(report.executiveSummary(), "Policy compliance analysis completed."),
                            Map.of("policyComplianceReport", report)
                    ));
        } catch (JsonProcessingException e) {
            return Mono.error(new ProcessingException("Ошибка сериализации отчетов для Policy Guardian", e));
        }
    }

    private PolicyComplianceReport parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            JsonNode root = objectMapper.readTree(cleanedJson);
            JsonNode reportNode = unwrapReportNode(root);
            return objectMapper.treeToValue(reportNode, PolicyComplianceReport.class);
        } catch (JsonProcessingException e) {
            throw new ProcessingException("Policy Guardian LLM вернул невалидный JSON.", e);
        }
    }
    private JsonNode unwrapReportNode(JsonNode root) {
        for (String field : java.util.List.of("policyComplianceReport", "report", "analysis", "result", "data")) {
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
