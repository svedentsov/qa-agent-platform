package com.svedentsov.qa.orchestration.runtime.postrun;

import com.svedentsov.qa.orchestration.improvement.contract.CompletedRunEvidence;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeTraceEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PostRunReviewTrajectoryRequestFactoryTest {

    private PostRunReviewTrajectoryRequestFactory factory;

    @BeforeEach
    void setUp() {
        factory = new PostRunReviewTrajectoryRequestFactory();
    }

    @Test
    void extractsRuntimeModeAndTaskBoardSourceFromTrace() {
        UUID trajectoryId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        CompletedRunEvidence trajectory = trajectory(trajectoryId, taskId, sessionId, List.of(
                event(
                        AgentRuntimeTraceEvent.AGENT_RUNTIME_STARTED,
                        Map.of("toolsetSnapshot", Map.of(
                                "requestSource", "universal",
                                "runtimeModeId", "TMS_WORKER",
                                "runtimeModeFingerprint", "mode_fp"
                        ))
                ),
                event(AgentRuntimeTraceEvent.AGENT_TASK_BOARD_RESULT_REENTERED, Map.of("taskId", taskId.toString()))
        ));

        PostRunReviewRequest request = factory.fromTrajectory(trajectory);

        assertThat(request.trajectoryId()).isEqualTo(trajectoryId);
        assertThat(request.sourceTaskId()).isEqualTo(taskId);
        assertThat(request.sessionId()).isEqualTo(sessionId.toString());
        assertThat(request.runtimeModeId()).isEqualTo("TMS_WORKER");
        assertThat(request.runtimeModeFingerprint()).isEqualTo("mode_fp");
        assertThat(request.source()).isEqualTo("agent_task_board");
    }

    @Test
    void detectsScheduledAgentAndNoAgentTraces() {
        CompletedRunEvidence agentTrajectory = trajectory(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), List.of(
                event(AgentRuntimeTraceEvent.SCHEDULED_AGENT_RUNTIME_RESULT, Map.of("success", true))
        ));
        CompletedRunEvidence noAgentTrajectory = trajectory(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), List.of(
                event(AgentRuntimeTraceEvent.SCHEDULED_NO_AGENT_EXECUTION, Map.of("success", true))
        ));

        assertThat(factory.fromTrajectory(agentTrajectory).source()).isEqualTo("scheduled_agent");
        assertThat(factory.isNoAgentScheduledTrace(noAgentTrajectory)).isTrue();
    }

    @Test
    void validatesInputAndRecognizesBothNoAgentTerminalEvents() {
        assertThatThrownBy(() -> factory.fromTrajectory(null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(factory.isNoAgentScheduledTrace(null)).isFalse();
        CompletedRunEvidence failed = trajectory(
                UUID.randomUUID(), null, null,
                List.of(Map.of("type", "scheduled_no_agent_execution_failed")));
        assertThat(factory.isNoAgentScheduledTrace(failed)).isTrue();
        CompletedRunEvidence unrelated = trajectory(
                UUID.randomUUID(), null, null,
                List.of(Map.of(), Map.of("name", "other")));
        assertThat(factory.isNoAgentScheduledTrace(unrelated)).isFalse();
    }

    @Test
    void resolvesEverySourcePrecedenceAndScheduledVariant() {
        CompletedRunEvidence background = trajectory(
                UUID.randomUUID(), null, null,
                List.of(Map.of("name", "agent_background_child_result_reentered")));
        CompletedRunEvidence incomplete = trajectory(
                UUID.randomUUID(), null, null,
                List.of(Map.of("type", "scheduled_agent_runtime_incomplete")));
        CompletedRunEvidence runtime = trajectory(
                UUID.randomUUID(), null, null,
                List.of(Map.of("event", "done")));

        assertThat(factory.fromTrajectory(background).source()).isEqualTo("background_delegation");
        assertThat(factory.fromTrajectory(incomplete).source()).isEqualTo("scheduled_agent");
        assertThat(factory.fromTrajectory(runtime).source()).isEqualTo("agent_runtime");
    }

    @Test
    void recursivelyFindsCoordinatesAndNormalizesCustomSource() {
        UUID trajectoryId = UUID.randomUUID();
        String longSource = " CUSTOM_" + "X".repeat(100);
        List<Map<String, Object>> trace = List.of(Map.of(
                "event", "started",
                "details", List.of(Map.of(
                        "tenantId", " tenant-a ",
                        "projectId", "project-a",
                        "workspaceId", "workspace-a",
                        "sessionId", "session-from-trace",
                        "modeId", "MODE_FROM_ALIAS",
                        "modeFingerprint", "fingerprint-from-alias",
                        "requestSource", longSource
                ))
        ));
        CompletedRunEvidence trajectory = trajectory(trajectoryId, null, null, trace);

        PostRunReviewRequest request = factory.fromTrajectory(trajectory);

        assertThat(request.tenantId()).isEqualTo("tenant-a");
        assertThat(request.projectId()).isEqualTo("project-a");
        assertThat(request.workspaceId()).isEqualTo("workspace-a");
        assertThat(request.sessionId()).isEqualTo("session-from-trace");
        assertThat(request.runtimeModeId()).isEqualTo("MODE_FROM_ALIAS");
        assertThat(request.runtimeModeFingerprint()).isEqualTo("fingerprint-from-alias");
        assertThat(request.source()).hasSize(80).startsWith("custom_");
    }

    @Test
    void ignoresContainerValuesAndBlankCoordinatesBeforeFindingLaterScalar() {
        CompletedRunEvidence trajectory = trajectory(
                UUID.randomUUID(), null, null,
                List.of(
                        Map.of("runtimeModeId", Map.of("nested", "ignored"), "requestSource", " "),
                        Map.of("runtimeModeId", List.of("ignored")),
                        Map.of("runtimeMode", " FINAL_MODE ")
                ));

        PostRunReviewRequest request = factory.fromTrajectory(trajectory);

        assertThat(request.runtimeModeId()).isEqualTo("FINAL_MODE");
        assertThat(request.source()).isEqualTo("agent_runtime");
    }

    private CompletedRunEvidence trajectory(
            UUID trajectoryId,
            UUID taskId,
            UUID sessionId,
            List<Map<String, Object>> trace
    ) {
        return new CompletedRunEvidence(
                trajectoryId,
                taskId,
                sessionId,
                "AGENT",
                "COMPLETED",
                trace.size(),
                trace.isEmpty() ? "" : String.valueOf(trace.get(trace.size() - 1).get("event")),
                false,
                "user_hash",
                "assistant_hash",
                Instant.parse("2026-01-01T00:00:00Z"),
                trace,
                "REAL",
                "VERIFIED",
                "integrity_hash",
                false,
                true,
                null,
                null,
                Map.of()
        );
    }

    private Map<String, Object> event(String event, Map<String, Object> details) {
        return Map.of(
                "event", event,
                "message", event,
                "details", details
        );
    }
}
