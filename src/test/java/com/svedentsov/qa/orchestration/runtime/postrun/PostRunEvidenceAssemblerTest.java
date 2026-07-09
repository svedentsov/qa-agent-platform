package com.svedentsov.qa.orchestration.runtime.postrun;

import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectory;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectoryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PostRunEvidenceAssemblerTest {

    private AgentRuntimeTrajectoryService trajectoryService;
    private PostRunEvidenceAssembler assembler;

    @BeforeEach
    void setUp() {
        trajectoryService = mock(AgentRuntimeTrajectoryService.class);
        assembler = new PostRunEvidenceAssembler(trajectoryService, new PostRunReviewProperties());
    }

    @Test
    void extractsSignalsAndRedactsFinalEvent() {
        AgentRuntimeTrajectory trajectory = trajectory("COMPLETED", false);
        trajectory.setFinalEvent("done token=TOKEN_SECRET_POST_RUN_123");
        when(trajectoryService.parseTrace(trajectory)).thenReturn(List.of(
                Map.of("event", "agent_runtime_observation", "status", "DENIED_BY_MODE", "artifactId", "artifact:denied-1"),
                Map.of("event", "agent_runtime_decision", "target", "SKILL_UPDATE_PROPOSE"),
                Map.of("event", "runtime_checkpoint_resumed")
        ));

        PostRunEvidencePackage evidence = assembler.assemble(trajectory, request(trajectory.getId()));

        assertThat(evidence.traceEvents())
                .contains("agent_runtime_observation", "agent_runtime_decision", "runtime_checkpoint_resumed");
        assertThat(evidence.signals())
                .contains(
                        PostRunReviewSignal.DENIED_BY_MODE,
                        PostRunReviewSignal.SKILL_UPDATE_PROPOSED,
                        PostRunReviewSignal.APPROVAL_RESUME
                );
        assertThat(evidence.artifactRefs()).contains("artifact:denied-1");
        assertThat(evidence.finalEvent())
                .contains(AgentRuntimeRedactor.REDACTED)
                .doesNotContain("TOKEN_SECRET_POST_RUN_123");
        assertThat(assembler.evidenceSummary(evidence))
                .contains("trajectory=", "signals=")
                .doesNotContain("TOKEN_SECRET_POST_RUN_123");
    }

    @Test
    void classifiesFailedTrajectoryAsSignalEvenWithoutTraceEvents() {
        AgentRuntimeTrajectory trajectory = trajectory("FAILED", true);
        when(trajectoryService.parseTrace(trajectory)).thenReturn(List.of());

        PostRunEvidencePackage evidence = assembler.assemble(trajectory, request(trajectory.getId()));

        assertThat(evidence.signals()).contains(PostRunReviewSignal.FAILED_TRAJECTORY);
        assertThat(evidence.containsError()).isTrue();
    }

    @Test
    void leavesSuccessfulBoringTrajectoryWithoutSignals() {
        AgentRuntimeTrajectory trajectory = trajectory("COMPLETED", false);
        when(trajectoryService.parseTrace(trajectory)).thenReturn(List.of(Map.of("event", "agent_runtime_final_answer")));

        PostRunEvidencePackage evidence = assembler.assemble(trajectory, request(trajectory.getId()));

        assertThat(evidence.signals()).isEmpty();
        assertThat(evidence.traceEvents()).containsExactly("agent_runtime_final_answer");
    }

    @Test
    void marksUnknownRuntimeModeInEvidenceSummary() {
        AgentRuntimeTrajectory trajectory = trajectory("COMPLETED", false);
        when(trajectoryService.parseTrace(trajectory)).thenReturn(List.of(Map.of("event", "agent_runtime_final_answer")));

        PostRunEvidencePackage evidence = assembler.assemble(trajectory, new PostRunReviewRequest(
                trajectory.getId(),
                null,
                "tenant-a",
                UUID.randomUUID().toString(),
                "workspace-a",
                UUID.randomUUID().toString(),
                " ",
                null,
                "agent_runtime",
                false
        ));

        assertThat(evidence.runtimeModeId()).isNull();
        assertThat(evidence.summary())
                .containsEntry("runtimeModeId", "UNKNOWN")
                .containsEntry("runtimeModeKnown", false)
                .containsEntry("runtimeModeFingerprint", "UNKNOWN")
                .containsEntry("runtimeModeFingerprintKnown", false);
        assertThat(assembler.evidenceSummary(evidence))
                .contains("runtimeMode=UNKNOWN", "runtimeModeFingerprint=UNKNOWN");
    }

    private AgentRuntimeTrajectory trajectory(String status, boolean containsError) {
        AgentRuntimeTrajectory trajectory = new AgentRuntimeTrajectory();
        trajectory.setId(UUID.randomUUID());
        trajectory.setTaskId(UUID.randomUUID());
        trajectory.setSessionId(UUID.randomUUID());
        trajectory.setStatus(status);
        trajectory.setContainsError(containsError);
        trajectory.setEventCount(2);
        trajectory.setInteractionMode("AGENT");
        trajectory.setFinalEvent("final");
        trajectory.setCreatedAt(Instant.parse("2026-07-04T00:43:00Z"));
        return trajectory;
    }

    private PostRunReviewRequest request(UUID trajectoryId) {
        return new PostRunReviewRequest(
                trajectoryId,
                null,
                "tenant-a",
                UUID.randomUUID().toString(),
                "workspace-a",
                UUID.randomUUID().toString(),
                "TMS_WORKER",
                "mode_fp",
                "agent_runtime",
                false
        );
    }
}
