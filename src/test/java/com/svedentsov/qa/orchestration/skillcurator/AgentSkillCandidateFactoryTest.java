package com.svedentsov.qa.orchestration.skillcurator;

import com.svedentsov.qa.orchestration.improvement.contract.CompletedRunEvidence;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
class AgentSkillCandidateFactoryTest {

    private final AgentSkillCandidateFactory factory = new AgentSkillCandidateFactory(
            Clock.fixed(Instant.parse("2026-07-03T00:00:00Z"), ZoneOffset.UTC),
            namespace -> UUID.fromString("00000000-0000-0000-0000-000000000501")
    );

    @Test
    void successfulRuntimeTraceCreatesCandidateWithEvidenceRefs() {
        CompletedRunEvidence trajectory = trajectory(List.of(
                Map.of(
                        "event", "test_case_generated",
                        "details", Map.of(
                                "agentId", "test-designer",
                                "rawPrompt", "SECRET_TOKEN_SHOULD_NOT_APPEAR"
                        )
                ),
                Map.of("event", "coverage_reviewed")
        ));

        AgentSkillCandidate candidate = factory.fromTrajectory(trajectory);

        assertThat(candidate.candidateId())
                .isEqualTo(UUID.fromString("00000000-0000-0000-0000-000000000501"));
        assertThat(candidate.createdAt()).isEqualTo(Instant.parse("2026-07-03T00:00:00Z"));
        assertThat(candidate.source()).isEqualTo(CandidateSource.RUNTIME_TRAJECTORY);
        assertThat(candidate.status()).isEqualTo(CandidateStatus.EXTRACTED);
        assertThat(candidate.evidence().evidenceRefs()).contains(
                "trajectory:" + trajectory.trajectoryId(),
                "assistantMessage:" + trajectory.assistantMessageId(),
                "task:" + trajectory.sourceTaskId(),
                "session:" + trajectory.sessionId()
        );
        assertThat(candidate.evidence().eventNames()).containsExactly("test_case_generated", "coverage_reviewed");
        assertThat(candidate.proposedScope().domain()).isEqualTo("test-design");
        assertThat(candidate.proposedScope().agentIds()).contains("test-designer");
        assertThat(candidate.proposedBody()).contains("## When to use", "## Evidence", "raw prompts, answers, tokens and secrets are not stored");
        assertThat(candidate.proposedBody()).doesNotContain("SECRET_TOKEN_SHOULD_NOT_APPEAR");
    }

    private CompletedRunEvidence trajectory(List<Map<String, Object>> trace) {
        return new CompletedRunEvidence(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                "AGENT",
                "COMPLETED",
                2,
                "final_answer",
                false,
                "",
                "",
                Instant.parse("2026-07-03T00:00:00Z"),
                trace,
                "REAL",
                "VERIFIED",
                "a".repeat(64),
                false,
                true,
                UUID.randomUUID(),
                UUID.randomUUID(),
                Map.of()
        );
    }
}
