package com.svedentsov.qa.agent.analytics.domain;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.AgentContext;
import com.svedentsov.qa.agent.AgentResult;
import com.svedentsov.qa.agent.ToolAgent;
import com.svedentsov.qa.agent.analytics.model.*;
import com.svedentsov.qa.shared.exception.ProcessingException;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.prompts.PromptService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Map;
import java.util.Locale;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Component
@RequiredArgsConstructor
public class RiskMatrixGeneratorAgent implements ToolAgent {

    private final RiskScoringService riskScoringService;
    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;

    @Override
    public String getName() {
        return "risk-matrix-generator";
    }

    @Override
    public String getDescription() {
        return "Строит матрицу рисков (Вероятность x Влияние) для измененных файлов.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("qualityImpactReport") &&
                context.payload().containsKey("customerImpactReport");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        CodeQualityImpactReport qualityReport = toCodeQualityImpactReport(context.payload().get("qualityImpactReport"));
        CustomerImpactReport customerImpactReport = toCustomerImpactReport(context.payload().get("customerImpactReport"));

        Map<String, FileQualityImpact> qualityMap = qualityReport.riskProfiles().stream()
                .collect(Collectors.toMap(FileQualityImpact::filePath, Function.identity()));

        CustomerImpactAnalysis aggregateImpact = highestSeverityImpact(customerImpactReport.analyses());

        List<RiskMatrixItem> riskItems = qualityMap.entrySet().stream()
                .map(entry -> {
                    String filePath = entry.getKey();
                    FileQualityImpact quality = entry.getValue();

                    int likelihood = riskScoringService.calculateLikelihood(quality);
                    int impactScore = riskScoringService.calculateImpact(aggregateImpact);

                    return new RiskMatrixItem(
                            filePath,
                            likelihood,
                            impactScore,
                            Map.of("quality", quality, "impact", aggregateImpact != null ? aggregateImpact : "N/A")
                    );
                })
                .sorted((a, b) -> Integer.compare(b.likelihoodScore() * b.impactScore(), a.likelihoodScore() * a.impactScore()))
                .toList();

        return summarize(riskItems).map(summary -> {
            RiskMatrixReport finalReport = new RiskMatrixReport(summary, riskItems);
            return new AgentResult(getName(), AgentResult.Status.SUCCESS, "Матрица рисков успешно построена.", Map.of("riskMatrixReport", finalReport));
        });
    }

    private CodeQualityImpactReport toCodeQualityImpactReport(Object value) {
        if (value instanceof CodeQualityImpactReport report) {
            return report;
        }
        return objectMapper.convertValue(value, CodeQualityImpactReport.class);
    }

    private CustomerImpactReport toCustomerImpactReport(Object value) {
        if (value instanceof CustomerImpactReport report) {
            return report;
        }
        return objectMapper.convertValue(value, CustomerImpactReport.class);
    }

    private Mono<String> summarize(List<RiskMatrixItem> items) {
        if (items.isEmpty()) {
            return Mono.just("Изменений, требующих анализа, не найдено. Риски отсутствуют.");
        }
        try {
            String itemsJson = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(items);
            return promptService.renderAsync("riskMatrixSummaryPrompt", Map.of("matrixItemsJson", itemsJson))
                    .flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED))
                    .map(tuple -> tuple.getT1());
        } catch (JsonProcessingException e) {
            return Mono.error(new ProcessingException("Ошибка сериализации элементов матрицы риска", e));
        }
    }

    private CustomerImpactAnalysis highestSeverityImpact(List<CustomerImpactAnalysis> analyses) {
        if (analyses == null || analyses.isEmpty()) {
            return null;
        }
        return analyses.stream()
                .max((left, right) -> Integer.compare(severityRank(left), severityRank(right)))
                .orElse(null);
    }

    private int severityRank(CustomerImpactAnalysis analysis) {
        if (analysis == null || analysis.severity() == null) {
            return 0;
        }
        return switch (analysis.severity().toLowerCase(Locale.ROOT)) {
            case "high", "critical", "blocker" -> 3;
            case "medium", "major" -> 2;
            case "low", "minor" -> 1;
            default -> 0;
        };
    }
}
