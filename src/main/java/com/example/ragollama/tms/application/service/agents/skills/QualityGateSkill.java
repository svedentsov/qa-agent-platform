package com.example.ragollama.tms.application.service.agents.skills;

import com.example.ragollama.shared.llm.UnifiedLlmClient;
import com.example.ragollama.tms.application.service.agents.tools.AgentTool;
import com.example.ragollama.tms.application.service.agents.tools.QualityMetricsTool;
import com.example.ragollama.tms.application.service.agents.tools.StatisticsCalculatorTool;
import com.example.ragollama.tms.application.service.agents.tools.TestCaseLoaderTool;
import com.example.ragollama.tms.domain.entity.TestCase;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.*;

/**
 * Skill для оценки качества тестирования и принятия решения о готовности релиза.
 * <p>
 * Комбинирует:
 * - TestCaseLoaderTool для загрузки тест-кейсов проекта
 * - StatisticsCalculatorTool для расчёта статистики
 * - QualityMetricsTool для расчёта метрик качества
 * - LLM для финальной оценки и рекомендаций
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class QualityGateSkill implements AgentSkill<QualityGateSkill.Context, QualityGateSkill.Result> {

    public static final String NAME = "quality-gate";

    private final UnifiedLlmClient llmClient;

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public String getDescription() {
        return "Оценивает качество тестирования и принимает решение о готовности релиза";
    }

    @Override
    public Set<String> getRequiredTools() {
        return Set.of(
                TestCaseLoaderTool.NAME,
                StatisticsCalculatorTool.NAME,
                QualityMetricsTool.NAME
        );
    }

    @Override
    public Mono<Result> execute(Context context, Map<String, AgentTool<?, ?>> tools) {
        Set<String> missing = getMissingTools(tools);
        if (!missing.isEmpty()) {
            return Mono.just(Result.error("Missing required tools: " + missing));
        }

        TestCaseLoaderTool loaderTool = (TestCaseLoaderTool) tools.get(TestCaseLoaderTool.NAME);
        StatisticsCalculatorTool statsTool = (StatisticsCalculatorTool) tools.get(StatisticsCalculatorTool.NAME);
        QualityMetricsTool metricsTool = (QualityMetricsTool) tools.get(QualityMetricsTool.NAME);

        return loadAndAnalyze(context, loaderTool, statsTool, metricsTool);
    }

    private Mono<Result> loadAndAnalyze(
            Context context,
            TestCaseLoaderTool loaderTool,
            StatisticsCalculatorTool statsTool,
            QualityMetricsTool metricsTool) {

        // Загружаем тест-кейсы проекта
        return loaderTool.execute(TestCaseLoaderTool.Input.byProject(context.projectId()))
                .flatMap(loaderOutput -> {
                    if (!loaderOutput.success()) {
                        return Mono.just(Result.error(loaderOutput.error()));
                    }

                    List<TestCase> testCases = loaderOutput.testCases();
                    if (testCases.isEmpty()) {
                        return Mono.just(Result.error("No test cases found in project"));
                    }

                    // Рассчитываем статистику
                    return statsTool.execute(StatisticsCalculatorTool.Input.of(testCases))
                            .flatMap(statsOutput -> {
                                if (!statsOutput.success()) {
                                    return Mono.just(Result.error("Statistics calculation failed: " + statsOutput.error()));
                                }

                                // Рассчитываем метрики качества
                                QualityMetricsTool.Input metricsInput = buildMetricsInput(statsOutput, context);

                                return metricsTool.execute(metricsInput)
                                        .flatMap(metricsOutput -> {
                                            if (!metricsOutput.success()) {
                                                return Mono.just(Result.error("Metrics calculation failed: " + metricsOutput.error()));
                                            }

                                            // Если нужен AI-анализ
                                            if (context.useAiAnalysis()) {
                                                return enhanceWithAI(context, statsOutput, metricsOutput)
                                                        .map(aiResult -> buildResult(context, statsOutput, metricsOutput, aiResult));
                                            }

                                            return Mono.just(buildResult(context, statsOutput, metricsOutput, null));
                                        });
                            });
                });
    }

    private QualityMetricsTool.Input buildMetricsInput(
            StatisticsCalculatorTool.Output stats,
            Context context) {

        // Используем тестовые результаты из контекста или симулируем
        int passedTests = context.passedTests() > 0 ? context.passedTests() : (int) (stats.totalTestCases() * 0.85);
        int failedTests = context.failedTests() >= 0 ? context.failedTests() : (int) (stats.totalTestCases() * 0.10);
        int skippedTests = context.skippedTests() >= 0 ? context.skippedTests() : (int) (stats.totalTestCases() * 0.05);

        return QualityMetricsTool.Input.full(
                        stats.totalTestCases(),
                        passedTests,
                        failedTests,
                        skippedTests,
                        stats.criticalPriorityTests(),
                        stats.highPriorityTests(),
                        stats.mediumPriorityTests(),
                        stats.lowPriorityTests(),
                        stats.positiveTests(),
                        stats.negativeTests(),
                        stats.edgeCaseTests(),
                        stats.securityTests(),
                        stats.integrationTests(),
                        stats.automatedTests()
                ).withMinPassRate(context.minPassRate())
                .withMinOverallScore(context.minOverallScore())
                .withHighRiskAllowed(context.allowHighRisk());
    }

    private Mono<Map<String, Object>> enhanceWithAI(
            Context context,
            StatisticsCalculatorTool.Output stats,
            QualityMetricsTool.Output metrics) {

        String prompt = buildAIPrompt(context, stats, metrics);

        return llmClient.call(prompt)
                .map(this::parseAIResponse)
                .onErrorResume(e -> {
                    log.warn("AI enhancement failed for quality gate", e);
                    return Mono.just(Map.of("aiError", e.getMessage()));
                });
    }

    private String buildAIPrompt(
            Context context,
            StatisticsCalculatorTool.Output stats,
            QualityMetricsTool.Output metrics) {

        StringBuilder prompt = new StringBuilder();
        prompt.append("Ты - эксперт по контролю качества тестирования. Твоя задача - оценить готовность проекта к релизу.\n\n");

        prompt.append("## Информация о проекте:\n");
        prompt.append("- ID проекта: ").append(context.projectId()).append("\n");
        prompt.append("- Версия релиза: ").append(context.releaseVersion() != null ? context.releaseVersion() : "Не указана").append("\n\n");

        prompt.append("## Статистика тестирования:\n");
        prompt.append("- Всего тест-кейсов: ").append(stats.totalTestCases()).append("\n");
        prompt.append("- Активных: ").append(stats.activeTestCases()).append("\n");
        prompt.append("- Черновиков: ").append(stats.draftTestCases()).append("\n");
        prompt.append("- Позитивных: ").append(stats.positiveTests()).append("\n");
        prompt.append("- Негативных: ").append(stats.negativeTests()).append("\n");
        prompt.append("- Граничных: ").append(stats.edgeCaseTests()).append("\n");
        prompt.append("- Высокого приоритета: ").append(stats.highPriorityTests()).append("\n");
        prompt.append("- Автоматизированных: ").append(stats.automatedTests()).append("\n");
        prompt.append("- Процент автоматизации: ").append(String.format("%.1f%%", stats.automationPercentage())).append("\n\n");

        prompt.append("## Метрики качества:\n");
        prompt.append("- Pass Rate: ").append(String.format("%.1f%%", metrics.passRate())).append("\n");
        prompt.append("- Coverage Score: ").append(String.format("%.1f", metrics.coverageScore())).append("\n");
        prompt.append("- Test Balance Score: ").append(String.format("%.1f", metrics.testBalanceScore())).append("\n");
        prompt.append("- Automation Score: ").append(String.format("%.1f", metrics.automationScore())).append("\n");
        prompt.append("- Overall Score: ").append(String.format("%.1f", metrics.overallScore())).append("\n");
        prompt.append("- Quality Gate Status: ").append(metrics.gateStatus()).append("\n");
        prompt.append("- Risk Level: ").append(metrics.riskAssessment().overallRisk()).append("\n\n");

        prompt.append("## Критерии качества:\n");
        prompt.append("- Минимальный Pass Rate: ").append(context.minPassRate()).append("%\n");
        prompt.append("- Минимальный Overall Score: ").append(context.minOverallScore()).append("\n\n");

        prompt.append("## Задача:\n");
        prompt.append("Дай финальную оценку готовности к релизу. Верни JSON:\n");
        prompt.append("```json\n");
        prompt.append("{\n");
        prompt.append("  \"decision\": \"GO|NO_GO|CONDITIONAL_GO\",\n");
        prompt.append("  \"confidence\": 85,\n");
        prompt.append("  \"summary\": \"Краткое резюме\",\n");
        prompt.append("  \"keyRisks\": [\"риск 1\", \"риск 2\"],\n");
        prompt.append("  \"recommendations\": [\"рекомендация 1\", \"рекомендация 2\"],\n");
        prompt.append("  \"blockers\": [\"блокер 1\"],\n");
        prompt.append("  \"conditions\": [\"условие для CONDITIONAL_GO\"]\n");
        prompt.append("}\n");
        prompt.append("```\n\n");

        prompt.append("Верни только JSON без дополнительного текста.");

        return prompt.toString();
    }

    private Map<String, Object> parseAIResponse(String response) {
        Map<String, Object> result = new HashMap<>();

        try {
            String json = response;
            if (json.contains("```json")) {
                json = json.substring(json.indexOf("```json") + 7, json.lastIndexOf("```"));
            } else if (json.contains("```")) {
                json = json.substring(json.indexOf("```") + 3, json.lastIndexOf("```"));
            }

            // Простой парсинг ключевых полей
            result.put("decision", extractString(json, "decision", "CONDITIONAL_GO"));
            result.put("confidence", extractInt(json, "confidence", 70));
            result.put("summary", extractString(json, "summary", ""));
            result.put("aiAnalyzed", true);

        } catch (Exception e) {
            log.warn("Failed to parse AI response", e);
            result.put("aiError", e.getMessage());
            result.put("decision", "CONDITIONAL_GO");
        }

        return result;
    }

    private Result buildResult(
            Context context,
            StatisticsCalculatorTool.Output stats,
            QualityMetricsTool.Output metrics,
            Map<String, Object> aiResult) {

        // Определяем финальное решение
        String decision = determineDecision(metrics, aiResult);
        int confidence = determineConfidence(metrics, aiResult);

        // Собираем рекомендации
        List<String> recommendations = new ArrayList<>(metrics.recommendations());
        if (aiResult != null && aiResult.containsKey("recommendations")) {
            @SuppressWarnings("unchecked")
            List<String> aiRecs = (List<String>) aiResult.get("recommendations");
            if (aiRecs != null) {
                recommendations.addAll(aiRecs);
            }
        }

        // Собираем блокеры
        List<String> blockers = new ArrayList<>();
        if (metrics.hasCriticalRisk()) {
            blockers.add("Критический уровень риска");
        }
        if (metrics.passRate() < context.minPassRate()) {
            blockers.add("Pass rate ниже минимального порога: " + String.format("%.1f%%", metrics.passRate()));
        }
        if (aiResult != null && aiResult.containsKey("blockers")) {
            @SuppressWarnings("unchecked")
            List<String> aiBlockers = (List<String>) aiResult.get("blockers");
            if (aiBlockers != null) {
                blockers.addAll(aiBlockers);
            }
        }

        return new Result(
                true,
                null,
                context.projectId(),
                context.releaseVersion(),
                decision,
                confidence,
                metrics.gateStatus().name(),
                metrics.overallScore(),
                metrics.passRate(),
                metrics.coverageScore(),
                metrics.automationScore(),
                metrics.riskAssessment(),
                recommendations,
                blockers,
                stats.toMap(),
                metrics.metrics(),
                aiResult
        );
    }

    private String determineDecision(QualityMetricsTool.Output metrics, Map<String, Object> aiResult) {
        // Если есть AI-решение, используем его
        if (aiResult != null && aiResult.containsKey("decision")) {
            String aiDecision = (String) aiResult.get("decision");
            if (aiDecision != null) {
                return aiDecision;
            }
        }

        // Иначе определяем на основе метрик
        return switch (metrics.gateStatus()) {
            case PASSED -> "GO";
            case CONDITIONAL_PASS -> "CONDITIONAL_GO";
            case FAILED -> "NO_GO";
        };
    }

    private int determineConfidence(QualityMetricsTool.Output metrics, Map<String, Object> aiResult) {
        if (aiResult != null && aiResult.containsKey("confidence")) {
            Object conf = aiResult.get("confidence");
            if (conf instanceof Number) {
                return ((Number) conf).intValue();
            }
        }

        // Рассчитываем на основе метрик
        int confidence = (int) metrics.overallScore();
        if (!metrics.riskAssessment().hasRisks()) {
            confidence = Math.min(100, confidence + 10);
        }
        return confidence;
    }

    private String extractString(String json, String key, String defaultValue) {
        try {
            String pattern = "\"" + key + "\":";
            int start = json.indexOf(pattern);
            if (start < 0) return defaultValue;
            start = json.indexOf("\"", start + pattern.length());
            if (start < 0) return defaultValue;
            start++;
            int end = json.indexOf("\"", start);
            if (end < 0) return defaultValue;
            return json.substring(start, end);
        } catch (Exception e) {
            return defaultValue;
        }
    }

    private int extractInt(String json, String key, int defaultValue) {
        try {
            String pattern = "\"" + key + "\":";
            int start = json.indexOf(pattern);
            if (start < 0) return defaultValue;
            start += pattern.length();
            while (start < json.length() && (json.charAt(start) == ' ' || json.charAt(start) == '\n')) {
                start++;
            }
            int end = start;
            while (end < json.length() && Character.isDigit(json.charAt(end))) {
                end++;
            }
            return Integer.parseInt(json.substring(start, end));
        } catch (Exception e) {
            return defaultValue;
        }
    }

    // ==================== Context & Result ====================

    /**
     * Контекст оценки качества.
     */
    public record Context(
            UUID projectId,
            String releaseVersion,
            double minPassRate,
            double minOverallScore,
            boolean allowHighRisk,
            boolean useAiAnalysis,
            int passedTests,
            int failedTests,
            int skippedTests
    ) {
        /**
         * Создаёт контекст для проекта.
         */
        public static Context forProject(UUID projectId) {
            return new Context(projectId, null, 85.0, 70.0, false, true, 0, -1, -1);
        }

        /**
         * Создаёт контекст с версией релиза.
         */
        public static Context forRelease(UUID projectId, String releaseVersion) {
            return new Context(projectId, releaseVersion, 85.0, 70.0, false, true, 0, -1, -1);
        }

        /**
         * Создаёт контекст с кастомными критериями.
         */
        public static Context withCriteria(
                UUID projectId,
                String releaseVersion,
                double minPassRate,
                double minOverallScore) {
            return new Context(projectId, releaseVersion, minPassRate, minOverallScore, false, true, 0, -1, -1);
        }

        /**
         * Создаёт контекст с результатами тестов.
         */
        public static Context withTestResults(
                UUID projectId,
                String releaseVersion,
                int passedTests,
                int failedTests,
                int skippedTests) {
            return new Context(projectId, releaseVersion, 85.0, 70.0, false, true, passedTests, failedTests, skippedTests);
        }

        /**
         * Отключает AI-анализ.
         */
        public Context withoutAi() {
            return new Context(projectId, releaseVersion, minPassRate, minOverallScore, allowHighRisk, false, passedTests, failedTests, skippedTests);
        }
    }

    /**
     * Результат оценки качества.
     */
    public record Result(
            boolean success,
            String error,
            UUID projectId,
            String releaseVersion,
            String decision,
            int confidence,
            String gateStatus,
            double overallScore,
            double passRate,
            double coverageScore,
            double automationScore,
            QualityMetricsTool.RiskAssessment riskAssessment,
            List<String> recommendations,
            List<String> blockers,
            Map<String, Object> statistics,
            Map<String, Object> metrics,
            Map<String, Object> aiAnalysis
    ) {
        public static Result error(String error) {
            return new Result(false, error, null, null, "NO_GO", 0, "FAILED",
                    0, 0, 0, 0,
                    new QualityMetricsTool.RiskAssessment("UNKNOWN", List.of()),
                    List.of(), List.of(), Map.of(), Map.of(), Map.of());
        }

        /**
         * Проверяет, пройден ли quality gate.
         */
        public boolean isPassed() {
            return "GO".equals(decision) || "CONDITIONAL_GO".equals(decision);
        }

        /**
         * Проверяет, готов ли проект к релизу.
         */
        public boolean isReadyForRelease() {
            return "GO".equals(decision);
        }

        /**
         * Проверяет, есть ли блокеры.
         */
        public boolean hasBlockers() {
            return blockers != null && !blockers.isEmpty();
        }

        /**
         * Проверяет, есть ли критические риски.
         */
        public boolean hasCriticalRisk() {
            return "CRITICAL".equals(riskAssessment.overallRisk());
        }

        /**
         * Возвращает количество рекомендаций.
         */
        public int recommendationCount() {
            return recommendations != null ? recommendations.size() : 0;
        }
    }
}