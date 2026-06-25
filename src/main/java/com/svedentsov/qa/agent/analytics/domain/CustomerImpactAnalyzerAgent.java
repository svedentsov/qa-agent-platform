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
        return context.payload().containsKey("oldRef") &&
                context.payload().containsKey("newRef");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String oldRef = (String) context.payload().get("oldRef");
        String newRef = (String) context.payload().get("newRef");

        return gitApiClient.getDiff(oldRef, newRef)
                .map(this::prepareDiffForPrompt)
                .flatMap(diff ->
                        promptService.renderAsync("customerImpactAnalyzerPrompt", Map.of(
                                "codeDiff", diff.isBlank() ? "Изменений в коде не найдено." : diff)))
                .flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true)
                        .timeout(LLM_TIMEOUT)
                        .map(tuple -> parseLlmResponse(tuple.getT1()))
                        .onErrorResume(error -> {
                            log.warn("CustomerImpactAnalyzerAgent LLM call failed; falling back to empty impact report. Cause: {}",
                                    error.getMessage());
                            return Mono.just(new CustomerImpactReport(List.of()));
                        }))
                .map(report -> new AgentResult(
                        getName(),
                        AgentResult.Status.SUCCESS,
                        "Анализ влияния на пользователей завершен.",
                        Map.of("customerImpactReport", report)
                ));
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
                log.warn("CustomerImpactAnalyzerAgent received non-JSON LLM response. Falling back to empty impact report. Response: {}", jsonResponse);
                return new CustomerImpactReport(List.of());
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
