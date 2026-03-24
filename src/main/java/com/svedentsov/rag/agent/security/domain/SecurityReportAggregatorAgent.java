package com.svedentsov.rag.agent.security.domain;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.rag.agent.*;
import com.svedentsov.rag.agent.security.model.UnifiedSecurityReport;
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

import java.util.HashMap;
import java.util.Map;

@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L3, category = AgentCategory.SECURITY, tags = {"security-report", "aggregation", "sast", "vulnerabilities"})
@RequiredArgsConstructor
public class SecurityReportAggregatorAgent implements ToolAgent {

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
        Map<String, Object> allFindings = new HashMap<>();
        allFindings.put("sastFindings", context.payload().get("sastFindings"));
        allFindings.put("authRisks", context.payload().get("risks"));
        allFindings.put("privacyViolations", context.payload().get("privacyReport"));

        try {
            String findingsJson = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(allFindings);
            return promptService.renderAsync("securityReportAggregatorPrompt", Map.of("all_findings_json", findingsJson))
                    .flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true))
                    .map(tuple -> parseLlmResponse(tuple.getT1()))
                    .map(report -> new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            report.executiveSummary(),
                            Map.of("unifiedSecurityReport", report)
                    ));
        } catch (JsonProcessingException e) {
            return Mono.error(new ProcessingException("Ошибка сериализации финального отчета безопасности", e));
        }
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
