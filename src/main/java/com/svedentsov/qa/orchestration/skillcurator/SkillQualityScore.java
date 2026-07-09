package com.svedentsov.qa.orchestration.skillcurator;

import java.util.List;

/**
 * Объяснимая оценка пригодности кандидата или навыка.
 */
public record SkillQualityScore(
        double usefulness,
        double safety,
        double freshness,
        double reusePotential,
        double duplicateRisk,
        double evidenceStrength,
        double overall,
        List<String> reasons
) {
    public SkillQualityScore {
        usefulness = SkillCuratorCollections.score(usefulness);
        safety = SkillCuratorCollections.score(safety);
        freshness = SkillCuratorCollections.score(freshness);
        reusePotential = SkillCuratorCollections.score(reusePotential);
        duplicateRisk = SkillCuratorCollections.score(duplicateRisk);
        evidenceStrength = SkillCuratorCollections.score(evidenceStrength);
        overall = SkillCuratorCollections.score(overall);
        reasons = SkillCuratorCollections.strings(reasons);
    }

    public static SkillQualityScore emptyDraft(String reason) {
        return new SkillQualityScore(0.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, List.of(reason));
    }
}
