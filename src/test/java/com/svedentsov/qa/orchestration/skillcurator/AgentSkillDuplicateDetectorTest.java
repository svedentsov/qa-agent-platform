package com.svedentsov.qa.orchestration.skillcurator;

import com.svedentsov.qa.skills.api.dto.SkillDtos.SkillSummaryResponse;
import com.svedentsov.qa.skills.application.SkillService;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class AgentSkillDuplicateDetectorTest {

    private final AgentSkillCuratorProperties properties = new AgentSkillCuratorProperties();
    private final AgentSkillDuplicateDetector detector = new AgentSkillDuplicateDetector(mock(SkillService.class), properties);

    @Test
    void exactDuplicateRecommendsRejectOrMerge() {
        UUID skillId = UUID.randomUUID();

        SkillDuplicateAssessment assessment = detector.assessAgainst(
                candidate("Reusable workflow", "Reusable workflow", "Reusable workflow"),
                List.of(skill(skillId, "", "Reusable workflow", "Reusable workflow"))
        );

        assertThat(assessment.level()).isEqualTo(DuplicateRiskLevel.EXACT);
        assertThat(assessment.targetSkillId()).isEqualTo(skillId);
        assertThat(assessment.recommendation()).isEqualTo("reject_or_merge_existing_skill");
    }

    @Test
    void nearDuplicateRecommendsMerge() {
        UUID skillId = UUID.randomUUID();

        SkillDuplicateAssessment assessment = detector.assessAgainst(
                candidate("Test design coverage", "Test design coverage checklist", "Test design coverage checklist"),
                List.of(skill(skillId, "", "Test design coverage", "Test design coverage workflow"))
        );

        assertThat(assessment.level()).isEqualTo(DuplicateRiskLevel.NEAR);
        assertThat(assessment.targetSkillId()).isEqualTo(skillId);
        assertThat(assessment.recommendation()).isEqualTo("merge_with_existing_skill");
    }

    private AgentSkillCandidate candidate(String title, String summary, String body) {
        Instant now = Instant.parse("2026-07-03T00:00:00Z");
        SkillScope scope = SkillScope.workspace("project", "test-design", Set.of("agent"), Set.of("AGENT"));
        return new AgentSkillCandidate(
                UUID.randomUUID(),
                title,
                summary,
                body,
                CandidateSource.RUNTIME_TRAJECTORY,
                CandidateStatus.EXTRACTED,
                scope,
                new SkillEvidence(
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        List.of("trajectory:1"),
                        List.of("runtime_completed"),
                        "Successful redacted runtime evidence",
                        scope,
                        now
                ),
                null,
                null,
                SkillQualityScore.emptyDraft("not_scored"),
                Map.of(),
                now,
                now
        );
    }

    private SkillSummaryResponse skill(UUID skillId, String slug, String name, String description) {
        OffsetDateTime now = OffsetDateTime.parse("2026-07-03T00:00:00Z");
        return new SkillSummaryResponse(
                skillId,
                slug,
                name,
                description,
                "active",
                "workspace",
                "manual",
                "",
                "",
                UUID.randomUUID(),
                1,
                "hash",
                "valid",
                0,
                now,
                now
        );
    }
}
