package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.domain.metriccatalog.entity.AgentOpsMetricDefinition;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

@Service
public class SignalMetricAliasService {

    public SignalProfile resolve(
            String signalCode,
            String displayName,
            String unit,
            List<String> metricCodes,
            Map<String, AgentOpsMetricDefinition> metricDefinitions
    ) {
        String normalizedSignal = normalize(signalCode);
        LinkedHashSet<String> affectedMetrics = new LinkedHashSet<>();
        for (String code : safeList(metricCodes)) {
            String normalized = normalize(code);
            if (!normalized.isBlank()) {
                affectedMetrics.add(normalized);
            }
        }
        if (affectedMetrics.isEmpty() && metricDefinitions.containsKey(normalizedSignal)) {
            affectedMetrics.add(normalizedSignal);
        }
        metricDefinitions.values().stream()
                .filter(Objects::nonNull)
                .filter(metric -> normalizedSignal.equals(normalize(metric.getSignalSource())))
                .map(AgentOpsMetricDefinition::getCode)
                .map(this::normalize)
                .filter(code -> !code.isBlank())
                .forEach(affectedMetrics::add);

        String resolvedDirection = null;
        for (String metricCode : affectedMetrics) {
            AgentOpsMetricDefinition metric = metricDefinitions.get(metricCode);
            if (metric != null && metric.getDirection() != null && !metric.getDirection().isBlank()) {
                resolvedDirection = metric.getDirection();
                break;
            }
        }

        String resolvedUnit = firstNonBlank(unit, firstMetricUnit(affectedMetrics, metricDefinitions), "score");
        String resolvedDisplayName = firstNonBlank(displayName, humanize(signalCode));
        return new SignalProfile(
                normalizedSignal,
                resolvedDisplayName,
                resolvedUnit,
                resolvedDirection,
                new ArrayList<>(affectedMetrics)
        );
    }

    private String firstMetricUnit(LinkedHashSet<String> affectedMetrics, Map<String, AgentOpsMetricDefinition> metricDefinitions) {
        for (String metricCode : affectedMetrics) {
            AgentOpsMetricDefinition metric = metricDefinitions.get(metricCode);
            if (metric != null && metric.getUnit() != null && !metric.getUnit().isBlank()) {
                return metric.getUnit();
            }
        }
        return null;
    }

    private String humanize(String code) {
        String value = code == null ? "сигнал" : code.replace('_', ' ').trim();
        if (value.isBlank()) {
            return "Сигнал";
        }
        return "Сигнал " + value;
    }

    private String normalize(String code) {
        return code == null ? "" : code.trim().toLowerCase(Locale.ROOT);
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return null;
    }

    private List<String> safeList(List<String> values) {
        return values == null ? List.of() : values;
    }

    public record SignalProfile(
            String signalCode,
            String displayName,
            String unit,
            String direction,
            List<String> affectedMetricCodes
    ) {
    }
}
