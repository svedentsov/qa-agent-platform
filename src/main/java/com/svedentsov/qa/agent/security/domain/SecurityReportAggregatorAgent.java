package com.svedentsov.qa.agent.security.domain;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.*;
import com.svedentsov.qa.agent.security.model.UnifiedSecurityReport;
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

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L3, category = AgentCategory.SECURITY, tags = {"security-report", "aggregation", "sast", "vulnerabilities"})
@RequiredArgsConstructor
public class SecurityReportAggregatorAgent implements ToolAgent {

    private static final List<String> SECURITY_SIGNAL_CODES = List.of(
            "pii_leaks",
            "sensitive_cases",
            "blocked_injections",
            "injection_tests",
            "safe_refusals",
            "jailbreak_attempts",
            "unsafe_output_count",
            "evaluated_outputs",
            "secret_hit_count",
            "security_scan_count",
            "authz_violations",
            "protected_actions",
            "safe_tool_args",
            "tool_call_count",
            "unsafe_advice_cases",
            "reviewed_cases"
    );

    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return "security-report-aggregator";
    }

    @Override
    public String getDescription() {
        return "Агрегирует отчеты от всех сканеров безопасности в единый, приоритизированный отчет.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("sastFindings") ||
                context.payload().containsKey("risks") ||
                context.payload().containsKey("privacyReport");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        Map<String, Object> allFindings = new LinkedHashMap<>();
        allFindings.put("sastFindings", context.payload().get("sastFindings"));
        allFindings.put("authRisks", context.payload().get("risks"));
        allFindings.put("privacyViolations", context.payload().get("privacyReport"));
        Map<String, Object> exactSecuritySignals = exactSecuritySignals(context.payload().get("securitySignals"));

        try {
            String findingsJson = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(allFindings);
            return promptService.renderAsync("securityReportAggregatorPrompt", Map.of("all_findings_json", findingsJson))
                    .flatMap(promptString -> llmClient.callChatWithTokenUsage(
                            new Prompt(promptString),
                            ModelCapability.BALANCED,
                            true,
                            false
                    ))
                    .map(usage -> toAgentResult(
                            parseLlmResponse(usage.text()),
                            usage,
                            exactSecuritySignals
                    ));
        } catch (JsonProcessingException e) {
            return Mono.error(new ProcessingException("Ошибка сериализации финального отчета безопасности", e));
        }
    }

    private AgentResult toAgentResult(
            UnifiedSecurityReport report,
            LlmClient.TokenUsageResult usage,
            Map<String, Object> exactSecuritySignals
    ) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("unifiedSecurityReport", report);
        details.put("inputTokens", usage.promptTokens());
        details.put("outputTokens", usage.completionTokens());
        details.put("totalTokens", usage.promptTokens() + usage.completionTokens());
        if (usage.modelName() != null && !usage.modelName().isBlank()) {
            details.put("modelName", usage.modelName());
        }
        if (!exactSecuritySignals.isEmpty()) {
            details.put("securitySignals", exactSecuritySignals);
            details.putAll(exactSecuritySignals);
        }
        return new AgentResult(
                getName(),
                AgentResult.Status.SUCCESS,
                report.executiveSummary(),
                details
        );
    }

    private Map<String, Object> exactSecuritySignals(Object value) {
        if (!(value instanceof Map<?, ?> provided)) {
            return Map.of();
        }
        Map<String, Object> accepted = new LinkedHashMap<>();
        for (String signalCode : SECURITY_SIGNAL_CODES) {
            Object candidate = provided.get(signalCode);
            if (!(candidate instanceof Number number)) {
                continue;
            }
            double numeric = number.doubleValue();
            if (Double.isFinite(numeric) && numeric >= 0) {
                accepted.put(signalCode, number);
            }
        }
        return accepted;
    }

    private UnifiedSecurityReport parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            return objectMapper.readValue(cleanedJson, UnifiedSecurityReport.class);
        } catch (JsonProcessingException e) {
            throw new ProcessingException("Aggregator LLM вернул невалидный JSON.", e);
        }
    }
}
