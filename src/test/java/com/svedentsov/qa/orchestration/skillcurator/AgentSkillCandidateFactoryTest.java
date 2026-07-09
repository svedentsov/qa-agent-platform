package com.svedentsov.qa.orchestration.skillcurator;

import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectory;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectoryService;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AgentSkillCandidateFactoryTest {

    private final AgentRuntimeTrajectoryService trajectoryService = mock(AgentRuntimeTrajectoryService.class);
    private final AgentSkillCandidateFactory factory = new AgentSkillCandidateFactory(
            trajectoryService,
            Clock.fixed(Instant.parse("2026-07-03T00:00:00Z"), ZoneOffset.UTC)
    );

    @Test
    void successfulRuntimeTraceCreatesCandidateWithEvidenceRefs() {
        AgentRuntimeTrajectory trajectory = trajectory();
        when(trajectoryService.parseTrace(trajectory)).thenReturn(List.of(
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

        assertThat(candidate.source()).isEqualTo(CandidateSource.RUNTIME_TRAJECTORY);
        assertThat(candidate.status()).isEqualTo(CandidateStatus.EXTRACTED);
        assertThat(candidate.evidence().evidenceRefs()).contains(
                "trajectory:" + trajectory.getId(),
                "assistantMessage:" + trajectory.getAssistantMessageId(),
                "task:" + trajectory.getTaskId(),
                "session:" + trajectory.getSessionId()
        );
        assertThat(candidate.evidence().eventNames()).containsExactly("test_case_generated", "coverage_reviewed");
        assertThat(candidate.proposedScope().domain()).isEqualTo("test-design");
        assertThat(candidate.proposedScope().agentIds()).contains("test-designer");
        assertThat(candidate.proposedBody()).contains("## When to use", "## Evidence", "raw prompts, answers, tokens and secrets are not stored");
        assertThat(candidate.proposedBody()).doesNotContain("SECRET_TOKEN_SHOULD_NOT_APPEAR");
    }

    private AgentRuntimeTrajectory trajectory() {
        AgentRuntimeTrajectory trajectory = new AgentRuntimeTrajectory();
        trajectory.setId(UUID.randomUUID());
        trajectory.setSessionId(UUID.randomUUID());
        trajectory.setTaskId(UUID.randomUUID());
        trajectory.setAssistantMessageId(UUID.randomUUID());
        trajectory.setInteractionMode("AGENT");
        trajectory.setStatus("COMPLETED");
        trajectory.setEventCount(2);
        trajectory.setFinalEvent("final_answer");
        trajectory.setContainsError(false);
        trajectory.setCreatedAt(Instant.parse("2026-07-03T00:00:00Z"));
        return trajectory;
    }
}
