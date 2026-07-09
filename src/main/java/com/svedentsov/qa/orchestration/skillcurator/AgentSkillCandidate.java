package com.svedentsov.qa.orchestration.skillcurator;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * Недоверенный черновик навыка, извлеченный из runtime evidence или фоновой проверки.
 *
 * <p>Candidate можно создать автоматически, но его нельзя записывать в библиотеку skills.
 * Перед записью он должен пройти safety/duplicate/quality checks и стать {@link AgentSkillProposal}.</p>
 */
public record AgentSkillCandidate(
        UUID candidateId,
        String title,
        String summary,
        String proposedBody,
        CandidateSource source,
        CandidateStatus status,
        SkillScope proposedScope,
        SkillEvidence evidence,
        SkillSafetyAssessment safety,
        SkillDuplicateAssessment duplicates,
        SkillQualityScore initialScore,
        Map<String, Object> metadata,
        Instant createdAt,
        Instant updatedAt
) {
    public AgentSkillCandidate {
        candidateId = candidateId == null ? UUID.randomUUID() : candidateId;
        title = SkillCuratorCollections.text(title);
        summary = SkillCuratorCollections.text(summary);
        proposedBody = SkillCuratorCollections.text(proposedBody);
        source = source == null ? CandidateSource.RUNTIME_TRAJECTORY : source;
        status = status == null ? CandidateStatus.EXTRACTED : status;
        metadata = SkillCuratorCollections.metadata(metadata);
        createdAt = createdAt == null ? Instant.now() : createdAt;
        updatedAt = updatedAt == null ? createdAt : updatedAt;
        if (title.isBlank()) {
            throw new IllegalArgumentException("Название кандидата обязательно");
        }
        if (summary.isBlank()) {
            throw new IllegalArgumentException("Краткое описание кандидата обязательно");
        }
        if (proposedBody.isBlank()) {
            throw new IllegalArgumentException("Тело кандидата обязательно");
        }
        if (proposedScope == null) {
            throw new IllegalArgumentException("Scope кандидата обязателен");
        }
        if (evidence == null) {
            throw new IllegalArgumentException("Evidence кандидата обязателен");
        }
    }

    public AgentSkillCandidate withAssessments(
            CandidateStatus nextStatus,
            SkillSafetyAssessment nextSafety,
            SkillDuplicateAssessment nextDuplicates,
            SkillQualityScore nextScore,
            Instant updatedAt
    ) {
        return new AgentSkillCandidate(
                candidateId,
                title,
                summary,
                proposedBody,
                source,
                nextStatus,
                proposedScope,
                evidence,
                nextSafety,
                nextDuplicates,
                nextScore,
                metadata,
                createdAt,
                updatedAt
        );
    }
}
