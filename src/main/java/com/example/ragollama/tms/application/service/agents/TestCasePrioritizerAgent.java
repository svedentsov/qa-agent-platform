package com.example.ragollama.tms.application.service.agents;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.shared.util.JsonExtractorUtil;
import com.example.ragollama.tms.application.dto.agent.results.AgentResults.ContentAnalysisResult;
import com.example.ragollama.tms.application.dto.agent.results.AgentResults.PriorityAnalysis;
import com.example.ragollama.tms.application.dto.agent.results.AgentResults.PriorityRecommendation;
import com.example.ragollama.tms.application.service.AgentCollaborationEventService;
import com.example.ragollama.tms.application.service.agents.support.AgentPromptBuilder;
import com.example.ragollama.tms.domain.entity.TestCase;
import com.example.ragollama.tms.domain.repository.TestCaseRepository;
import com.example.ragollama.tms.domain.repository.TestCaseExecutionMetricsRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.*;

/**
 * L3 Specialist Agent: Анализ и рекомендация приоритета тест-кейса.
 * Анализирует критичность и рекомендует оптимальный приоритет.
 * 
 * Мигрирован на UnifiedLlmClient для унифицированных LLM вызовов.
 * Использует AgentPromptBuilder, AgentResultBuilder
 * и общие DTO из AgentResults.
 * 
 * @see AbstractLlmAgent
 * @see AgentPromptBuilder
 * @see PriorityAnalysis
 * @see PriorityRecommendation
 * @see UnifiedLlmClient
 */
@Slf4j
@Component
@AgentMetadata(
    name = "test-case-prioritizer",
    description = "Рекомендация по приоритету на основе критичности",
    level = AgentLevel.L3,
    categories = {"TESTING", "ANALYSIS"},
    requiresApproval = false
)
public class TestCasePrioritizerAgent extends AbstractLlmAgent {

    private final TestCaseRepository testCaseRepository;
    private final TestCaseExecutionMetricsRepository metricsRepository;
    private final AgentPromptBuilder promptBuilder;

    public TestCasePrioritizerAgent(
            AgentCollaborationEventService eventService,
            TestCaseRepository testCaseRepository,
            TestCaseExecutionMetricsRepository metricsRepository,
            UnifiedLlmClient llmClient,
            ObjectMapper objectMapper,
            JsonExtractorUtil jsonExtractorUtil,
            AgentPromptBuilder promptBuilder) {
        super(eventService, llmClient, objectMapper, jsonExtractorUtil, promptBuilder);
        this.testCaseRepository = testCaseRepository;
        this.metricsRepository = metricsRepository;
        this.promptBuilder = promptBuilder;
    }

    @Override
    public AgentMetadata getMetadata() {
        return this.getClass().getAnnotation(AgentMetadata.class);
    }

    @Override
    protected Mono<AgentResult> doExecute(AgentContext context) {
        UUID testCaseId = extractTestCaseId(context);
        if (testCaseId == null) {
            return Mono.just(AgentResult.failure(getAgentName(), "testCaseId is required"));
        }

        return testCaseRepository.findById(testCaseId)
                .flatMap(testCase -> {
                    if (testCase.getId() == null) {
                        return Mono.just(AgentResult.failure(getAgentName(), "Test case not found: " + testCaseId));
                    }

                    return publishProgress(10, "Loading test case data", testCaseId, null)
                            .then(Mono.defer(() -> loadExecutionMetrics(testCaseId)))
                            .flatMap(metrics -> 
                                    publishProgress(30, "Analyzing priority factors", testCaseId, null)
                                            .then(Mono.defer(() -> analyzePriority(testCase, metrics))));
                });
    }

    private Mono<Map<String, Object>> loadExecutionMetrics(UUID testCaseId) {
        return metricsRepository.findByTestCaseId(testCaseId)
                .map(metrics -> {
                    Map<String, Object> result = new HashMap<>();
                    result.put("totalExecutions", metrics.getTotalExecutions());
                    result.put("passCount", metrics.getPassedCount());
                    result.put("failCount", metrics.getFailedCount());
                    result.put("passRate", metrics.getPassRate());
                    result.put("flakyScore", metrics.getFlakyScore());
                    result.put("lastExecution", metrics.getLastExecutionAt());
                    return result;
                })
                .defaultIfEmpty(new HashMap<>());
    }

    private Mono<AgentResult> analyzePriority(TestCase testCase, Map<String, Object> metrics) {
        UUID testCaseId = testCase.getId();

        PriorityAnalysis analysis = new PriorityAnalysis();
        analysis.setTypeScore(calculateTypeScore(testCase.getType() != null ? testCase.getType().name() : null));
        analysis.setCurrentPriority(testCase.getPriority() != null ? testCase.getPriority().name() : "MEDIUM");
        analysis.setExecutionScore(calculateExecutionScore(metrics));

        return publishProgress(50, "Running AI content analysis", testCaseId, null)
                .then(Mono.defer(() -> analyzeContent(testCase)))
                .flatMap(contentAnalysis -> {
                    analysis.setContentScore(contentAnalysis.contentScore());
                    analysis.setRiskFactors(contentAnalysis.riskFactors());
                    analysis.setBusinessImpact(contentAnalysis.businessImpact());

                    return publishProgress(80, "Calculating recommendation", testCaseId, null)
                            .then(Mono.defer(() -> {
                                PriorityRecommendation recommendation = calculateRecommendation(analysis);
                                return Mono.just(buildResult(testCase, analysis, recommendation));
                            }));
                });
    }

