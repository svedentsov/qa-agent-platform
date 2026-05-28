package com.svedentsov.qa.aiagenttesting.agent.core;

import com.svedentsov.qa.aiagenttesting.agent.execution.AiAgentTestingExecutionMode;
import com.svedentsov.qa.aiagenttesting.agent.skills.AiAgentTestingSkillResult;

import java.time.OffsetDateTime;
import java.util.List;

public record AiAgentTestingExecutionReport(
        AiAgentTestingExecutionMode mode,
        List<AiAgentTestingSkillResult> results,
        int successCount,
        int failureCount,
        double compositeScore,
        OffsetDateTime analyzedAt
) {
}
