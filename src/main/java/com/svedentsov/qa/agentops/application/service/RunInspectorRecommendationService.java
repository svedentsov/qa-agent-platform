package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.RunInspectorResponse;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
public class RunInspectorRecommendationService {

    public List<RunInspectorResponse.RunRecommendationDto> buildRecommendations(
            List<RunInspectorResponse.RunAnomalyDto> anomalies,
            List<RunInspectorResponse.MissingSignalDto> missingSignals,
            List<RunInspectorResponse.SuspiciousValueDto> suspiciousValues,
            List<RunInspectorResponse.TriggeredCheckDto> triggeredChecks
    ) {
        Map<String, RunInspectorResponse.RunRecommendationDto> recommendations = new LinkedHashMap<>();
        for (RunInspectorResponse.TriggeredCheckDto triggeredCheck : triggeredChecks == null ? List.<RunInspectorResponse.TriggeredCheckDto>of() : triggeredChecks) {
            RunInspectorResponse.RunRecommendationDto recommendation = recommendationForTriggeredCheck(triggeredCheck);
            recommendations.putIfAbsent(recommendation.code(), recommendation);
        }
        for (RunInspectorResponse.RunAnomalyDto anomaly : anomalies == null ? List.<RunInspectorResponse.RunAnomalyDto>of() : anomalies) {
            RunInspectorResponse.RunRecommendationDto recommendation = recommendationForAnomaly(anomaly);
            recommendations.putIfAbsent(recommendation.code(), recommendation);
        }
        for (RunInspectorResponse.SuspiciousValueDto suspiciousValue : suspiciousValues == null ? List.<RunInspectorResponse.SuspiciousValueDto>of() : suspiciousValues) {
            RunInspectorResponse.RunRecommendationDto recommendation = recommendationForSuspiciousValue(suspiciousValue);
            recommendations.putIfAbsent(recommendation.code(), recommendation);
        }
        for (RunInspectorResponse.MissingSignalDto missingSignal : missingSignals == null ? List.<RunInspectorResponse.MissingSignalDto>of() : missingSignals) {
            RunInspectorResponse.RunRecommendationDto recommendation = recommendationForMissingSignal(missingSignal);
            recommendations.putIfAbsent(recommendation.code(), recommendation);
        }
        return new ArrayList<>(recommendations.values());
    }

    public List<RunInspectorResponse.RunRecommendationDto> buildRecommendations(
            List<RunInspectorResponse.RunAnomalyDto> anomalies,
            List<RunInspectorResponse.MissingSignalDto> missingSignals
    ) {
        return buildRecommendations(anomalies, missingSignals, List.of(), List.of());
    }

    private RunInspectorResponse.RunRecommendationDto recommendationForTriggeredCheck(RunInspectorResponse.TriggeredCheckDto check) {
        String target = firstNonBlank(check.signalCode(), check.metricCode(), check.code(), "hard_gate");
        String title = "structured_output".equalsIgnoreCase(target)
                || normalize(check.code()).contains("structured_output")
                ? "Включить структурированный вывод"
                : "Устранить нарушение проверки";
        String description = firstNonBlank(
                translateKnownDescription(check.description()),
                "Проверьте правило " + check.code() + " и исправьте входные данные запуска."
        );
        return recommendation(
                "fix_check_" + normalize(check.code()),
                title,
                description,
                "critical".equalsIgnoreCase(check.severity()) ? "high" : firstNonBlank(check.severity(), "high"),
                check.signalCode(),
                check.metricCode(),
                check.scoreImpact()
        );
    }

    private RunInspectorResponse.RunRecommendationDto recommendationForAnomaly(RunInspectorResponse.RunAnomalyDto anomaly) {
        String target = firstNonBlank(anomaly.metricCode(), anomaly.signalCode(), anomaly.code(), "аномалия");
        return recommendation(
                "review_" + normalize(target),
                "Проверить " + target,
                firstNonBlank(
                        translateKnownDescription(anomaly.explanation()),
                        "Проверьте конфигурацию метрики и исходные данные запуска."
                ),
                anomaly.severity(),
                anomaly.signalCode(),
                anomaly.metricCode(),
                anomaly.scoreImpact()
        );
    }

    private RunInspectorResponse.RunRecommendationDto recommendationForMissingSignal(RunInspectorResponse.MissingSignalDto missingSignal) {
        return recommendation(
                "restore_signal_" + normalize(missingSignal.signalCode()),
                missingSignal.delayed() ? "Настроить сбор задержанного сигнала" : "Восстановить сбор обязательного сигнала",
                translateKnownDescription(missingSignal.recommendation()),
                missingSignal.delayed() ? "medium" : "high",
                missingSignal.signalCode(),
                null,
                missingSignal.scoreImpact()
        );
    }

    private RunInspectorResponse.RunRecommendationDto recommendationForSuspiciousValue(RunInspectorResponse.SuspiciousValueDto suspiciousValue) {
        String signalName = firstNonBlank(suspiciousValue.displayName(), suspiciousValue.signalCode(), "сигнал");
        String title = "Проверить сигнал «" + signalName + "»";
        String description = firstNonBlank(
                translateKnownDescription(suspiciousValue.reason()),
                "Проверьте источник сигнала, настроенные пороги качества и связанные события трассировки."
        );
        return recommendation(
                "review_suspicious_" + normalize(suspiciousValue.signalCode()),
                title,
                description,
                "high".equalsIgnoreCase(suspiciousValue.severity()) ? "high" : "medium",
                suspiciousValue.signalCode(),
                null,
                null
        );
    }

    private RunInspectorResponse.RunRecommendationDto recommendation(
            String code,
            String title,
            String description,
            String priority,
            String signalCode,
            String metricCode,
            BigDecimal expectedImpact
    ) {
        return RunInspectorResponse.RunRecommendationDto.builder()
                .code(code)
                .title(title)
                .description(description)
                .priority(priority == null || priority.isBlank() ? "medium" : priority)
                .signalCode(signalCode)
                .metricCode(metricCode)
                .traceEventId(null)
                .expectedImpact(expectedImpact == null ? null : expectedImpact.abs())
                .build();
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private String normalize(String value) {
        if (value == null || value.isBlank()) {
            return "recommendation";
        }
        return value.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]+", "_");
    }

    private String translateKnownDescription(String value) {
        if (value == null || value.isBlank()) {
            return value;
        }
        return switch (value) {
            case "Structured output is required." -> "Требуется структурированный вывод.";
            case "Structured output is required before schema-sensitive quality metrics are trusted." ->
                    "Структурированный вывод обязателен перед расчётом метрик, зависящих от схемы ответа.";
            case "Check external API latency." -> "Проверьте задержку внешнего API.";
            case "Collect post-chat survey." -> "Соберите опрос после диалога.";
            case "Survey response is delayed." -> "Ответ на опрос задерживается.";
            case "Latency is above threshold." -> "Задержка выше порога.";
            case "Latency is above the configured operational threshold." ->
                    "Задержка выше настроенного операционного порога.";
            case "Total token usage is above the configured budget for this run pattern." ->
                    "Общее использование токенов выше бюджета для этого типа запуска.";
            case "Run cost is above the configured attention threshold." ->
                    "Стоимость запуска выше настроенного порога внимания.";
            case "Tool call duration is above the operational budget." ->
                    "Длительность вызова инструмента выше операционного бюджета.";
            case "Structured output is false while the run may be expected to produce a schema-compliant response." ->
                    "Структурированный вывод отключён, хотя запуск должен вернуть ответ по схеме.";
            default -> value;
        };
    }
}
