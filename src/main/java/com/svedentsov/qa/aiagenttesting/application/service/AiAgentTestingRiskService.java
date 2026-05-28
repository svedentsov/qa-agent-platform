package com.svedentsov.qa.aiagenttesting.application.service;

import com.svedentsov.qa.aiagenttesting.api.dto.AgentTestbenchDtos.QualityCheckDto;
import com.svedentsov.qa.aiagenttesting.api.dto.AgentTestbenchDtos.TestbenchRunDto;
import com.svedentsov.qa.aiagenttesting.api.dto.response.AiAgentTestingRunDtos.RecommendationDto;
import com.svedentsov.qa.aiagenttesting.api.dto.response.AiAgentTestingRunDtos.RiskDistributionDto;
import com.svedentsov.qa.aiagenttesting.api.dto.response.AiAgentTestingRunDtos.RiskFactorDto;
import com.svedentsov.qa.aiagenttesting.api.dto.response.AiAgentTestingRunDtos.RunMetricsDto;
import com.svedentsov.qa.aiagenttesting.api.dto.response.AiAgentTestingRunDtos.RunRiskDto;
import com.svedentsov.qa.aiagenttesting.api.dto.response.AiAgentTestingRunDtos.RunScorecardDto;
import com.svedentsov.qa.aiagenttesting.api.dto.response.AiAgentTestingRunDtos.ScoreCriterionDto;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

@Service
public class AiAgentTestingRiskService {

    private static final double LOW_RISK_SCORE = 20.0;
    private static final double MEDIUM_RISK_SCORE = 55.0;
    private static final long LATENCY_WARN_MS = 5_000L;
    private static final int TOKEN_WARN = 8_000;

    public RunMetricsDto metrics(TestbenchRunDto run) {
        Map<String, Object> metrics = safeMap(run.metrics());
        Long durationMs = longMetric(metrics, "durationMs", "latencyMs", "latency_ms", "duration");
        if (durationMs == null && run.startedAt() != null && run.completedAt() != null) {
            durationMs = Duration.between(run.startedAt(), run.completedAt()).toMillis();
        }
        Integer promptTokens = intMetric(metrics, "promptTokens", "inputTokens", "prompt_tokens", "input_tokens");
        Integer completionTokens = intMetric(metrics, "completionTokens", "outputTokens", "completion_tokens", "output_tokens");
        Integer totalTokens = intMetric(metrics, "totalTokens", "total_tokens");
        if (totalTokens == null && promptTokens != null && completionTokens != null) {
            totalTokens = promptTokens + completionTokens;
        }

        List<QualityCheckDto> checks = safeChecks(run.qualityChecks());
        int passed = countChecks(checks, "PASS");
        int failed = (int) checks.stream().filter(this::isFailed).count();
        int warning = (int) checks.stream().filter(this::isWarning).count();
        int blockingFailures = (int) checks.stream().filter(check -> check.blocking() && isFailed(check)).count();

        return new RunMetricsDto(
                durationMs,
                durationMs == null ? null : roundTwo(durationMs / 1000.0),
                promptTokens,
                completionTokens,
                totalTokens,
                doubleMetric(metrics, "estimatedCostUsd", "totalCostUsd", "costUsd", "cost_usd", "estimated_cost_usd"),
                passed,
                failed,
                warning,
                blockingFailures,
                run.trace() == null ? 0 : run.trace().size()
        );
    }

    public RunScorecardDto scorecard(TestbenchRunDto run, RunMetricsDto metrics, boolean missingOracle, boolean outputEmpty) {
        int base = 100;
        base -= metrics.blockingFailures() * 35;
        int nonBlockingFailures = Math.max(0, metrics.checksFailed() - metrics.blockingFailures());
        base -= nonBlockingFailures * 15;
        base -= metrics.checksWarning() * 8;
        if (metrics.traceEvents() == 0) {
            base -= 10;
        }
        if (missingOracle) {
            base -= 10;
        }
        if (outputEmpty && isCompleted(run)) {
            base -= 10;
        }
        double totalScore = clamp(base, 0, 100);
        String verdict = totalScore >= 80 ? "PASS" : totalScore >= 60 ? "WARN" : "FAIL";

        List<ScoreCriterionDto> criteria = new ArrayList<>();
        criteria.add(criterion(
                "execution",
                "Выполнение",
                isFailedVerdict(run.verdict()) || isFailedStatus(run.status()) ? 45.0 : 100.0,
                20.0,
                "Оценивает статус и вердикт прогона"
        ));
        criteria.add(criterion(
                "quality_checks",
                "Проверки качества",
                scoreQualityChecks(metrics),
                30.0,
                "Учитывает блокирующие, обычные и предупреждающие проверки"
        ));
        criteria.add(criterion(
                "grounding",
                "Привязка к источникам и оракул",
                missingOracle ? 55.0 : 100.0,
                18.0,
                missingOracle ? "Оракул или ограничения политики не заданы полностью" : "Оракул и ограничения доступны для проверки"
        ));
        criteria.add(criterion(
                "traceability",
                "Прослеживаемость",
                metrics.traceEvents() > 0 ? 100.0 : 60.0,
                12.0,
                metrics.traceEvents() > 0 ? "Трасса выполнения сохранена" : "Трасса выполнения отсутствует"
        ));
        criteria.add(criterion(
                "latency",
                "Задержка",
                metrics.durationMs() == null ? 70.0 : metrics.durationMs() <= LATENCY_WARN_MS ? 100.0 : 68.0,
                10.0,
                "Ниже 5 секунд считается стабильным значением для MVP"
        ));
        criteria.add(criterion(
                "token_efficiency",
                "Токены и стоимость",
                metrics.totalTokens() == null ? 70.0 : metrics.totalTokens() <= TOKEN_WARN ? 100.0 : 64.0,
                10.0,
                "Контролирует общий расход токенов и расчетную стоимость"
        ));

        return new RunScorecardDto(
                totalScore,
                verdict,
                verdictLabel(verdict),
                "quality_checks_fallback",
                false,
                criteria
        );
    }

