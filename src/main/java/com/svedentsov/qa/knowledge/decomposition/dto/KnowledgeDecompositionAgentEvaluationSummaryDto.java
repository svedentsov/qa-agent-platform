package com.svedentsov.qa.knowledge.decomposition.dto;

import java.util.List;

public record KnowledgeDecompositionAgentEvaluationSummaryDto(
        List<AgentEvaluationRow> agents,
        List<String> recommendations
) {
    public record AgentEvaluationRow(
            String agentKey,
            String agentName,
            Integer signalCount,
            Double averageConfidence,
            Integer lowConfidenceCount,
            Integer warningCount,
            String verdict
    ) {
    }
}
