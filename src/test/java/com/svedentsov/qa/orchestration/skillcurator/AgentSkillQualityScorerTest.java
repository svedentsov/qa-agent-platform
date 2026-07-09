package com.svedentsov.qa.orchestration.skillcurator;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class AgentSkillQualityScorerTest {

    private final AgentSkillQualityScorer scorer = new AgentSkillQualityScorer();

    @Test
    void producesDeterministicExplainableScore() {
        AgentSkillCandidate candidate = candidate();
        SkillSafetyAssessment safety = new SkillSafetyAssessment(
                true,
                false,
                false,
                false,
                false,
                false,
                false,
                "SAFE_TO_PROPOSE",
                List.of(),
                List.of(),
                Instant.parse("2026-07-03T00:00:00Z")
        );
        SkillDuplicateAssessment duplicates = new SkillDuplicateAssessment(
                DuplicateRiskLevel.NONE,
                null,
                "",
                0.0,
                "create_allowed",
                List.of()
        );

        SkillQualityScore first = scorer.score(candidate, safety, duplicates);
        SkillQualityScore second = scorer.score(candidate, safety, duplicates);

        assertThat(first).isEqualTo(second);
        assertThat(first.overall()).isGreaterThan(0.65);
        assertThat(first.reasons()).contains("candidate_has_reusable_procedure");
    }

    private AgentSkillCandidate candidate() {
        SkillScope scope = SkillScope.workspace("project", "test-design", Set.of("agent"), Set.of("AGENT"));
        SkillEvidence evidence = new SkillEvidence(
                java.util.UUID.randomUUID(),
                java.util.UUID.randomUUID(),
                java.util.UUID.randomUUID(),
                List.of("trajectory:1", "task:2", "session:3"),
                List.of("runtime_started", "capability_selected", "final_answer"),
                "Successful redacted runtime evidence with enough event context for proposal.",
                scope,
                Instant.parse("2026-07-03T00:00:00Z")
        );
        return new AgentSkillCandidate(
                java.util.UUID.randomUUID(),
                "Reusable test design skill",
                "Candidate captures reusable QA procedure from a successful runtime trajectory with enough evidence.",
                """
                        # Reusable test design skill

                        ## When to use
                        Use for similar test design tasks.

                        ## Procedure
                        1. Inspect scoped evidence.
                        2. Keep approval gates.

                        ## Safety boundaries
                        Do not store secrets.
                        """,
                CandidateSource.RUNTIME_TRAJECTORY,
                CandidateStatus.EXTRACTED,
                scope,
                evidence,
                null,
                null,
                SkillQualityScore.emptyDraft("not_scored"),
                Map.of(),
                Instant.parse("2026-07-03T00:00:00Z"),
                Instant.parse("2026-07-03T00:00:00Z")
        );
    }
}
