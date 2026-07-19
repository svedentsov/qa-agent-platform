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
        if (decidedAt == null) {
            throw new IllegalArgumentException("Время решения обязательно");
        }
    }

    public static SkillReviewDecision empty() {
        return new SkillReviewDecision(ProposalStatus.DRAFT, "", "", Instant.EPOCH);
    }
}
