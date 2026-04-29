package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.domain.metrics.readmodel.AgentRunReadModel;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class AgentMetricsLatencyCalculator {

    public BigDecimal p95Seconds(Collection<AgentRunReadModel> runs) {
        return p95SecondsFromMillis(runs.stream()
                .map(AgentRunReadModel::durationMs)
                .filter(duration -> duration != null && duration >= 0)
                .toList());
    }

    public Map<String, BigDecimal> p95SecondsByAgent(Collection<AgentRunReadModel> runs) {
        return groupedP95Seconds(runs, run -> safeKey(run.agentName()));
    }

    public Map<String, BigDecimal> p95SecondsByLevel(Collection<AgentRunReadModel> runs) {
        return groupedP95Seconds(runs, run -> safeKey(run.agentLevel()));
    }

    public int countSlaBreaches(Collection<AgentRunReadModel> runs, BigDecimal thresholdSeconds) {
        if (thresholdSeconds == null) {
            return 0;
        }
        BigDecimal thresholdMs = thresholdSeconds.multiply(BigDecimal.valueOf(1000));
        return (int) runs.stream()
                .map(AgentRunReadModel::durationMs)
                .filter(duration -> duration != null && duration >= 0)
                .map(BigDecimal::valueOf)
                .filter(duration -> duration.compareTo(thresholdMs) > 0)
                .count();
    }

    private Map<String, BigDecimal> groupedP95Seconds(
            Collection<AgentRunReadModel> runs,
            Function<AgentRunReadModel, String> keyExtractor
    ) {
        return runs.stream()
                .filter(run -> run.durationMs() != null && run.durationMs() >= 0)
                .collect(Collectors.groupingBy(
                        keyExtractor,
                        Collectors.mapping(AgentRunReadModel::durationMs, Collectors.collectingAndThen(
                                Collectors.toList(),
                                this::p95SecondsFromMillis
                        ))
                ));
    }

    private BigDecimal p95SecondsFromMillis(List<Long> millis) {
        if (millis == null || millis.isEmpty()) {
            return null;
        }
        List<Long> sorted = millis.stream()
                .sorted(Comparator.naturalOrder())
                .toList();
        int index = Math.max(0, (int) Math.ceil(sorted.size() * 0.95d) - 1);
        return BigDecimal.valueOf(sorted.get(index))
                .divide(BigDecimal.valueOf(1000), 3, RoundingMode.HALF_UP)
                .stripTrailingZeros();
    }

    private String safeKey(String value) {
        return value == null || value.isBlank() ? "UNKNOWN" : value.trim();
    }
}
