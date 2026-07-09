package com.svedentsov.qa.orchestration.runtime.postrun;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeTraceEvent;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectory;
import io.r2dbc.postgresql.codec.Json;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class PostRunReviewTrajectoryRequestFactoryTest {

    private ObjectMapper objectMapper;
    private PostRunReviewTrajectoryRequestFactory factory;

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper().findAndRegisterModules();
        factory = new PostRunReviewTrajectoryRequestFactory(objectMapper);
    }

    @Test
    void extractsRuntimeModeAndTaskBoardSourceFromTrace() throws JsonProcessingException {
        UUID trajectoryId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        AgentRuntimeTrajectory trajectory = trajectory(trajectoryId, taskId, sessionId, List.of(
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
    void detectsScheduledAgentAndNoAgentTraces() throws JsonProcessingException {
        AgentRuntimeTrajectory agentTrajectory = trajectory(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), List.of(
                event(AgentRuntimeTraceEvent.SCHEDULED_AGENT_RUNTIME_RESULT, Map.of("success", true))
        ));
        AgentRuntimeTrajectory noAgentTrajectory = trajectory(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), List.of(
                event(AgentRuntimeTraceEvent.SCHEDULED_NO_AGENT_EXECUTION, Map.of("success", true))
        ));

        assertThat(factory.fromTrajectory(agentTrajectory).source()).isEqualTo("scheduled_agent");
        assertThat(factory.isNoAgentScheduledTrace(noAgentTrajectory)).isTrue();
    }

    private AgentRuntimeTrajectory trajectory(
            UUID trajectoryId,
            UUID taskId,
            UUID sessionId,
            List<Map<String, Object>> trace
    ) throws JsonProcessingException {
        AgentRuntimeTrajectory trajectory = new AgentRuntimeTrajectory();
        trajectory.setId(trajectoryId);
        trajectory.setTaskId(taskId);
        trajectory.setSessionId(sessionId);
        trajectory.setInteractionMode("AGENT");
        trajectory.setTraceJson(Json.of(objectMapper.writeValueAsString(trace)));
        return trajectory;
    }

    private Map<String, Object> event(String event, Map<String, Object> details) {
        return Map.of(
                "event", event,
                "message", event,
                "details", details
        );
    }
}
