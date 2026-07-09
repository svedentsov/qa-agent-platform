package com.svedentsov.qa.orchestration.skillcurator;

import java.time.Instant;

/**
 * Решение ревьюера по proposal: approve, reject или request changes.
 */
public record SkillReviewDecision(
        ProposalStatus decisionStatus,
        String actor,
        String reason,
        Instant decidedAt
) {
    public SkillReviewDecision {
        decisionStatus = decisionStatus == null ? ProposalStatus.DRAFT : decisionStatus;
        actor = SkillCuratorCollections.text(actor);
        reason = SkillCuratorCollections.text(reason);
        decidedAt = decidedAt == null ? Instant.now() : decidedAt;
    }

    public static SkillReviewDecision empty() {
        return new SkillReviewDecision(ProposalStatus.DRAFT, "", "", Instant.EPOCH);
    }
}
