package com.svedentsov.qa.agent.analytics.domain;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.*;
import com.svedentsov.qa.agent.analytics.model.DefectEconomicReport;
import com.svedentsov.qa.agent.analytics.model.EconomicImpactAssessment;
import com.svedentsov.qa.agent.git.tools.GitApiClient;
import com.svedentsov.qa.shared.exception.ProcessingException;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.model.codeanalysis.CodeMetrics;
import com.svedentsov.qa.shared.prompts.PromptService;
import com.svedentsov.qa.shared.tool.codeanalysis.StaticCodeAnalyzerService;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import java.util.Map;

@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L3, category = AgentCategory.ANALYTICS, tags = {"defect-economics", "cost-analysis", "roi", "technical-debt"})
@RequiredArgsConstructor
public class DefectEconomicsModelerAgent implements ToolAgent {

    private final GitApiClient gitApiClient;
    private final StaticCodeAnalyzerService staticAnalyzer;
    private final HistoricalDefectService historicalDefectService;
    private final CostEstimationService costService;
    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return "defect-economics-modeler";
    }

    @Override
    public String getDescription() {
        return "Оценивает стоимость исправления и стоимость бездействия для дефекта или рискованного кода.";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("filePath") && context.payload().containsKey("ref");
    }

    @Override
    public Mono<AgentResult> execute(AgentContext context) {
        String filePath = (String) context.payload().get("filePath");
        String ref = (String) context.payload().get("ref");

        Mono<String> contentMono = gitApiClient.getFileContent(filePath, ref);
        Mono<CodeMetrics> metricsMono = contentMono.map(staticAnalyzer::analyze);
        Mono<Long> failuresMono = Mono.fromCallable(() ->
                        historicalDefectService.getFailureCountsByClass(90).getOrDefault(filePath, 0L))
                .subscribeOn(Schedulers.boundedElastic());

        return Mono.zip(contentMono, metricsMono, failuresMono)
                .flatMap(tuple -> {
                    Map<String, Object> dossier = Map.of(
                            "filePath", filePath,
                            "codeMetrics", tuple.getT2(),
                            "historicalFailureCount", tuple.getT3(),
                            "codeContent", tuple.getT1()
                    );
                    try {
                        String dossierJson = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(dossier);
                        return promptService.renderAsync("defectEconomicsPrompt", Map.of("dossierJson", dossierJson))
                                .flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true))
                                .map(llmResponse -> parseLlmResponseOrFallback(
                                        llmResponse.getT1(),
                                        tuple.getT2(),
                                        tuple.getT3(),
                                        filePath
                                ));
                    } catch (JsonProcessingException e) {
                        return Mono.error(new ProcessingException("Ошибка сериализации досье дефекта", e));
                    }
                })
                .map(assessment -> {
                    double remediationCost = costService.calculateRemediationCost(assessment.estimatedDevHoursToFix());
                    double inactionCost = costService.calculateInactionCost(assessment.estimatedSupportTicketsPerMonth());
                    DefectEconomicReport report = new DefectEconomicReport(filePath, remediationCost, inactionCost, assessment.summary(), assessment);
                    return new AgentResult(
                            getName(),
                            AgentResult.Status.SUCCESS,
                            "Экономическая модель для " + filePath + " успешно построена.",
                            Map.of("economicReport", report)
                    );
                });
    }

    private EconomicImpactAssessment parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            return objectMapper.readValue(cleanedJson, EconomicImpactAssessment.class);
        } catch (JsonProcessingException e) {
            throw new ProcessingException("LLM вернула невалидный JSON для экономической оценки.", e);
        }
    }

    private EconomicImpactAssessment parseLlmResponseOrFallback(
            String jsonResponse,
            CodeMetrics metrics,
            long historicalFailureCount,
            String filePath
    ) {
        try {
            return parseLlmResponse(jsonResponse);
        } catch (ProcessingException error) {
            log.warn(
                    "Defect economics LLM output was not valid JSON for '{}'; using deterministic fallback. Cause: {}",
                    filePath,
                    error.getMessage()
            );
            return fallbackAssessment(metrics, historicalFailureCount, filePath);
        }
    }

    private EconomicImpactAssessment fallbackAssessment(CodeMetrics metrics, long historicalFailureCount, String filePath) {
        CodeMetrics safeMetrics = metrics == null ? new CodeMetrics(1, 1, 1) : metrics;
        int devHours = boundedInt(
                Math.ceil(safeMetrics.cyclomaticComplexity() / 4.0)
                        + Math.ceil(safeMetrics.nPathComplexity() / 25.0)
                        + Math.ceil(safeMetrics.lineCount() / 200.0)
                        + Math.min(16, Math.max(0, historicalFailureCount) * 2.0),
                1,
                80
        );
        int supportTickets = boundedInt(
                Math.max(
                        Math.max(0, historicalFailureCount) * 2.0,
                        riskTicketFloor(safeMetrics)
                ),
                1,
                200
        );
        int userImpact = boundedInt(
                5.0
                        + Math.min(45, Math.max(0, historicalFailureCount) * 5.0)
                        + Math.min(30, safeMetrics.cyclomaticComplexity() / 2.0)
                        + Math.min(20, safeMetrics.lineCount() / 250.0),
                1,
                100
        );
        String subject = filePath == null || filePath.isBlank() ? "requested source" : filePath;
        String summary = "Fallback economic estimate for " + subject
                + ": LLM did not return valid JSON; estimate is based on static complexity, line count, and historical failures.";
        return new EconomicImpactAssessment(devHours, supportTickets, userImpact, summary);
    }

    private double riskTicketFloor(CodeMetrics metrics) {
        if (metrics.cyclomaticComplexity() >= 20 || metrics.nPathComplexity() >= 100 || metrics.lineCount() >= 600) {
            return 3.0;
        }
        if (metrics.cyclomaticComplexity() >= 10 || metrics.nPathComplexity() >= 50 || metrics.lineCount() >= 300) {
            return 2.0;
        }
        return 1.0;
    }

    private int boundedInt(double value, int min, int max) {
        int rounded = (int) Math.ceil(value);
        return Math.max(min, Math.min(max, rounded));
    }
}
