package com.example.ragollama.testcases.application.service.agents;

import com.example.ragollama.agent.AgentContext;
import com.example.ragollama.agent.AgentLevel;
import com.example.ragollama.agent.AgentMetadata;
import com.example.ragollama.agent.AgentResult;
import com.example.ragollama.testcases.application.service.AgentCollaborationEventService;
import com.example.ragollama.testcases.domain.entity.TestCase;
import com.example.ragollama.testcases.domain.repository.TestCaseRepository;
import com.example.ragollama.testcases.domain.repository.TestCaseExecutionMetricsRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.*;

/**
 * L3 Специалист: Анализ и рекомендация приоритета тест-кейса.
 * Анализирует критичность и рекомендует оптимальный приоритет.
 * 
 * Факторы анализа:
 * - Критичность функциональности
 * - Риск для бизнеса
 * - История дефектов
 * - Частота использования
 * - Зависимости от других компонентов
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
public class TestCasePrioritizerAgent extends TestCaseAgent {

    private final TestCaseRepository testCaseRepository;
    private final TestCaseExecutionMetricsRepository metricsRepository;
    private final ChatClient chatClient;

    public TestCasePrioritizerAgent(
            AgentCollaborationEventService eventService,
            TestCaseRepository testCaseRepository,
            TestCaseExecutionMetricsRepository metricsRepository,
            ChatClient.Builder chatClientBuilder) {
        super(eventService);
        this.testCaseRepository = testCaseRepository;
        this.metricsRepository = metricsRepository;
        this.chatClient = chatClientBuilder.build();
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

        // Анализируем факторы приоритета
        PriorityAnalysis analysis = new PriorityAnalysis();

        // Фактор 1: Тип тест-кейса
        analysis.setTypeScore(calculateTypeScore(testCase.getType() != null ? testCase.getType().name() : null));

        // Фактор 2: Текущий приоритет
        analysis.setCurrentPriority(testCase.getPriority() != null ? testCase.getPriority().name() : "MEDIUM");

        // Фактор 3: История выполнений
        analysis.setExecutionScore(calculateExecutionScore(metrics));

        // Фактор 4: Анализ содержания
        return publishProgress(50, "Running AI content analysis", testCaseId, null)
                .then(Mono.defer(() -> analyzeContent(testCase)))
                .flatMap(contentAnalysis -> {
                    analysis.setContentScore(contentAnalysis.contentScore);
                    analysis.setRiskFactors(contentAnalysis.riskFactors);
                    analysis.setBusinessImpact(contentAnalysis.businessImpact);

                    return publishProgress(80, "Calculating recommendation", testCaseId, null)
                            .then(Mono.defer(() -> {
                                // Вычисляем рекомендованный приоритет
                                PriorityRecommendation recommendation = calculateRecommendation(analysis);

                                return Mono.just(buildResult(testCase, analysis, recommendation));
                            }));
                });
    }

    private double calculateTypeScore(String type) {
        if (type == null) return 0.5;
        
        return switch (type.toUpperCase()) {
            case "POSITIVE" -> 0.7; // Позитивные тесты важнее для базовой функциональности
            case "NEGATIVE" -> 0.8; // Негативные тесты важны для безопасности
            case "EDGE_CASE" -> 0.5; // Граничные случаи менее критичны
            default -> 0.5;
        };
    }

    private double calculateExecutionScore(Map<String, Object> metrics) {
        if (metrics.isEmpty()) return 0.5;

        double score = 0.5;

        // Высокий fail rate увеличивает приоритет
        Integer failCount = (Integer) metrics.getOrDefault("failCount", 0);
        Integer totalExecutions = (Integer) metrics.getOrDefault("totalExecutions", 1);
        double failRate = totalExecutions > 0 ? (double) failCount / totalExecutions : 0;
        
        if (failRate > 0.3) {
            score += 0.2; // Проблемный тест-кейс
        }

        // Flaky score
        Double flakyScore = (Double) metrics.getOrDefault("flakyScore", 0.0);
        if (flakyScore > 0.3) {
            score -= 0.1; // Нестабильный тест менее приоритетен
        }

        return Math.max(0, Math.min(1, score));
    }

    private Mono<ContentAnalysis> analyzeContent(TestCase testCase) {
        try {
            String prompt = buildContentAnalysisPrompt(testCase);

            String response = chatClient.prompt()
                    .user(prompt)
                    .call()
                    .content();

            return Mono.just(parseContentAnalysis(response));
        } catch (Exception e) {
            log.warn("AI content analysis failed, using defaults", e);
            return Mono.just(getDefaultContentAnalysis());
        }
    }

    private String buildContentAnalysisPrompt(TestCase testCase) {
        StringBuilder prompt = new StringBuilder();
        prompt.append("Проанализируй критичность тест-кейса и его влияние на бизнес:\n\n");
        prompt.append("## Тест-кейс\n");
        prompt.append("**Название:** ").append(testCase.getTitle()).append("\n");
        prompt.append("**Описание:** ").append(testCase.getDescription()).append("\n");
        prompt.append("**Тип:** ").append(testCase.getType()).append("\n");
        prompt.append("**Текущий приоритет:** ").append(testCase.getPriority() != null ? testCase.getPriority().name() : "MEDIUM").append("\n");
        prompt.append("**Предусловия:** ").append(testCase.getPreconditions()).append("\n");
        prompt.append("**Ожидаемый результат:** ").append(testCase.getExpectedResult()).append("\n\n");

        prompt.append("## Задача\n");
        prompt.append("Оцени следующие аспекты (от 0 до 1):\n\n");

        prompt.append("1. **contentScore** - Критичность тестируемой функциональности:\n");
        prompt.append("   - 0.9-1.0: Критически важная (авторизация, платежи, безопасность)\n");
        prompt.append("   - 0.7-0.9: Важная (основной функционал, интеграции)\n");
        prompt.append("   - 0.5-0.7: Средняя (дополнительный функционал)\n");
        prompt.append("   - 0.3-0.5: Низкая (косметика, второстепенные функции)\n");
        prompt.append("   - 0.0-0.3: Минимальная (специфические сценарии)\n\n");

        prompt.append("2. **businessImpact** - Влияние на бизнес:\n");
        prompt.append("   - Описание потенциального влияния на пользователей и бизнес\n\n");

        prompt.append("3. **riskFactors** - Факторы риска:\n");
        prompt.append("   - Список выявленных рисков\n\n");

        prompt.append("Ответ в формате JSON:\n");
        prompt.append("```json\n");
        prompt.append("{\n");
        prompt.append("  \"contentScore\": <число от 0 до 1>,\n");
        prompt.append("  \"businessImpact\": \"<описание влияния>\",\n");
        prompt.append("  \"riskFactors\": [\"<риск 1>\", \"<риск 2>\"]\n");
        prompt.append("}\n");
        prompt.append("```\n");

        return prompt.toString();
    }

    private ContentAnalysis parseContentAnalysis(String response) {
        ContentAnalysis analysis = new ContentAnalysis();
        
        try {
            String json = extractJson(response);
            
            analysis.contentScore = extractDoubleValue(json, "contentScore", 0.5);
            analysis.businessImpact = extractStringValue(json, "businessImpact", "Не определено");
            analysis.riskFactors = extractStringList(json, "riskFactors");
        } catch (Exception e) {
            log.warn("Failed to parse content analysis", e);
            return getDefaultContentAnalysis();
        }

        return analysis;
    }

    private ContentAnalysis getDefaultContentAnalysis() {
        ContentAnalysis analysis = new ContentAnalysis();
        analysis.contentScore = 0.5;
        analysis.businessImpact = "Не удалось выполнить анализ";
        analysis.riskFactors = List.of();
        return analysis;
    }

    private String extractJson(String response) {
        int start = response.indexOf("```json");
        if (start >= 0) {
            start = response.indexOf("{", start);
            int end = response.lastIndexOf("}");
            if (start >= 0 && end > start) {
                return response.substring(start, end + 1);
            }
        }
        start = response.indexOf("{");
        int end = response.lastIndexOf("}");
        if (start >= 0 && end > start) {
            return response.substring(start, end + 1);
        }
        return "{}";
    }

    private double extractDoubleValue(String json, String key, double defaultValue) {
        try {
            String pattern = "\"" + key + "\"\\s*:\\s*([0-9.]+)";
            java.util.regex.Pattern p = java.util.regex.Pattern.compile(pattern);
            java.util.regex.Matcher m = p.matcher(json);
            if (m.find()) {
                return Double.parseDouble(m.group(1));
            }
        } catch (Exception ignored) {}
        return defaultValue;
    }

    private String extractStringValue(String json, String key, String defaultValue) {
        try {
            String pattern = "\"" + key + "\"\\s*:\\s*\"([^\"]+)\"";
            java.util.regex.Pattern p = java.util.regex.Pattern.compile(pattern);
            java.util.regex.Matcher m = p.matcher(json);
            if (m.find()) {
                return m.group(1);
            }
        } catch (Exception ignored) {}
        return defaultValue;
    }

    private List<String> extractStringList(String json, String key) {
        List<String> result = new ArrayList<>();
        try {
            String pattern = "\"" + key + "\"\\s*:\\s*\\[([^\\]]+)\\]";
            java.util.regex.Pattern p = java.util.regex.Pattern.compile(pattern);
            java.util.regex.Matcher m = p.matcher(json);
            if (m.find()) {
                String arrayContent = m.group(1);
                java.util.regex.Pattern strPattern = java.util.regex.Pattern.compile("\"([^\"]+)\"");
                java.util.regex.Matcher strMatcher = strPattern.matcher(arrayContent);
                while (strMatcher.find()) {
                    result.add(strMatcher.group(1));
                }
            }
        } catch (Exception ignored) {}
        return result;
    }

    private PriorityRecommendation calculateRecommendation(PriorityAnalysis analysis) {
        // Взвешенная оценка
        double weightedScore = 
                analysis.getTypeScore() * 0.2 +
                analysis.getExecutionScore() * 0.2 +
                analysis.getContentScore() * 0.6;

        // Определяем рекомендованный приоритет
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

        // Проверяем, нужно ли изменить текущий приоритет
        boolean changeNeeded = !recommendedPriority.equals(analysis.getCurrentPriority());

        // Формируем обоснование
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

    private AgentResult buildResult(
            TestCase testCase, 
            PriorityAnalysis analysis, 
            PriorityRecommendation recommendation) {
        
        Map<String, Object> data = new HashMap<>();
        data.put("testCaseId", testCase.getId());
        data.put("testCaseTitle", testCase.getTitle());
        data.put("currentPriority", recommendation.getCurrentPriority());
        data.put("recommendedPriority", recommendation.getRecommendedPriority());
        data.put("changeNeeded", recommendation.isChangeNeeded());
        data.put("confidence", recommendation.getConfidence());
        data.put("weightedScore", recommendation.getWeightedScore());
        data.put("reasons", recommendation.getReasons());
        data.put("businessImpact", analysis.getBusinessImpact());
        data.put("riskFactors", analysis.getRiskFactors());

        // Детальные оценки
        Map<String, Double> scores = new HashMap<>();
        scores.put("typeScore", analysis.getTypeScore());
        scores.put("executionScore", analysis.getExecutionScore());
        scores.put("contentScore", analysis.getContentScore());
        data.put("scores", scores);

        Map<String, Object> metrics = new HashMap<>();
        metrics.put("analysisTimeMs", System.currentTimeMillis());

        return success(data, metrics);
    }

    // ==================== Inner Classes ====================

    @lombok.Data
    private static class PriorityAnalysis {
        private double typeScore;
        private String currentPriority;
        private double executionScore;
        private double contentScore;
        private String businessImpact;
        private List<String> riskFactors = new ArrayList<>();
    }

    @lombok.Data
    private static class ContentAnalysis {
        private double contentScore;
        private String businessImpact;
        private List<String> riskFactors = new ArrayList<>();
    }

    @lombok.Data
    private static class PriorityRecommendation {
        private String recommendedPriority;
        private String currentPriority;
        private boolean changeNeeded;
        private int confidence;
        private double weightedScore;
        private List<String> reasons = new ArrayList<>();
    }
}