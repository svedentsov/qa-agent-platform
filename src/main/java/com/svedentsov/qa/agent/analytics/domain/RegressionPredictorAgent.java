package com.svedentsov.qa.agent.analytics.domain;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.ToolAgent;
import com.svedentsov.qa.agent.analytics.model.RegressionRiskReport;
import com.svedentsov.qa.agent.coverage.model.FileCoverageRisk;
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
import java.util.List;
import java.util.Map;

@Slf4j
@Component
@RequiredArgsConstructor
public class RegressionPredictorAgent implements ToolAgent {

    private final HistoricalDefectService historicalDefectService;
    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return "regression-predictor";
    }

    @Override
    public String getDescription() {
        return "Прогнозирует регрессионные риски, анализируя тестовое покрытие и историю дефектов.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("coverageRisks");
    }

    @Override
    @SuppressWarnings("unchecked")
    public Mono<AgentResult> execute(AgentContext context) {
        List<FileCoverageRisk> coverageRisks;
        try {
            coverageRisks = toCoverageRisks(context.payload().get("coverageRisks"));
        } catch (IllegalArgumentException e) {
            return Mono.error(new ProcessingException("Некорректный формат coverageRisks.", e));
        }
        Map<String, Long> historicalFailures = historicalDefectService.getFailureCountsByClass(30);

        return Mono.fromCallable(() -> {
                    try {
                        List<Map<String, Object>> riskProfiles = coverageRisks.stream()
                                .map(risk -> {
                                    Map<String, Object> profile = new HashMap<>();
                                    profile.put("filePath", risk.filePath());
                                    profile.put("coveragePercentage", risk.coveragePercentage());
                                    profile.put("historicalFailureCount", historicalFailures.getOrDefault(risk.filePath(), 0L));
                                    return profile;
                                })
                                .toList();
                        return objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(riskProfiles);
                    } catch (JsonProcessingException e) {
                        throw new ProcessingException("Ошибка сериализации данных для LLM", e);
                    }
                }).flatMap(dataForLlm ->
                        promptService.renderAsync("regressionPredictorPrompt", Map.of("riskDataJson", dataForLlm))
                ).flatMap(promptString ->
                        llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true)
                ).map(tuple -> parseLlmResponse(tuple.getT1()))
                .map(report -> new AgentResult(
                        getName(),
                        AgentResult.Status.SUCCESS,
                        "Прогноз регрессионных рисков успешно завершен.",
                        Map.of("regressionRiskReport", report)
                ));
    }

    private List<FileCoverageRisk> toCoverageRisks(Object value) {
        if (value instanceof List<?> risks && risks.stream().allMatch(FileCoverageRisk.class::isInstance)) {
            return risks.stream()
                    .map(FileCoverageRisk.class::cast)
                    .toList();
        }
        return objectMapper.convertValue(value, new TypeReference<>() {
        });
    }

    private RegressionRiskReport parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            return objectMapper.readValue(cleanedJson, RegressionRiskReport.class);
        } catch (JsonProcessingException e) {
            throw new ProcessingException("LLM вернула невалидный JSON для отчета о рисках.", e);
        }
    }
}
