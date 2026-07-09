package com.svedentsov.qa.orchestration.skillcurator;

import com.svedentsov.qa.skills.api.dto.SkillDtos.SkillSummaryResponse;
import com.svedentsov.qa.skills.application.SkillService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Ищет точные, близкие и тематические дубликаты кандидата среди существующих skills.
 */
@Component
@RequiredArgsConstructor
public class AgentSkillDuplicateDetector {

    private final SkillService skillService;
    private final AgentSkillCuratorProperties properties;

    public Mono<SkillDuplicateAssessment> assess(AgentSkillCandidate candidate) {
        return skillService.listSkills("active", null, null, 200, 0)
                .collectList()
                .map(skills -> assessAgainst(candidate, skills));
    }

    SkillDuplicateAssessment assessAgainst(AgentSkillCandidate candidate, List<SkillSummaryResponse> skills) {
        if (candidate == null || skills == null || skills.isEmpty()) {
            return none();
        }
        String candidateText = normalizedText(candidate.title(), candidate.summary(), candidate.proposedBody());
        SkillSummaryResponse best = null;
        double bestScore = 0.0;
        for (SkillSummaryResponse skill : skills) {
            String skillText = normalizedText(skill.name(), skill.slug(), skill.description());
            double score = jaccard(tokens(candidateText), tokens(skillText));
            if (score > bestScore) {
                bestScore = score;
                best = skill;
            }
        }
        if (best == null) {
            return none();
        }
        DuplicateRiskLevel level;
        String recommendation;
        if (bestScore >= properties.getExactDuplicateThreshold()) {
            level = DuplicateRiskLevel.EXACT;
            recommendation = "reject_or_merge_existing_skill";
        } else if (bestScore >= properties.getNearDuplicateThreshold()) {
            level = DuplicateRiskLevel.NEAR;
            recommendation = "merge_with_existing_skill";
        } else if (bestScore >= 0.28) {
            level = DuplicateRiskLevel.THEMATIC;
            recommendation = "review_related_skill_before_create";
        } else {
            return none();
        }
        UUID targetId = best.id();
        return new SkillDuplicateAssessment(
                level,
                targetId,
                best.slug(),
                bestScore,
                recommendation,
                List.of("matched skill '%s' with similarity %.2f".formatted(best.slug(), bestScore))
        );
    }

    private SkillDuplicateAssessment none() {
        return new SkillDuplicateAssessment(DuplicateRiskLevel.NONE, null, "", 0.0, "create_allowed", List.of());
    }

    private String normalizedText(String... values) {
        return String.join(" ", Arrays.stream(values == null ? new String[0] : values)
                .filter(value -> value != null && !value.isBlank())
                .map(value -> value.toLowerCase(Locale.ROOT))
                .toList());
    }

    private Set<String> tokens(String value) {
        LinkedHashSet<String> tokens = new LinkedHashSet<>();
        for (String token : value.split("[^\\p{L}\\p{N}_-]+")) {
            String normalized = token.trim().toLowerCase(Locale.ROOT);
            if (normalized.length() >= 4) {
                tokens.add(normalized);
            }
        }
        return tokens;
    }

    private double jaccard(Set<String> left, Set<String> right) {
        if (left.isEmpty() || right.isEmpty()) {
            return 0.0;
        }
        long intersection = left.stream().filter(right::contains).count();
        int union = left.size() + right.size() - (int) intersection;
        return union == 0 ? 0.0 : (double) intersection / union;
    }
}
