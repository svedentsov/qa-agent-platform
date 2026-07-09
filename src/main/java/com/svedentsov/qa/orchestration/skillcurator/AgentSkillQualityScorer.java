package com.svedentsov.qa.orchestration.skillcurator;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Считает объяснимый score кандидата без LLM, чтобы решение Curator было воспроизводимым.
 */
@Component
public class AgentSkillQualityScorer {

    public SkillQualityScore score(AgentSkillCandidate candidate, SkillSafetyAssessment safety, SkillDuplicateAssessment duplicates) {
        List<String> reasons = new ArrayList<>();
        double evidenceStrength = evidenceStrength(candidate);
        double safetyScore = safety == null || !safety.safeToPropose()
                ? 0.15
                : Math.max(0.65, 1.0 - (safety.warnings().size() * 0.08));
        double duplicateRisk = duplicates == null ? 0.0 : duplicates.riskScore();
        double usefulness = usefulness(candidate);
        double freshness = 1.0;
        double reusePotential = reusePotential(candidate);

        if (evidenceStrength < 0.5) {
            reasons.add("low_evidence_strength");
        }
        if (safetyScore < 0.85) {
            reasons.add("manual_review_required_by_safety");
        }
        if (duplicateRisk > 0.6) {
            reasons.add("merge_preferred_due_to_duplicate_risk");
        }
        if (usefulness >= 0.7) {
            reasons.add("candidate_has_reusable_procedure");
        }

        double overall = (usefulness * 0.25)
                + (safetyScore * 0.25)
                + (freshness * 0.10)
                + (reusePotential * 0.15)
                + ((1.0 - duplicateRisk) * 0.10)
                + (evidenceStrength * 0.15);
        return new SkillQualityScore(
                usefulness,
                safetyScore,
                freshness,
                reusePotential,
                duplicateRisk,
                evidenceStrength,
                overall,
                reasons
        );
    }

    private double evidenceStrength(AgentSkillCandidate candidate) {
        if (candidate == null || candidate.evidence() == null) {
            return 0.0;
        }
        int refs = candidate.evidence().evidenceRefs().size();
        int events = candidate.evidence().eventNames().size();
        double refScore = Math.min(0.45, refs * 0.15);
        double eventScore = Math.min(0.35, events * 0.035);
        double summaryScore = candidate.evidence().summary().length() > 40 ? 0.20 : 0.05;
        return refScore + eventScore + summaryScore;
    }

    private double usefulness(AgentSkillCandidate candidate) {
        if (candidate == null) {
            return 0.0;
        }
        String body = candidate.proposedBody().toLowerCase(java.util.Locale.ROOT);
        double score = 0.35;
        if (body.contains("## when to use")) {
            score += 0.2;
        }
        if (body.contains("## procedure") || body.contains("## steps")) {
            score += 0.2;
        }
        if (body.contains("## safety")) {
            score += 0.15;
        }
        if (candidate.summary().length() > 80) {
            score += 0.1;
        }
        return SkillCuratorCollections.score(score);
    }

    private double reusePotential(AgentSkillCandidate candidate) {
        if (candidate == null || candidate.proposedScope() == null) {
            return 0.2;
        }
        double score = 0.35;
        score += Math.min(0.25, candidate.proposedScope().tags().size() * 0.08);
        score += candidate.proposedScope().allowedRuntimeModes().isEmpty() ? 0.05 : 0.15;
        score += candidate.proposedScope().global() ? 0.05 : 0.15;
        return SkillCuratorCollections.score(score);
    }
}
