package com.svedentsov.qa.orchestration.skillcurator;

/**
 * Результат одного прохода Curator: кандидат всегда есть, proposal появляется только после gate checks.
 */
public record AgentSkillCurationResult(
        AgentSkillCandidate candidate,
        AgentSkillProposal proposal,
        String decision,
        String message
) {
}
