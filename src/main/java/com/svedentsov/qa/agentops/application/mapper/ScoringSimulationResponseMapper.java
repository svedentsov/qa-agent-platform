package com.svedentsov.qa.agentops.application.mapper;

import com.svedentsov.qa.agentops.api.dto.response.ScoringSimulationResponse;
import com.svedentsov.qa.agentops.domain.evaluation.entity.AgentOpsEvaluationModelVersion;
import com.svedentsov.qa.agentops.domain.scoring.model.HardGateResult;
import com.svedentsov.qa.agentops.domain.scoring.model.MetricScore;
import com.svedentsov.qa.agentops.domain.scoring.model.ScoringResult;
import org.springframework.stereotype.Component;

@Component
public class ScoringSimulationResponseMapper {

    public ScoringSimulationResponse map(AgentOpsEvaluationModelVersion version, ScoringResult result) {
        return ScoringSimulationResponse.builder()
                .modelVersionId(result.modelVersionId())
                .modelVersion(version.getVersion())
                .totalScore(result.totalScore())
                .verdict(result.verdict().code())
                .metricScores(result.metricScores().stream().map(this::mapMetricScore).toList())
                .hardGateResults(result.hardGateResults().stream().map(this::mapHardGateResult).toList())
                .build();
    }

    private ScoringSimulationResponse.MetricScoreDto mapMetricScore(MetricScore score) {
        return ScoringSimulationResponse.MetricScoreDto.builder()
                .metricId(score.metricId())
                .metricCode(score.metricCode())
                .metricName(score.metricName())
                .groupCode(score.groupCode())
                .groupName(score.groupName())
                .rawValue(score.rawValue())
                .normalizedScore(score.normalizedScore())
                .weightPercent(score.weightPercent())
                .contribution(score.contribution())
                .status(score.status().name().toLowerCase())
                .hardGate(score.hardGate())
                .reason(score.reason())
                .build();
    }

    private ScoringSimulationResponse.HardGateResultDto mapHardGateResult(HardGateResult result) {
        return ScoringSimulationResponse.HardGateResultDto.builder()
                .metricId(result.metricId())
                .metricCode(result.metricCode())
                .metricName(result.metricName())
                .rawValue(result.rawValue())
                .failThreshold(result.failThreshold())
                .passed(result.passed())
                .reason(result.reason())
                .build();
    }
}
