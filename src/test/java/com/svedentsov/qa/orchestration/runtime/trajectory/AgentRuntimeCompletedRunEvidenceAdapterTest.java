package com.svedentsov.qa.orchestration.runtime.trajectory;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.orchestration.improvement.contract.CompletedRunEvidence;
import com.svedentsov.qa.orchestration.improvement.contract.CompletedRunEvidenceQueryPort;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AgentRuntimeCompletedRunEvidenceAdapterTest {

    private final AgentRuntimeTrajectoryRepository repository = mock(AgentRuntimeTrajectoryRepository.class);
    private final AgentRuntimeTrajectoryService trajectoryService = mock(AgentRuntimeTrajectoryService.class);
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final AgentRuntimeCompletedRunEvidenceAdapter adapter = new AgentRuntimeCompletedRunEvidenceAdapter(
            repository, trajectoryService, objectMapper);

    @Test
    void findByIdMapsTraceEvaluationIdentityAndEvidenceReferences() {
        AgentRuntimeTrajectory trajectory = trajectory("AGENT", "2026-07-03T08:00:00Z");
        Map<String, Object> evaluation = Map.of("status", "COMPLETED", "score", 0.84d);
        List<Map<String, Object>> trace = List.of(Map.of("event", "test_generated"));
        when(repository.findById(trajectory.getId())).thenReturn(Mono.just(trajectory));
        when(trajectoryService.parseTrace(trajectory)).thenReturn(trace);
        when(trajectoryService.parseEvalSummary(trajectory)).thenReturn(evaluation);

        StepVerifier.create(adapter.findById(trajectory.getId()))
                .assertNext(run -> {
                    assertThat(run.trajectoryId()).isEqualTo(trajectory.getId());
                    assertThat(run.trace()).isEqualTo(trace);
                    assertThat(run.evaluation()).containsEntry("score", 0.84d);
                    assertThat(run.userMessageId()).isEqualTo(trajectory.getUserMessageId());
                    assertThat(run.assistantMessageId()).isEqualTo(trajectory.getAssistantMessageId());
                    assertThat(run.evidenceRefs()).containsExactly(
                            "trajectory:" + trajectory.getId(),
                            "assistantMessage:" + trajectory.getAssistantMessageId(),
                            "task:" + trajectory.getTaskId(),
                            "session:" + trajectory.getSessionId()
                    );
                })
                .verifyComplete();
    }

    @Test
    void searchKeepsDoctorWindowModeOrderingAndLimitSemantics() {
        AgentRuntimeTrajectory older = trajectory("AGENT", "2026-07-03T08:00:00Z");
        AgentRuntimeTrajectory newest = trajectory("AGENT", "2026-07-03T08:30:00Z");
        AgentRuntimeTrajectory otherMode = trajectory("CHAT", "2026-07-03T08:45:00Z");
        AgentRuntimeTrajectory outside = trajectory("AGENT", "2026-07-03T06:00:00Z");
        when(repository.findAll()).thenReturn(Flux.just(older, otherMode, outside, newest));

        StepVerifier.create(adapter.search(new CompletedRunEvidenceQueryPort.Search(
                        Instant.parse("2026-07-03T07:00:00Z"),
                        Instant.parse("2026-07-03T09:00:00Z"),
                        "AGENT",
                        1
                )))
                .assertNext(run -> assertThat(run.trajectoryId()).isEqualTo(newest.getId()))
                .verifyComplete();
    }

    @Test
    void neverExposesRunningTrajectoryAsCompletedRun() {
        AgentRuntimeTrajectory running = trajectory("AGENT", "2026-07-03T08:00:00Z");
        running.setStatus("RUNNING");
        AgentRuntimeTrajectory completed = trajectory("AGENT", "2026-07-03T08:30:00Z");
        when(repository.findById(running.getId())).thenReturn(Mono.just(running));
        when(repository.findAll()).thenReturn(Flux.just(running, completed));

        StepVerifier.create(adapter.findById(running.getId())).verifyComplete();
        StepVerifier.create(adapter.search(new CompletedRunEvidenceQueryPort.Search(
                        Instant.parse("2026-07-03T07:00:00Z"),
                        Instant.parse("2026-07-03T09:00:00Z"),
                        "AGENT",
                        10
                )))
                .assertNext(run -> assertThat(run.trajectoryId()).isEqualTo(completed.getId()))
                .verifyComplete();
    }

    private AgentRuntimeTrajectory trajectory(String mode, String createdAt) {
        AgentRuntimeTrajectory trajectory = new AgentRuntimeTrajectory();
        trajectory.setId(UUID.randomUUID());
        trajectory.setSessionId(UUID.randomUUID());
        trajectory.setTaskId(UUID.randomUUID());
        trajectory.setUserMessageId(UUID.randomUUID());
        trajectory.setAssistantMessageId(UUID.randomUUID());
        trajectory.setInteractionMode(mode);
        trajectory.setStatus("COMPLETED");
        trajectory.setEventCount(1);
        trajectory.setFinalEvent("final_answer");
        trajectory.setExecutionProvenance("REAL");
        trajectory.setIntegrityStatus("VERIFIED");
        trajectory.setExcludedFromLearning(false);
        trajectory.setCreatedAt(Instant.parse(createdAt));
        trajectory.setIntegrityHash(AgentRuntimeTrajectoryIntegrity.hash(trajectory, objectMapper));
        return trajectory;
    }
}
