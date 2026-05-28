package com.svedentsov.qa.aiagenttesting.agent.skills;

import com.svedentsov.qa.aiagenttesting.domain.model.QualitySignal;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.Set;

public record AiAgentTestingSkillResult(
        String skillName,
        boolean success,
        double score,
        Set<QualitySignal> signals,
        String summary,
        Map<String, Object> details,
        String errorMessage,
        OffsetDateTime analyzedAt
) {

    public static AiAgentTestingSkillResult success(
            String skillName,
            double score,
            Set<QualitySignal> signals,
            String summary,
            Map<String, Object> details
    ) {
        return new AiAgentTestingSkillResult(skillName, true, score, signals, summary, details, null, OffsetDateTime.now());
    }

    public static AiAgentTestingSkillResult failure(String skillName, String errorMessage) {
        return new AiAgentTestingSkillResult(skillName, false, 0.0, Set.of(), errorMessage, Map.of(), errorMessage, OffsetDateTime.now());
    }
}
