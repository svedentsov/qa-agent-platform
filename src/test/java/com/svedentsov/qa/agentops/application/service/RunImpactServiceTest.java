package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.RunInspectorResponse;
import com.svedentsov.qa.agentops.domain.metrics.entity.AgentOpsMetricResult;
import com.svedentsov.qa.agentops.domain.scoring.entity.AgentOpsScorecard;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class RunImpactServiceTest {

    private final RunImpactService service = new RunImpactService();

    @Test
    void shouldCalculateAdjustedScoreFromBaseAndPenalties() {
        AgentOpsScorecard scorecard = AgentOpsScorecard.builder()
                .totalScore(BigDecimal.valueOf(78))
                .build();
        List<RunInspectorResponse.RunAnomalyDto> anomalies = List.of(RunInspectorResponse.RunAnomalyDto.builder()
                .scoreImpact(BigDecimal.valueOf(-0.12))
                .build());
        List<RunInspectorResponse.MissingSignalDto> missingSignals = List.of(RunInspectorResponse.MissingSignalDto.builder()
                .signalCode("user_satisfaction")
                .scoreImpact(BigDecimal.valueOf(-0.05))
                .build());

        RunInspectorResponse.ScoreImpactDto impact = service.buildScoreImpact(Optional.of(scorecard), anomalies, missingSignals);

        assertEquals(BigDecimal.valueOf(0.780000).setScale(6), impact.baseScore());
        assertEquals(BigDecimal.valueOf(-0.120000).setScale(6), impact.anomalyPenalty());
        assertEquals(BigDecimal.valueOf(-0.050000).setScale(6), impact.missingSignalPenalty());
        assertEquals(BigDecimal.valueOf(0.610000).setScale(6), impact.adjustedScore());
    }

    @Test
    void shouldCalculateFinalConfidenceFromSignalAndPenalties() {
        List<RunInspectorResponse.SignalValueDto> signals = List.of(RunInspectorResponse.SignalValueDto.builder()
                .code("confidence_score")
                .signalType("raw")
                .numericValue(BigDecimal.valueOf(0.78))
                .usedMetricCodes(List.of("confidence"))
                .build());
        List<RunInspectorResponse.RunAnomalyDto> anomalies = List.of(RunInspectorResponse.RunAnomalyDto.builder()
                .confidenceImpact(BigDecimal.valueOf(-0.10))
                .build());
        List<RunInspectorResponse.MissingSignalDto> missingSignals = List.of(RunInspectorResponse.MissingSignalDto.builder()
                .signalCode("user_satisfaction")
                .confidenceImpact(BigDecimal.valueOf(-0.05))
                .build());

        RunInspectorResponse.ConfidenceImpactDto impact = service.buildConfidenceImpact(
                signals,
                List.<AgentOpsMetricResult>of(),
                anomalies,
                missingSignals
        );

        assertEquals(BigDecimal.valueOf(0.780000).setScale(6), impact.baseConfidence());
        assertEquals(BigDecimal.valueOf(-0.100000).setScale(6), impact.anomalyPenalty());
        assertEquals(BigDecimal.valueOf(-0.050000).setScale(6), impact.missingSignalPenalty());
        assertEquals(BigDecimal.valueOf(0.630000).setScale(6), impact.finalConfidence());
    }

    @Test
    void shouldNotInventScoreOrConfidenceWhenSourceDataIsAbsent() {
        RunInspectorResponse.ScoreImpactDto scoreImpact = service.buildScoreImpact(Optional.empty(), List.of(), List.of());
        RunInspectorResponse.ConfidenceImpactDto confidenceImpact = service.buildConfidenceImpact(
                List.of(),
                List.of(),
                List.of(),
                List.of()
        );

        assertNull(scoreImpact.baseScore());
        assertNull(scoreImpact.adjustedScore());
        assertEquals(BigDecimal.ZERO.setScale(6), scoreImpact.anomalyPenalty());
        assertEquals(BigDecimal.ZERO.setScale(6), scoreImpact.missingSignalPenalty());
        assertNull(confidenceImpact.baseConfidence());
        assertNull(confidenceImpact.finalConfidence());
        assertEquals(BigDecimal.ZERO.setScale(6), confidenceImpact.anomalyPenalty());
        assertEquals(BigDecimal.ZERO.setScale(6), confidenceImpact.missingSignalPenalty());
    }
}
