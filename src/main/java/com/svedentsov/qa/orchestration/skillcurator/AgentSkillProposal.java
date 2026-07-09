package com.svedentsov.qa.orchestration.skillcurator;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Проверяемое предложение изменения библиотеки навыков.
 *
 * <p>Proposal фиксирует diff, score, safety, duplicate evidence и review decision. Даже статус
 * {@code APPROVED} не означает запись в skill library: применение выполняет только
 * {@link AgentSkillLibraryWriter}.</p>
 */
public record AgentSkillProposal(
        UUID proposalId,
        UUID candidateId,
        ProposalAction action,
        UUID targetSkillId,
        UUID targetSkillVersionId,
        String targetSkillSlug,
        String title,
        String summary,
        String proposedSkillMd,
        String diff,
        ProposalStatus status,
        SkillQualityScore score,
        SkillReviewDecision review,
        SkillProvenance provenance,
        SkillSafetyAssessment safety,
        SkillDuplicateAssessment duplicates,
        UUID finalSkillId,
        UUID finalSkillVersionId,
        Map<String, Object> metadata,
        Instant createdAt,
        Instant updatedAt,
        Instant appliedAt
) {
    public AgentSkillProposal {
        proposalId = proposalId == null ? UUID.randomUUID() : proposalId;
        action = action == null ? ProposalAction.CREATE : action;
        targetSkillSlug = SkillCuratorCollections.text(targetSkillSlug);
        title = SkillCuratorCollections.text(title);
        summary = SkillCuratorCollections.text(summary);
        proposedSkillMd = SkillCuratorCollections.text(proposedSkillMd);
        diff = SkillCuratorCollections.text(diff);
        status = status == null ? ProposalStatus.DRAFT : status;
        review = review == null ? SkillReviewDecision.empty() : review;
        metadata = SkillCuratorCollections.metadata(metadata);
        createdAt = createdAt == null ? Instant.now() : createdAt;
        updatedAt = updatedAt == null ? createdAt : updatedAt;
        if (title.isBlank()) {
            throw new IllegalArgumentException("Название proposal обязательно");
        }
        if (summary.isBlank()) {
            throw new IllegalArgumentException("Описание proposal обязательно");
        }
        if (proposedSkillMd.isBlank() && action != ProposalAction.DEPRECATE) {
            throw new IllegalArgumentException("SKILL.md proposal обязателен для create/update/merge");
        }
        if ((action == ProposalAction.UPDATE || action == ProposalAction.MERGE || action == ProposalAction.DEPRECATE)
                && targetSkillId == null) {
            throw new IllegalArgumentException("Целевой skill обязателен для update/merge/deprecate");
        }
    }

    public AgentSkillProposal withStatus(ProposalStatus nextStatus, SkillReviewDecision nextReview, Instant updatedAt) {
        return new AgentSkillProposal(
                proposalId,
                candidateId,
                action,
                targetSkillId,
                targetSkillVersionId,
                targetSkillSlug,
                title,
                summary,
                proposedSkillMd,
                diff,
                nextStatus,
                score,
                nextReview,
                provenance,
                safety,
                duplicates,
                finalSkillId,
                finalSkillVersionId,
                metadata,
                createdAt,
                updatedAt,
                appliedAt
        );
    }

    public AgentSkillProposal applied(UUID skillId, UUID skillVersionId, Instant appliedAt) {
        return new AgentSkillProposal(
                proposalId,
                candidateId,
                action,
                targetSkillId,
                targetSkillVersionId,
                targetSkillSlug,
                title,
                summary,
                proposedSkillMd,
                diff,
                ProposalStatus.APPLIED,
                score,
                review,
                provenance,
                safety,
                duplicates,
                skillId,
                skillVersionId,
                metadata,
                createdAt,
                appliedAt,
                appliedAt
        );
    }
}
