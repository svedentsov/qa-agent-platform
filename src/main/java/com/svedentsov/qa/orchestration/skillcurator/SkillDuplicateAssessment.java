package com.svedentsov.qa.orchestration.skillcurator;

import java.util.List;
import java.util.UUID;

/**
 * Оценка сходства кандидата с существующими skills и рекомендация по merge/update/create.
 */
public record SkillDuplicateAssessment(
        DuplicateRiskLevel level,
        UUID targetSkillId,
        String targetSkillSlug,
        double similarity,
        String recommendation,
        List<String> evidence
) {
    public SkillDuplicateAssessment {
        level = level == null ? DuplicateRiskLevel.NONE : level;
        targetSkillSlug = SkillCuratorCollections.text(targetSkillSlug);
        similarity = SkillCuratorCollections.score(similarity);
        recommendation = SkillCuratorCollections.text(recommendation);
        evidence = SkillCuratorCollections.strings(evidence);
    }

    public double riskScore() {
        return switch (level) {
            case EXACT -> Math.max(0.9, similarity);
            case NEAR -> Math.max(0.65, similarity);
            case THEMATIC -> Math.max(0.35, similarity);
            case NONE -> Math.min(0.2, similarity);
        };
    }
}
