package com.svedentsov.qa.orchestration.skillcurator;

import java.time.Instant;
import java.util.Map;

/**
 * Сводка состояния Agent Skill Curator для API и UI.
 */
public record AgentSkillCuratorDiagnosticsResponse(
        boolean enabled,
        boolean backgroundEnabled,
        boolean autoProposalEnabled,
        boolean writerEnabled,
        boolean globalScopeApprovalRequired,
        Map<String, Long> candidatesByStatus,
        Map<String, Long> proposalsByStatus,
        long safetyBlockedTotal,
        long duplicateRiskTotal,
        long appliedTotal,
        Instant checkedAt
) {
}
