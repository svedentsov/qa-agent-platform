package com.svedentsov.qa.agentops.api.dto.request;

import lombok.Builder;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Builder
public record ScoringSimulationRequest(
        UUID projectId,
        String agentName,
        String agentLevel,
        UUID runId,
        Map<String, BigDecimal> metricValues,
        List<EvaluationModelGroupRulesUpdateRequest.GroupRuleRequest> groupRules,
        List<EvaluationModelRulesUpdateRequest.MetricRuleRequest> rules,
        BigDecimal verdictPassThreshold,
        BigDecimal verdictWarnThreshold,
        BigDecimal verdictFailThreshold,
        Map<String, Object> normalizationConfig,
        Boolean collectMissingValues,
        Boolean includeDecisionSummary,
        Boolean includeMetricSensitivity,
        BigDecimal metricSensitivityPercent,
        Boolean includeFormulaExplanation,
        String createdBy
) {
}