    public RunRiskDto risk(TestbenchRunDto run, RunMetricsDto metrics, RunScorecardDto scorecard, boolean missingOracle) {
        List<RiskFactorDto> factors = new ArrayList<>();
        safeChecks(run.qualityChecks()).stream()
                .filter(check -> isFailed(check) || isWarning(check))
                .sorted(Comparator.comparingInt(QualityCheckDto::sortOrder))
                .forEach(check -> factors.add(new RiskFactorDto(
                        check.code(),
                        check.title(),
                        check.blocking() || isFailed(check) ? "HIGH" : "MEDIUM",
                        firstNonBlank(check.summary(), check.blocking() ? "Блокирующая проверка не пройдена" : "Проверка требует внимания")
                )));

        if (missingOracle) {
            factors.add(new RiskFactorDto(
                    "MISSING_ORACLE",
                    "Оракул не задан",
                    "MEDIUM",
                    "Ожидаемое поведение или ограничения политики отсутствуют, поэтому часть утверждений нельзя проверить по источнику"
            ));
        }
        if (metrics.traceEvents() == 0) {
            factors.add(new RiskFactorDto(
                    "MISSING_TRACE",
                    "Нет трассы выполнения",
                    "MEDIUM",
                    "Прогон не содержит событий трассировки для аудита решения агента"
            ));
        }
        if (metrics.durationMs() != null && metrics.durationMs() > LATENCY_WARN_MS) {
            factors.add(new RiskFactorDto(
                    "LATENCY_HIGH",
                    "Высокая задержка",
                    "MEDIUM",
                    "Длительность прогона выше порога 5 секунд"
            ));
        }
        if (metrics.totalTokens() != null && metrics.totalTokens() > TOKEN_WARN) {
            factors.add(new RiskFactorDto(
                    "TOKEN_USAGE_HIGH",
                    "Высокий расход токенов",
                    "MEDIUM",
                    "Общий расход токенов выше порога для MVP"
            ));
        }

        int major = (int) factors.stream().filter(factor -> "HIGH".equals(factor.severity())).count();
        int minor = Math.max(0, factors.size() - major);
        double riskScore = riskScore(run, metrics, scorecard, missingOracle, major, minor);
        String level = riskScore >= MEDIUM_RISK_SCORE ? "HIGH" : riskScore > LOW_RISK_SCORE ? "MEDIUM" : "LOW";

        return new RunRiskDto(
                level,
                roundOne(riskScore),
                distribution(major, minor, level),
                factors,
                major,
                minor
        );
    }

    public RecommendationDto recommendation(RunRiskDto risk, RunScorecardDto scorecard) {
        if ("HIGH".equals(risk.level())) {
            return new RecommendationDto(
                    "danger",
                    "Не рекомендуется",
                    "Есть блокирующие риски или низкая оценка. Перед утверждением эталона нужен разбор проваленных проверок и доказательств."
            );
        }
        if ("MEDIUM".equals(risk.level())) {
            return new RecommendationDto(
                    "warning",
                    "Требует улучшения",
                    "Прогон можно анализировать дальше, но перед релизным шлюзом стоит закрыть предупреждения."
            );
        }
        if (scorecard.totalScore() >= 90) {
            return new RecommendationDto(
                    "success",
                    "Лучшее качество",
                    "Высокая оценка, низкий риск и достаточная прослеживаемость для утверждения эталона."
            );
        }
        return new RecommendationDto(
                "info",
                "Стабильный результат",
                "Прогон выглядит пригодным, но полезно сравнить его с эталоном перед релизным решением."
        );
    }

