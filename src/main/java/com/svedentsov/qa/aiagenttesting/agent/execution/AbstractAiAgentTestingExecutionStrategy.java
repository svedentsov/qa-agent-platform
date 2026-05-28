package com.svedentsov.qa.aiagenttesting.agent.execution;

import com.svedentsov.qa.aiagenttesting.agent.core.AiAgentTestingExecutionReport;
import com.svedentsov.qa.aiagenttesting.agent.skills.AiAgentTestingSkillResult;

import java.time.OffsetDateTime;
import java.util.List;

public abstract class AbstractAiAgentTestingExecutionStrategy implements AiAgentTestingExecutionStrategy {

    protected AiAgentTestingExecutionReport report(AiAgentTestingExecutionMode mode, List<AiAgentTestingSkillResult> results) {
        int successCount = (int) results.stream().filter(AiAgentTestingSkillResult::success).count();
        int failureCount = results.size() - successCount;
        double score = results.stream()
                .filter(AiAgentTestingSkillResult::success)
                .mapToDouble(AiAgentTestingSkillResult::score)
                .average()
                .orElse(0.0);
        return new AiAgentTestingExecutionReport(mode, results, successCount, failureCount, score, OffsetDateTime.now());
    }
}
