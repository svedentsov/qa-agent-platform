package com.svedentsov.qa.agent.performance.domain;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.agent.*;
import com.svedentsov.qa.agent.analytics.domain.HistoricalDefectService;
import com.svedentsov.qa.agent.git.tools.GitApiClient;
import com.svedentsov.qa.agent.performance.model.PerformanceImpactReport;
import com.svedentsov.qa.shared.exception.ProcessingException;
import com.svedentsov.qa.shared.llm.LlmClient;
import com.svedentsov.qa.shared.llm.ModelCapability;
import com.svedentsov.qa.shared.prompts.PromptService;
import com.svedentsov.qa.shared.tool.codeanalysis.StaticCodeAnalyzerService;
import com.svedentsov.qa.shared.util.JsonExtractorUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.List;
import java.util.Map;

@Slf4j
@Component
@AgentMetadata(level = AgentLevel.L3, category = AgentCategory.PERFORMANCE, tags = {"performance", "prediction", "latency", "forecasting"})
@RequiredArgsConstructor
public class PerformancePredictorAgent implements ToolAgent {

    private static final Duration LLM_FALLBACK_TIMEOUT = Duration.ofSeconds(45);

    private final GitApiClient gitApiClient;
    private final StaticCodeAnalyzerService staticAnalyzer;
    private final HistoricalDefectService historicalDefectService;
    private final LlmClient llmClient;
    private final PromptService promptService;
    private final ObjectMapper objectMapper;
    private final JsonExtractorUtil jsonExtractorUtil;

    @Override
    public String getName() {
        return "performance-predictor";
    }

    @Override
    public String getDescription() {
        return "Прогнозирует влияние изменений кода на производительность (latency, CPU, memory).";
    }

    @Override
    public boolean canHandle(AgentContext context) {
        return context.payload().containsKey("changedFiles") && context.payload().containsKey("newRef");
    }

    @Override
    @SuppressWarnings("unchecked")
    public Mono<AgentResult> execute(AgentContext context) {
        List<String> changedFiles = (List<String>) context.payload().get("changedFiles");
        String newRef = (String) context.payload().get("newRef");
        Map<String, Long> historicalFailures = historicalDefectService.getFailureCountsByClass(90);

        return Flux.fromIterable(changedFiles)
                .filter(file -> file.endsWith(".java") && file.startsWith("src/main/java"))
                .flatMap(file -> gitApiClient.getFileContent(file, newRef)
                        .map(content -> Map.of(
                                "filePath", file,
                                "codeMetrics", staticAnalyzer.analyze(content),
                                "historicalFailureCount", historicalFailures.getOrDefault(file, 0L),
                                "codeContent", content
                        ))
                )
                .collectList()
                .flatMap(profiles -> {
                    if (profiles.isEmpty()) {
                        return Mono.just(new AgentResult(getName(), AgentResult.Status.SUCCESS, "Не найдено Java-файлов для анализа.", Map.of()));
                    }
                    try {
                        String profilesJson = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(profiles);
                        return promptService.renderAsync("performancePredictor", Map.of("dossier_json", profilesJson))
                                .flatMap(promptString -> llmClient.callChat(new Prompt(promptString), ModelCapability.BALANCED, true)
                                        .timeout(LLM_FALLBACK_TIMEOUT))
                                .map(tuple -> parseLlmResponseOrFallback(tuple.getT1(), profiles))
                                .onErrorResume(error -> {
                                    log.warn("PerformancePredictorAgent: falling back after LLM call failure: {}", error.getMessage());
                                    return Mono.just(fallbackReport(profiles));
                                })
                                .map(report -> new AgentResult(
                                        getName(),
                                        AgentResult.Status.SUCCESS,
                                        summary(report),
                                        Map.of("performanceImpactReport", report)
                                ));
                    } catch (JsonProcessingException e) {
                        return Mono.error(new ProcessingException("Ошибка сериализации профилей производительности", e));
                    }
                });
    }

    private PerformanceImpactReport parseLlmResponseOrFallback(String jsonResponse, List<Map<String, Object>> profiles) {
        try {
            return parseLlmResponse(jsonResponse);
        } catch (ProcessingException e) {
            log.warn("PerformancePredictorAgent: falling back after invalid LLM JSON: {}", e.getMessage());
            return fallbackReport(profiles);
        }
    }

    private PerformanceImpactReport fallbackReport(List<Map<String, Object>> profiles) {
        List<PerformanceImpactReport.FilePerformanceImpact> predictions = profiles.stream()
                .map(profile -> {
                    String filePath = String.valueOf(profile.getOrDefault("filePath", "unknown"));
                    Object metricsValue = profile.get("codeMetrics");
                    int lineCount = 0;
                    int cyclomaticComplexity = 0;
                    int nPathComplexity = 0;
                    if (metricsValue instanceof com.svedentsov.qa.shared.model.codeanalysis.CodeMetrics metrics) {
                        lineCount = metrics.lineCount();
                        cyclomaticComplexity = metrics.cyclomaticComplexity();
                        nPathComplexity = metrics.nPathComplexity();
                    }
                    int predictedLatencyIncrease = Math.min(250, Math.max(5,
                            cyclomaticComplexity * 2 + nPathComplexity / 50 + lineCount / 200));
                    String riskLevel = predictedLatencyIncrease >= 80 ? "HIGH" :
                            predictedLatencyIncrease >= 25 ? "MEDIUM" : "LOW";
                    String justification = "Fallback prediction based on static metrics because the LLM response was not valid JSON.";
                    return new PerformanceImpactReport.FilePerformanceImpact(
                            filePath,
                            riskLevel,
                            predictedLatencyIncrease,
                            justification
                    );
                })
                .toList();
        return new PerformanceImpactReport(predictions);
    }

    private String summary(PerformanceImpactReport report) {
        List<PerformanceImpactReport.FilePerformanceImpact> predictions =
                report == null || report.predictions() == null ? List.of() : report.predictions();
        if (predictions.isEmpty()) {
            return "Прогноз влияния на производительность завершен. predictions=0";
        }
        PerformanceImpactReport.FilePerformanceImpact first = predictions.getFirst();
        return "Прогноз влияния на производительность завершен. predictions=%d; firstFilePath=%s; firstRiskLevel=%s; firstPredictedLatencyIncrease=%d; firstJustification=%s"
                .formatted(
                        predictions.size(),
                        first.filePath(),
                        first.riskLevel(),
                        first.predictedLatencyIncrease(),
                        first.justification()
                );
    }

    private PerformanceImpactReport parseLlmResponse(String jsonResponse) {
        try {
            String cleanedJson = jsonExtractorUtil.extractJsonBlock(jsonResponse);
            return objectMapper.readValue(cleanedJson, PerformanceImpactReport.class);
        } catch (JsonProcessingException e) {
            throw new ProcessingException("Performance Predictor LLM вернул невалидный JSON.", e);
        }
    }
}