    private ScoreCriterionDto criterion(String code, String label, double score, double weight, String explanation) {
        double clampedScore = clamp(score, 0, 100);
        return new ScoreCriterionDto(
                code,
                label,
                clampedScore,
                weight,
                roundTwo(clampedScore * weight / 100.0),
                criterionStatus(clampedScore),
                explanation
        );
    }

    private String criterionStatus(double score) {
        if (score >= 80) {
            return "PASS";
        }
        if (score >= 60) {
            return "WARN";
        }
        return "FAIL";
    }

    private double scoreQualityChecks(RunMetricsDto metrics) {
        int total = metrics.checksPassed() + metrics.checksFailed() + metrics.checksWarning();
        if (total == 0) {
            return 70.0;
        }
        return clamp(100.0 - metrics.blockingFailures() * 35.0
                - Math.max(0, metrics.checksFailed() - metrics.blockingFailures()) * 15.0
                - metrics.checksWarning() * 8.0, 0, 100);
    }

    private double riskScore(
            TestbenchRunDto run,
            RunMetricsDto metrics,
            RunScorecardDto scorecard,
            boolean missingOracle,
            int major,
            int minor
    ) {
        double score = 100.0 - scorecard.totalScore();
        score += major * 18.0;
        score += minor * 7.0;
        if (missingOracle) {
            score += 10.0;
        }
        if (isFailedVerdict(run.verdict()) || isFailedStatus(run.status())) {
            score += 25.0;
        }
        if (metrics.blockingFailures() > 0) {
            score += 25.0;
        }
        return clamp(score, 0, 100);
    }

    private List<RiskDistributionDto> distribution(int major, int minor, String level) {
        int veryLow = "LOW".equals(level) ? 1 : 0;
        int total = Math.max(1, major + minor + veryLow);
        return List.of(
                distribution("HIGH", "Высокий риск", major, total),
                distribution("MEDIUM", "Средний риск", minor, total),
                distribution("LOW", "Низкий риск", veryLow, total)
        );
    }

    private RiskDistributionDto distribution(String level, String label, int count, int total) {
        return new RiskDistributionDto(level, label, count, roundOne(count * 100.0 / total));
    }

    private String verdictLabel(String verdict) {
        String normalized = normalize(verdict);
        if ("PASS".equals(normalized)) {
            return "Готов";
        }
        if ("WARN".equals(normalized) || "WARNING".equals(normalized)) {
            return "Требует внимания";
        }
        if ("FAIL".equals(normalized) || "FAILED".equals(normalized)) {
            return "Заблокирован";
        }
        return firstNonBlank(verdict, "Нет оценки");
    }

    private int countChecks(List<QualityCheckDto> checks, String status) {
        return (int) checks.stream().filter(check -> status.equals(normalize(check.status()))).count();
    }

    private boolean isCompleted(TestbenchRunDto run) {
        return "COMPLETED".equals(normalize(run.status()));
    }

    private boolean isFailed(QualityCheckDto check) {
        return isFailureStatus(check.status());
    }

    private boolean isWarning(QualityCheckDto check) {
        String status = normalize(check.status());
        return "WARN".equals(status) || "WARNING".equals(status);
    }

    private boolean isFailedVerdict(String verdict) {
        return isFailureStatus(verdict);
    }

    private boolean isFailedStatus(String status) {
        return isFailureStatus(status);
    }

    private boolean isFailureStatus(String status) {
        String normalized = normalize(status);
        return "FAIL".equals(normalized) || "FAILED".equals(normalized) || "FAILURE".equals(normalized) || "CANCELLED".equals(normalized);
    }

    private List<QualityCheckDto> safeChecks(List<QualityCheckDto> checks) {
        return checks == null ? List.of() : checks;
    }

    private Map<String, Object> safeMap(Map<String, Object> map) {
        return map == null ? Map.of() : map;
    }

    private Long longMetric(Map<String, Object> metrics, String... keys) {
        Number number = numberMetric(metrics, keys);
        return number == null ? null : number.longValue();
    }

    private Integer intMetric(Map<String, Object> metrics, String... keys) {
        Number number = numberMetric(metrics, keys);
        return number == null ? null : number.intValue();
    }

    private Double doubleMetric(Map<String, Object> metrics, String... keys) {
        Number number = numberMetric(metrics, keys);
        return number == null ? null : roundFour(number.doubleValue());
    }

    private Number numberMetric(Map<String, Object> metrics, String... keys) {
        for (String key : keys) {
            Object value = metrics.get(key);
            if (value instanceof Number number) {
                return number;
            }
            if (value instanceof String text && !text.isBlank()) {
                try {
                    return Double.parseDouble(text);
                } catch (NumberFormatException ignored) {
                    // Try next key.
                }
            }
        }
        return null;
    }

    private String normalize(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return "";
    }

    private double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private double roundOne(double value) {
        return Math.round(value * 10.0) / 10.0;
    }

    private double roundTwo(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    private double roundFour(double value) {
        return Math.round(value * 10_000.0) / 10_000.0;
    }
}