    private double calculateTypeScore(String type) {
        if (type == null) return 0.5;
        
        return switch (type.toUpperCase()) {
            case "POSITIVE" -> 0.7;
            case "NEGATIVE" -> 0.8;
            case "EDGE_CASE" -> 0.5;
            default -> 0.5;
        };
    }

    private double calculateExecutionScore(Map<String, Object> metrics) {
        if (metrics.isEmpty()) return 0.5;

        double score = 0.5;

        Integer failCount = (Integer) metrics.getOrDefault("failCount", 0);
        Integer totalExecutions = (Integer) metrics.getOrDefault("totalExecutions", 1);
        double failRate = totalExecutions > 0 ? (double) failCount / totalExecutions : 0;
        
        if (failRate > 0.3) {
            score += 0.2;
        }

        Double flakyScore = (Double) metrics.getOrDefault("flakyScore", 0.0);
        if (flakyScore > 0.3) {
            score -= 0.1;
        }

        return Math.max(0, Math.min(1, score));
    }

    private Mono<ContentAnalysisResult> analyzeContent(TestCase testCase) {
        try {
            String prompt = promptBuilder.buildPriorityAnalysisPrompt(testCase);

            return executeLlmCall(prompt)
                    .map(this::parseContentAnalysis)
                    .onErrorResume(e -> {
                        log.warn("AI content analysis failed, using defaults", e);
                        return Mono.just(ContentAnalysisResult.defaultAnalysis());
                    });
        } catch (Exception e) {
            log.warn("AI content analysis failed, using defaults", e);
            return Mono.just(ContentAnalysisResult.defaultAnalysis());
        }
    }

    private ContentAnalysisResult parseContentAnalysis(String response) {
        try {
            Map<String, Object> parsed = parseToMap(response);
            double contentScore = ((Number) parsed.getOrDefault("contentScore", 0.5)).doubleValue();
            String businessImpact = (String) parsed.getOrDefault("businessImpact", "Не определено");
            
            @SuppressWarnings("unchecked")
            List<String> riskFactors = (List<String>) parsed.getOrDefault("riskFactors", new ArrayList<>());
            
            return new ContentAnalysisResult(contentScore, businessImpact, riskFactors);
        } catch (Exception e) {
            log.warn("Failed to parse content analysis", e);
            return ContentAnalysisResult.defaultAnalysis();
        }
    }

    private PriorityRecommendation calculateRecommendation(PriorityAnalysis analysis) {
        double weightedScore = 
                analysis.getTypeScore() * 0.2 +
                analysis.getExecutionScore() * 0.2 +
                analysis.getContentScore() * 0.6;

        String recommendedPriority;
        int confidence;

        if (weightedScore >= 0.8) {
            recommendedPriority = "HIGH";
            confidence = 90;
        } else if (weightedScore >= 0.6) {
            recommendedPriority = "MEDIUM";
            confidence = 75;
        } else {
            recommendedPriority = "LOW";
            confidence = 80;
        }

        boolean changeNeeded = !recommendedPriority.equals(analysis.getCurrentPriority());

        List<String> reasons = new ArrayList<>();
        if (analysis.getContentScore() >= 0.7) {
            reasons.add("Высокая критичность функциональности");
        }
        if (analysis.getExecutionScore() >= 0.7) {
            reasons.add("Проблемная история выполнений");
        }
        if (!analysis.getRiskFactors().isEmpty()) {
            reasons.add("Выявлены факторы риска: " + String.join(", ", analysis.getRiskFactors()));
        }

        PriorityRecommendation recommendation = new PriorityRecommendation();
        recommendation.setRecommendedPriority(recommendedPriority);
        recommendation.setCurrentPriority(analysis.getCurrentPriority());
        recommendation.setChangeNeeded(changeNeeded);
        recommendation.setConfidence(confidence);
        recommendation.setWeightedScore(weightedScore);
        recommendation.setReasons(reasons);

        return recommendation;
    }

    private AgentResult buildResult(TestCase testCase, PriorityAnalysis analysis, PriorityRecommendation recommendation) {
        return resultBuilder(testCase.getId())
                .testCaseTitle(testCase.getTitle())
                .data("currentPriority", recommendation.getCurrentPriority())
                .data("recommendedPriority", recommendation.getRecommendedPriority())
                .data("changeNeeded", recommendation.isChangeNeeded())
                .data("confidence", recommendation.getConfidence())
                .data("weightedScore", recommendation.getWeightedScore())
                .data("reasons", recommendation.getReasons())
                .data("businessImpact", analysis.getBusinessImpact())
                .data("riskFactors", analysis.getRiskFactors())
                .data("scores", Map.of(
                        "typeScore", analysis.getTypeScore(),
                        "executionScore", analysis.getExecutionScore(),
                        "contentScore", analysis.getContentScore()
                ))
                .analyzedAt()
                .metric("contentScore", analysis.getContentScore())
                .metric("weightedScore", recommendation.getWeightedScore())
                .buildWithTiming();
    }
}