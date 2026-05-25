package com.svedentsov.qa.agentops.application.service;

import lombok.Builder;

import java.util.List;
import java.util.Map;

@Builder
public record AgentOpsScenarioGenerationCandidate(
        String title,
        String description,
        String scenarioType,
        String priority,
        Map<String, Object> inputPayload,
        Map<String, Object> expectedOutcome,
        List<Map<String, Object>> checkedMetrics,
        List<Map<String, Object>> passCriteria,
        int negativeVariantsCount,
        int edgeCasesCount,
        boolean requiresHumanApproval,
        List<String> tags,
        List<String> riskTags,
        List<Map<String, Object>> sourceRefs
) {
}
