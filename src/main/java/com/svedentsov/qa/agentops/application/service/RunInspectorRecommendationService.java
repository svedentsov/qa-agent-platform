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
            List<RunInspectorResponse.MissingSignalDto> missingSignals
    ) {
        Map<String, RunInspectorResponse.RunRecommendationDto> recommendations = new LinkedHashMap<>();
        for (RunInspectorResponse.RunAnomalyDto anomaly : anomalies == null ? List.<RunInspectorResponse.RunAnomalyDto>of() : anomalies) {
            RunInspectorResponse.RunRecommendationDto recommendation = recommendationForAnomaly(anomaly);
            recommendations.putIfAbsent(recommendation.code(), recommendation);
        }
        for (RunInspectorResponse.MissingSignalDto missingSignal : missingSignals == null ? List.<RunInspectorResponse.MissingSignalDto>of() : missingSignals) {
            RunInspectorResponse.RunRecommendationDto recommendation = recommendationForMissingSignal(missingSignal);
            recommendations.putIfAbsent(recommendation.code(), recommendation);
        }
        return new ArrayList<>(recommendations.values());
    }

    private RunInspectorResponse.RunRecommendationDto recommendationForAnomaly(RunInspectorResponse.RunAnomalyDto anomaly) {
        String target = firstNonBlank(anomaly.metricCode(), anomaly.signalCode(), anomaly.code(), "аномалия");
        return recommendation(
                "review_" + normalize(target),
                "Проверить " + target,
                firstNonBlank(anomaly.explanation(), "Проверьте конфигурацию метрики и исходные данные запуска."),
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
                missingSignal.recommendation(),
                missingSignal.delayed() ? "medium" : "high",
                missingSignal.signalCode(),
                null,
                missingSignal.scoreImpact()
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
            return "unknown";
        }
        return value.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]+", "_");
    }
}
