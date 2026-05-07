package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.ScorecardResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScoringSimulationResponse;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

@Service
public class AgentMetricsDriftRiskService {

    private static final Set<String> DRIFT_METRIC_CODES = Set.of(
            "drift_score",
            "baseline_drift",
            "behavioral_drift_rate",
            "prompt_drift_score",
            "model_drift_score",
            "embedding_drift_score",
            "retrieval_drift_score"
    );

    public BigDecimal driftRisk(List<ScorecardResponse> currentScorecards, List<ScorecardResponse> baselineScorecards) {
        BigDecimal explicit = explicitDrift(currentScorecards);
        if (explicit != null) {
            return explicit;
        }
        if (baselineScorecards == null || baselineScorecards.isEmpty()) {
            return null;
        }
        return scoreDrift(currentScorecards, baselineScorecards);
    }

    public BigDecimal explicitDrift(List<ScorecardResponse> scorecards) {
        List<BigDecimal> values = Optional.ofNullable(scorecards).orElse(List.of()).stream()
                .flatMap(scorecard -> Optional.ofNullable(scorecard.metricScores()).orElse(List.of()).stream())
                .filter(metric -> DRIFT_METRIC_CODES.contains(normalizeCode(metric.metricCode())))
                .map(metric -> metric.rawValue() == null ? metric.normalizedScore() : metric.rawValue())
                .filter(Objects::nonNull)
                .map(this::toRiskRatio)
                .toList();
        if (values.isEmpty()) {
            return null;
        }
        BigDecimal sum = values.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        return sum.divide(BigDecimal.valueOf(values.size()), 3, RoundingMode.HALF_UP).stripTrailingZeros();
    }

    private BigDecimal scoreDrift(List<ScorecardResponse> currentScorecards, List<ScorecardResponse> baselineScorecards) {
        Map<String, BigDecimal> baselineByAgent = new HashMap<>();
        Optional.ofNullable(baselineScorecards).orElse(List.of()).stream()
                .filter(scorecard -> scorecard.agentName() != null && scorecard.totalScore() != null)
                .forEach(scorecard -> baselineByAgent.put(agentKey(scorecard.agentName()), scorecard.totalScore()));

        List<BigDecimal> values = Optional.ofNullable(currentScorecards).orElse(List.of()).stream()
                .filter(scorecard -> scorecard.agentName() != null && scorecard.totalScore() != null)
                .flatMap(scorecard -> {
                    BigDecimal baseline = baselineByAgent.get(agentKey(scorecard.agentName()));
                    if (baseline == null || baseline.compareTo(BigDecimal.ZERO) <= 0) {
                        return Stream.empty();
                    }
                    BigDecimal drop = baseline.subtract(scorecard.totalScore());
                    if (drop.compareTo(BigDecimal.ZERO) <= 0) {
                        return Stream.of(BigDecimal.ZERO);
                    }
                    return Stream.of(drop.divide(BigDecimal.valueOf(100), 3, RoundingMode.HALF_UP));
                })
                .toList();
        if (values.isEmpty()) {
            return null;
        }
        BigDecimal sum = values.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        return sum.divide(BigDecimal.valueOf(values.size()), 3, RoundingMode.HALF_UP).stripTrailingZeros();
    }

    private BigDecimal toRiskRatio(BigDecimal value) {
        if (value.compareTo(BigDecimal.ONE) > 0) {
            return value.divide(BigDecimal.valueOf(100), 3, RoundingMode.HALF_UP);
        }
        return value.setScale(3, RoundingMode.HALF_UP).stripTrailingZeros();
    }

    private String normalizeCode(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.trim().toLowerCase(Locale.ROOT).replace('-', '_');
    }

    private String agentKey(String agentName) {
        return agentName == null ? "" : agentName.trim().toLowerCase(Locale.ROOT);
    }
}

