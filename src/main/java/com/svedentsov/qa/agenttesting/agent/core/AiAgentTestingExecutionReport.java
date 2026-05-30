package com.svedentsov.qa.agenttesting.agent.core;

import com.svedentsov.qa.agenttesting.agent.execution.AiAgentTestingExecutionMode;
import com.svedentsov.qa.agenttesting.agent.skills.AiAgentTestingSkillResult;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public record AiAgentTestingExecutionReport(
        AiAgentTestingExecutionMode mode,
        List<AiAgentTestingSkillResult> results,
        int successCount,
        int failureCount,
        double compositeScore,
        OffsetDateTime analyzedAt,
        Map<String, Object> metadata
) {

    public AiAgentTestingExecutionReport(
            AiAgentTestingExecutionMode mode,
            List<AiAgentTestingSkillResult> results,
            int successCount,
            int failureCount,
            double compositeScore,
            OffsetDateTime analyzedAt
    ) {
        this(mode, results, successCount, failureCount, compositeScore, analyzedAt, Map.of());
    }

    public AiAgentTestingExecutionReport {
        metadata = metadata == null ? Map.of() : Map.copyOf(metadata);
    }

    public AiAgentTestingExecutionReport withMetadata(Map<String, Object> additions) {
        Map<String, Object> merged = new LinkedHashMap<>(metadata);
        if (additions != null) {
            merged.putAll(additions);
        }
        return new AiAgentTestingExecutionReport(
                mode,
                results,
                successCount,
                failureCount,
                compositeScore,
                analyzedAt,
                merged
        );
    }
}
