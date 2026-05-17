package com.svedentsov.qa.agentops.application.mapper;

import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelVersion;
import com.svedentsov.qa.agentops.domain.scoring.model.HardGateResult;
import com.svedentsov.qa.agentops.domain.scoring.model.MetricScore;
import com.svedentsov.qa.agentops.domain.scoring.model.MetricScoreStatus;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoreVerdict;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringResult;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

class ScoringSimulationResponseMapperTest {

    private final ScoringSimulationResponseMapper mapper = new ScoringSimulationResponseMapper();

    @Test
    void shouldMapDomainResultToApiResponse() {
        UUID versionId = UUID.randomUUID();
        UUID metricId = UUID.randomUUID();
        AgentOpsEvaluationModelVersion version = AgentOpsEvaluationModelVersion.builder()
                .id(versionId)
                .version("1.2.0")
                .build();
        ScoringResult result = ScoringResult.builder()
                .modelVersionId(versionId)
                .totalScore(BigDecimal.valueOf(72.50))
                .verdict(ScoreVerdict.WARN)
                .metricScores(List.of(MetricScore.builder()
                        .metricId(metricId)
                        .metricCode("accuracy")
                        .metricName("Точность")
                        .groupCode("quality")
                        .groupName("Качество")
                        .rawValue(BigDecimal.valueOf(0.75))
                        .normalizedScore(BigDecimal.valueOf(0.50))
                        .weightPercent(BigDecimal.valueOf(20))
                        .contribution(BigDecimal.valueOf(10))
                        .status(MetricScoreStatus.WARN)
                        .hardGate(false)
                        .build()))
                .hardGateResults(List.of(HardGateResult.builder()
                        .metricId(metricId)
                        .metricCode("accuracy")
                        .metricName("Точность")
                        .rawValue(BigDecimal.valueOf(0.75))
                        .failThreshold(BigDecimal.valueOf(0.60))
                        .passed(false)
                        .reason("Жесткий порог не выполнен")
                        .build()))
                .build();

        var response = mapper.map(version, result);

        assertEquals(versionId, response.modelVersionId());
        assertEquals("1.2.0", response.modelVersion());
        assertEquals("warn", response.verdict());
        assertEquals("warn", response.metricScores().getFirst().status());
        assertFalse(response.hardGateResults().getFirst().passed());
    }

    @Test
    void shouldKeepMissingMetricGroupEmptyInsteadOfUsingUnknownGroup() {
        UUID versionId = UUID.randomUUID();
        AgentOpsEvaluationModelVersion version = AgentOpsEvaluationModelVersion.builder()
                .id(versionId)
                .version("1.2.0")
                .build();
        ScoringResult result = ScoringResult.builder()
                .modelVersionId(versionId)
                .totalScore(BigDecimal.valueOf(91))
                .verdict(ScoreVerdict.PASS)
                .metricScores(List.of(MetricScore.builder()
                        .metricId(UUID.randomUUID())
                        .metricCode("groundedness")
                        .metricName("Groundedness")
                        .rawValue(BigDecimal.ONE)
                        .normalizedScore(BigDecimal.ONE)
                        .weightPercent(BigDecimal.TEN)
                        .contribution(BigDecimal.TEN)
                        .status(MetricScoreStatus.PASS)
                        .build()))
                .hardGateResults(List.of())
                .build();

        var response = mapper.map(version, result);

        assertEquals(1, response.summary().groupBreakdown().size());
        assertNull(response.summary().groupBreakdown().getFirst().groupCode());
        assertNull(response.summary().groupBreakdown().getFirst().groupName());
    }
}
