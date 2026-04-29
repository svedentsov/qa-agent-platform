package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.RunInspectorResponse;
import com.svedentsov.qa.agentops.domain.metrics.entity.AgentOpsMetricResult;
import com.svedentsov.qa.agentops.domain.scoring.entity.AgentOpsScorecard;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

@Service
public class RunImpactService {

    public RunInspectorResponse.ScoreImpactDto buildScoreImpact(
            Optional<AgentOpsScorecard> scorecard,
            List<RunInspectorResponse.RunAnomalyDto> anomalies,
            List<RunInspectorResponse.MissingSignalDto> missingSignals
    ) {
        BigDecimal baseScore = scorecard
                .map(AgentOpsScorecard::getTotalScore)
                .map(this::normalizeScore)
                .orElse(null);
        BigDecimal anomalyPenalty = positivePenalty(anomalies == null ? List.of() : anomalies.stream()
                .map(RunInspectorResponse.RunAnomalyDto::scoreImpact)
                .toList());
        BigDecimal missingPenalty = positivePenalty(missingSignals == null ? List.of() : missingSignals.stream()
                .map(RunInspectorResponse.MissingSignalDto::scoreImpact)
                .toList());
        BigDecimal adjustedScore = baseScore == null
                ? null
                : clamp(baseScore.subtract(anomalyPenalty).subtract(missingPenalty));

        List<RunInspectorResponse.ImpactItemDto> items = new ArrayList<>();
        items.add(item("base_score", "Базовый балл", baseScore, "neutral"));
        items.add(item("anomaly_penalty", "Штраф за аномалии", anomalyPenalty.negate(), "danger"));
        items.add(item("missing_signal_penalty", "Штраф за отсутствующие сигналы", missingPenalty.negate(), "warning"));
        items.add(item("adjusted_score", "Скорректированный балл", adjustedScore, "success"));

        return RunInspectorResponse.ScoreImpactDto.builder()
                .baseScore(scale(baseScore))
                .anomalyPenalty(scale(anomalyPenalty.negate()))
                .missingSignalPenalty(scale(missingPenalty.negate()))
                .adjustedScore(scale(adjustedScore))
                .formula("скорректированный балл = базовый балл - штраф за аномалии - штраф за отсутствующие сигналы")
                .items(items)
                .build();
    }

    public RunInspectorResponse.ConfidenceImpactDto buildConfidenceImpact(
            List<RunInspectorResponse.SignalValueDto> signals,
            List<AgentOpsMetricResult> metricResults,
            List<RunInspectorResponse.RunAnomalyDto> anomalies,
            List<RunInspectorResponse.MissingSignalDto> missingSignals
    ) {
        BigDecimal baseConfidence = resolveBaseConfidence(signals, metricResults);
        BigDecimal anomalyPenalty = positivePenalty(anomalies == null ? List.of() : anomalies.stream()
                .map(RunInspectorResponse.RunAnomalyDto::confidenceImpact)
                .toList());
        BigDecimal missingPenalty = positivePenalty(missingSignals == null ? List.of() : missingSignals.stream()
                .map(RunInspectorResponse.MissingSignalDto::confidenceImpact)
                .toList());
        BigDecimal finalConfidence = baseConfidence == null
                ? null
                : clamp(baseConfidence.subtract(anomalyPenalty).subtract(missingPenalty));

        return RunInspectorResponse.ConfidenceImpactDto.builder()
                .baseConfidence(scale(baseConfidence))
                .anomalyPenalty(scale(anomalyPenalty.negate()))
                .missingSignalPenalty(scale(missingPenalty.negate()))
                .finalConfidence(scale(finalConfidence))
                .formula("итоговая уверенность = базовая уверенность - штраф за аномалии - штраф за отсутствующие сигналы")
                .build();
    }

    private BigDecimal resolveBaseConfidence(List<RunInspectorResponse.SignalValueDto> signals, List<AgentOpsMetricResult> metricResults) {
        Optional<BigDecimal> confidenceSignal = (signals == null ? List.<RunInspectorResponse.SignalValueDto>of() : signals).stream()
                .filter(signal -> "confidence_score".equalsIgnoreCase(signal.code()))
                .map(RunInspectorResponse.SignalValueDto::numericValue)
                .filter(Objects::nonNull)
                .findFirst();
        if (confidenceSignal.isPresent()) {
            return normalizeScore(confidenceSignal.get());
        }

        List<BigDecimal> confidences = (metricResults == null ? List.<AgentOpsMetricResult>of() : metricResults).stream()
                .map(AgentOpsMetricResult::getSourceConfidence)
                .filter(Objects::nonNull)
                .map(this::normalizeScore)
                .toList();
        if (!confidences.isEmpty()) {
            return confidences.stream()
                    .reduce(BigDecimal.ZERO, BigDecimal::add)
                    .divide(BigDecimal.valueOf(confidences.size()), 6, RoundingMode.HALF_UP);
        }
        return null;
    }

    private BigDecimal positivePenalty(List<BigDecimal> values) {
        return values.stream()
                .filter(Objects::nonNull)
                .map(value -> value.compareTo(BigDecimal.ZERO) < 0 ? value.abs() : value)
                .sorted(Comparator.reverseOrder())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private BigDecimal normalizeScore(BigDecimal value) {
        if (value == null) {
            return null;
        }
        if (value.compareTo(BigDecimal.ONE) > 0) {
            return value.divide(BigDecimal.valueOf(100), 6, RoundingMode.HALF_UP);
        }
        return value;
    }

    private BigDecimal clamp(BigDecimal value) {
        if (value == null) {
            return null;
        }
        if (value.compareTo(BigDecimal.ZERO) < 0) {
            return BigDecimal.ZERO;
        }
        if (value.compareTo(BigDecimal.ONE) > 0) {
            return BigDecimal.ONE;
        }
        return value;
    }

    private BigDecimal scale(BigDecimal value) {
        return value == null ? null : value.setScale(6, RoundingMode.HALF_UP);
    }

    private RunInspectorResponse.ImpactItemDto item(String code, String label, BigDecimal value, String tone) {
        return RunInspectorResponse.ImpactItemDto.builder()
                .code(code)
                .label(label)
                .value(scale(value))
                .tone(tone)
                .build();
    }
}
