package com.svedentsov.qa.orchestration.runtime.trajectory;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.runtime.AgentContextReferences;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.r2dbc.core.R2dbcEntityTemplate;
import org.springframework.data.r2dbc.core.ReactiveInsertOperation;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AgentRuntimeTrajectoryWriterTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final AgentRuntimeTrajectoryArtifactFactory artifactFactory = new AgentRuntimeTrajectoryArtifactFactory();

    @Test
    void writesTrajectoryEntityThroughTypedJsonArtifacts() throws Exception {
        R2dbcEntityTemplate entityTemplate = mock(R2dbcEntityTemplate.class);
        ReactiveInsertOperation.ReactiveInsert<AgentRuntimeTrajectory> insert = mock(ReactiveInsertOperation.ReactiveInsert.class);
        ArgumentCaptor<AgentRuntimeTrajectory> captor = ArgumentCaptor.forClass(AgentRuntimeTrajectory.class);
        when(entityTemplate.insert(AgentRuntimeTrajectory.class)).thenReturn(insert);
        when(insert.using(any(AgentRuntimeTrajectory.class))).thenAnswer(invocation -> Mono.just(invocation.getArgument(0)));

        AgentRuntimeTrajectoryWriter writer = new AgentRuntimeTrajectoryWriter(entityTemplate, objectMapper);
        UUID sessionId = UUID.randomUUID();
        UUID userMessageId = UUID.randomUUID();
        UUID assistantMessageId = UUID.randomUUID();
        UUID taskId = UUID.randomUUID();
        List<Map<String, Object>> redactedTrace = List.of(
                Map.of("event", "agent_runtime_decision", "details", Map.of("secret", "TOKEN_SECRET_TRACE_WRITER_20260630")),
                Map.of("event", "agent_runtime_final_answer", "details", Map.of("answerLength", 12))
        );
        AgentRuntimeTrajectoryArtifactFactory.AgentRuntimeTrajectoryArtifacts artifacts = artifactFactory.build(
                sessionId,
                userMessageId,
                assistantMessageId,
                taskId,
                InteractionMode.AGENT,
                "user text TOKEN_SECRET_USER_WRITER_20260630",
                "assistant text TOKEN_SECRET_ASSISTANT_WRITER_20260630",
                redactedTrace,
                AgentContextReferences.empty()
        );

        StepVerifier.create(writer.write(new AgentRuntimeTrajectoryWriter.WriteRequest(
                        sessionId,
                        userMessageId,
                        assistantMessageId,
                        taskId,
                        InteractionMode.AGENT,
                        redactedTrace,
                        artifacts,
                        AgentRuntimeTrajectoryProvenance.REAL
                )))
                .assertNext(saved -> assertThat(saved.getAssistantMessageId()).isEqualTo(assistantMessageId))
                .verifyComplete();

        verify(insert).using(captor.capture());
        AgentRuntimeTrajectory trajectory = captor.getValue();
        assertThat(trajectory.getId()).isNotNull();
        assertThat(trajectory.getCreatedAt()).isNotNull();
        assertThat(trajectory.getSessionId()).isEqualTo(sessionId);
        assertThat(trajectory.getInteractionMode()).isEqualTo("AGENT");
        assertThat(trajectory.getStatus()).isEqualTo("COMPLETED");
        assertThat(trajectory.getEventCount()).isEqualTo(2);
        assertThat(trajectory.getExecutionProvenance()).isEqualTo("REAL");
        assertThat(trajectory.getIntegrityStatus()).isEqualTo("VERIFIED");
        assertThat(trajectory.getExcludedFromLearning()).isFalse();
        assertThat(AgentRuntimeTrajectoryIntegrity.verified(trajectory, objectMapper)).isTrue();
        assertThat(trajectory.getTraceJson().asString()).doesNotContain("TOKEN_SECRET_TRACE_WRITER_20260630");
        assertThat(trajectory.getReplayFixtureJson().asString())
                .doesNotContain("TOKEN_SECRET_USER_WRITER_20260630", "TOKEN_SECRET_ASSISTANT_WRITER_20260630");

        Map<String, Object> replay = objectMapper.readValue(trajectory.getReplayFixtureJson().asString(), new TypeReference<>() {
        });
        Map<String, Object> eval = objectMapper.readValue(trajectory.getEvalSummaryJson().asString(), new TypeReference<>() {
        });
        assertThat(replay)
                .containsEntry("status", "COMPLETED")
                .containsEntry("expectedEventCount", 2)
                .containsEntry("contentStored", false);
        assertThat(eval)
                .containsEntry("status", "COMPLETED")
                .containsEntry("eventCount", 2)
                .containsEntry("redacted", true);
    }
}
