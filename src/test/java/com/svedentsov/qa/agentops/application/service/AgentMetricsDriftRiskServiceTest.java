package com.svedentsov.qa.agentops.application.service;

import com.svedentsov.qa.agentops.api.dto.response.ScorecardResponse;
import com.svedentsov.qa.agentops.api.dto.response.ScoringSimulationResponse;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AgentMetricsDriftRiskServiceTest {

    private final AgentMetricsDriftRiskService service = new AgentMetricsDriftRiskService();

    @Test
    void shouldUseExplicitDriftMetricsWhenPresent() {
        BigDecimal risk = service.driftRisk(
                List.of(scorecard("support-agent", 90, metric("drift_score", 0.25))),
                List.of(scorecard("support-agent", 90))
        );

        assertEquals(0, risk.compareTo(BigDecimal.valueOf(0.25).setScale(3)));
    }

    @Test
    void shouldCalculateScoreDropDriftWhenBaselineExists() {
        BigDecimal risk = service.driftRisk(
                List.of(scorecard("support-agent", 75)),
                List.of(scorecard("support-agent", 90))
        );

        assertEquals(0, risk.compareTo(BigDecimal.valueOf(0.15).setScale(3)));
    }

    @Test
    void shouldReturnNullWhenNoExplicitDriftAndNoBaseline() {
        assertEquals(null, service.driftRisk(List.of(scorecard("support-agent", 90)), List.of()));
    }

    private ScorecardResponse scorecard(String agentName, double score, ScoringSimulationResponse.MetricScoreDto... metrics) {
        return ScorecardResponse.builder()
                .id(UUID.randomUUID())
                .agentName(agentName)
                .totalScore(BigDecimal.valueOf(score))
                .metricScores(List.of(metrics))
                .build();
    }

    private ScoringSimulationResponse.MetricScoreDto metric(String code, double rawValue) {
        return ScoringSimulationResponse.MetricScoreDto.builder()
                .metricCode(code)
                .rawValue(BigDecimal.valueOf(rawValue))
                .normalizedScore(BigDecimal.valueOf(rawValue))
                .build();
    }
}

