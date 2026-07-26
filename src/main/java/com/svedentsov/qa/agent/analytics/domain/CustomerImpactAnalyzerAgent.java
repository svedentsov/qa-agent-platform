package com.svedentsov.qa.agent.analytics.domain;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.*;
import com.svedentsov.qa.agent.analytics.model.CustomerImpactAnalysis;
import com.svedentsov.qa.agent.analytics.model.CustomerImpactReport;
import com.svedentsov.qa.agent.git.tools.GitApiClient;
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

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L3, category = AgentCategory.ANALYTICS, tags = {"customer-impact", "change-analysis", "risk-assessment"})
@RequiredArgsConstructor
public class CustomerImpactAnalyzerAgent implements ToolAgent {
    private static final int MAX_DIFF_CHARS_FOR_LLM = 12_000;
    private static final Duration LLM_TIMEOUT = Duration.ofSeconds(45);

    private final GitApiClient gitApiClient;
    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return "customer-impact-analyzer";
    }

    @Override
    public String getDescription() {
        return "Анализирует diff кода и историю коммитов для оценки влияния на пользователей.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return inlineDiff(context) != null
                || (context.payload().containsKey("oldRef")
                && context.payload().containsKey("newRef"));
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String suppliedDiff = inlineDiff(context);
        Mono<String> diffMono;
        if (suppliedDiff != null) {
            diffMono = Mono.just(suppliedDiff);
        } else {
            String oldRef = (String) context.payload().get("oldRef");
            String newRef = (String) context.payload().get("newRef");
            diffMono = gitApiClient.getDiff(oldRef, newRef);
        }

        return diffMono
                .map(this::prepareDiffForPrompt)
                .flatMap(diff ->
                        promptService.renderAsync("customerImpactAnalyzerPrompt", Map.of(
                                "codeDiff", diff.isBlank() ? "Изменений в коде не найдено." : diff)))
                .flatMap(promptString -> llmClient.callChatWithTokenUsage(
                                new Prompt(promptString),
                                ModelCapability.BALANCED,
                                true,
                                false
                        )
                        .timeout(LLM_TIMEOUT)
                        .map(usage -> toAgentResult(parseLlmResponse(usage.text()), usage)));
    }

    private AgentResult toAgentResult(
            CustomerImpactReport report,
            LlmClient.TokenUsageResult usage
    ) {
        List<CustomerImpactAnalysis> analyses = report.analyses() == null ? List.of() : report.analyses();
        long highImpactCount = analyses.stream()
                .filter(analysis -> analysis != null && isHighImpact(analysis.severity()))
                .count();
        Map<String, Object> usagePayload = new LinkedHashMap<>();
        usagePayload.put("inputTokens", usage.promptTokens());
        usagePayload.put("outputTokens", usage.completionTokens());
        usagePayload.put("totalTokens", usage.totalTokens());
        usagePayload.put("modelName", usage.modelName());

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("customerImpactReport", report);
        details.put("impactAnalysisCount", analyses.size());
        details.put("highImpactFindingCount", highImpactCount);
        details.put("impactSource", "llm_analysis_of_code_diff");
        details.put("inputTokens", usage.promptTokens());
        details.put("outputTokens", usage.completionTokens());
        details.put("totalTokens", usage.totalTokens());
        details.put("modelName", usage.modelName());
        details.put("usage", usagePayload);
        return new AgentResult(
                getName(),
                AgentResult.Status.SUCCESS,
                "Анализ влияния на пользователей завершен.",
                details
        );
    }

    private boolean isHighImpact(String severity) {
        return severity != null
                && ("high".equalsIgnoreCase(severity) || "critical".equalsIgnoreCase(severity));
    }

    private String inlineDiff(AgentContext context) {
        Object value = context.payload().get("codeDiff");
        if (!(value instanceof String diff) || diff.isBlank()) {
            return null;
        }
        return diff;
    }

    private String prepareDiffForPrompt(String diff) {
        if (diff.isBlank()) {
            return "No code changes found.";
        }
        if (diff.length() <= MAX_DIFF_CHARS_FOR_LLM) {
            return diff;
        }
        return diff.substring(0, MAX_DIFF_CHARS_FOR_LLM)
                + "\n\n[Diff truncated to " + MAX_DIFF_CHARS_FOR_LLM
                + " characters for stable UI smoke execution.]";
    }

    private CustomerImpactReport parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            if (cleanedJson.isEmpty()) {
                throw new ProcessingException(
                        "LLM не вернула JSON для отчета о влиянии на пользователей."
                );
            }
            JsonNode root = objectMapper.readTree(cleanedJson);
            if (root.isArray()) {
                return new CustomerImpactReport(objectMapper.convertValue(root, new TypeReference<>() {
                }));
            }
            JsonNode analyses = root.get("analyses");
            if (analyses != null && analyses.isArray()) {
                return new CustomerImpactReport(objectMapper.convertValue(analyses, new TypeReference<>() {
                }));
            }
            if (root.isObject() && root.has("impactedUserGroup")) {
                CustomerImpactAnalysis singleAnalysis = objectMapper.convertValue(root, CustomerImpactAnalysis.class);
                return new CustomerImpactReport(List.of(singleAnalysis));
            }
            return objectMapper.treeToValue(root, CustomerImpactReport.class);
        } catch (JsonProcessingException e) {
            throw new ProcessingException("LLM вернула невалидный JSON для отчета о влиянии на пользователей.", e);
        }
    }
}
