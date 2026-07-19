package com.svedentsov.qa.orchestration.runtime.schedule;

import com.svedentsov.qa.orchestration.dto.InteractionMode;
import com.svedentsov.qa.orchestration.dto.UniversalRequest;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeRedactor;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeResult;
import com.svedentsov.qa.orchestration.runtime.AgentRuntimeTraceEvent;
import com.svedentsov.qa.orchestration.runtime.trajectory.AgentRuntimeTrajectoryService;
import com.svedentsov.qa.schedule.entity.ScheduledJob;
import com.svedentsov.qa.schedule.model.JobExecutionResult;
import com.svedentsov.qa.schedule.model.JobTriggerType;
import com.svedentsov.qa.schedule.model.ScheduleTargetType;
import com.svedentsov.qa.shared.reactive.BackgroundTaskSupervisor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ScheduledAgentRuntimeTrajectoryRecorderTest {

    @Mock
    private AgentRuntimeTrajectoryService trajectoryService;

    private final BackgroundTaskSupervisor backgroundTaskSupervisor =
            new ImmediateBackgroundTaskSupervisor();

    @Test
    void recordsScheduledTrajectoryWithRuntimeTraceAndReliabilityMetadata() {
        ScheduledAgentRuntimeLeaseRegistry leaseRegistry = new ScheduledAgentRuntimeLeaseRegistry();
        ScheduledAgentRuntimeTrajectoryRecorder recorder = new ScheduledAgentRuntimeTrajectoryRecorder(
                trajectoryService,
                leaseRegistry,
                backgroundTaskSupervisor
        );
        UUID runId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        ScheduledJob job = scheduledJob(5_501L);
        leaseRegistry.claim(job.getId(), runId, Instant.now(), Duration.ofSeconds(5));
        when(trajectoryService.recordTurnBestEffort(any(), any(), any(), any(), any(), any(), any(), anyList()))
                .thenReturn(Mono.empty());

        try {
            recorder.record(
                    job,
                    request(sessionId, "Analyze scheduled failures"),
                    runId,
                    new AgentRuntimeResult(
                            "Готово",
                            false,
                            List.of(),
                            List.of(Map.of("event", "agent_runtime_started")),
                            null,
                            java.util.List.of()
                    ),
                    new JobExecutionResult(true, "Готово", Map.of(), 10L, 20L, false, null)
            );
        } finally {
            leaseRegistry.release(job.getId(), runId);
        }

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<Map<String, Object>>> traceCaptor = ArgumentCaptor.forClass(List.class);
        verify(trajectoryService).recordTurnBestEffort(
                eq(sessionId),
                isNull(),
                eq(runId),
                eq(runId),
                eq(InteractionMode.AGENT),
                eq("Analyze scheduled failures"),
                eq("Готово"),
                traceCaptor.capture()
        );
        List<Map<String, Object>> trace = traceCaptor.getValue();
        assertThat(trace).hasSize(2);
        assertThat(trace.getLast())
                .containsEntry("event", AgentRuntimeTraceEvent.SCHEDULED_AGENT_RUNTIME_RESULT)
                .containsKey("details");
        Map<?, ?> details = (Map<?, ?>) trace.getLast().get("details");
        assertThat(details.get("scheduledJobId")).isEqualTo(5_501L);
        assertThat(details.get("runtimeRunId")).isEqualTo(runId.toString());
        assertThat(details.get("success")).isEqualTo(true);
        assertThat(details.get("completed")).isEqualTo(true);
        assertThat(details.get("targetType")).isEqualTo(ScheduleTargetType.AGENT.name());
        assertThat(details.get("triggerType")).isEqualTo(JobTriggerType.CRON.name());
        assertThat(details.get("scheduledHeartbeatEnabled")).isEqualTo(true);
    }

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void redactsSecretsBeforeRecordingScheduledTrajectory() {
        ScheduledAgentRuntimeTrajectoryRecorder recorder = new ScheduledAgentRuntimeTrajectoryRecorder(
                trajectoryService,
                new ScheduledAgentRuntimeLeaseRegistry(),
                backgroundTaskSupervisor
        );
        String secret = "TOKEN_SECRET_SCHEDULED_TRAJECTORY_20260630";
        UUID runId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        when(trajectoryService.recordTurnBestEffort(any(), any(), any(), any(), any(), any(), any(), anyList()))
                .thenReturn(Mono.empty());

        recorder.record(
                scheduledJob(5_504L),
                request(sessionId, "Analyze scheduled failures token=" + secret),
                runId,
                new AgentRuntimeResult(
                        "Runtime answer token=" + secret,
                        false,
                        List.of(),
                        List.of(Map.of(
                                "event", "agent_runtime_final_answer",
                                "details", Map.of(
                                        "content", "raw token=" + secret,
                                        "token", secret
                                )
                        )),
                        null,
                        java.util.List.of()
                ),
                new JobExecutionResult(true, "Job message token=" + secret, Map.of(), 10L, 20L, false, null)
        );

        ArgumentCaptor<List> traceCaptor = ArgumentCaptor.forClass(List.class);
        verify(trajectoryService).recordTurnBestEffort(
                eq(sessionId),
                isNull(),
                eq(runId),
                eq(runId),
                eq(InteractionMode.AGENT),
                eq(AgentRuntimeRedactor.redactText("Analyze scheduled failures token=" + secret)),
                eq(AgentRuntimeRedactor.redactText("Job message token=" + secret)),
                traceCaptor.capture()
        );
        assertThat(traceCaptor.getValue().toString())
                .doesNotContain(secret)
                .contains(AgentRuntimeRedactor.REDACTED);
    }

    @Test
    void skipsRecordWhenRequiredRuntimeDataIsMissing() {
        ScheduledAgentRuntimeTrajectoryRecorder recorder = new ScheduledAgentRuntimeTrajectoryRecorder(
                trajectoryService,
                new ScheduledAgentRuntimeLeaseRegistry(),
                backgroundTaskSupervisor
        );

        recorder.record(
                scheduledJob(5_502L),
                request(UUID.randomUUID(), "Analyze scheduled failures"),
                UUID.randomUUID(),
                null,
                new JobExecutionResult(true, "Готово", Map.of(), 10L, 20L, false, null)
        );

        verify(trajectoryService, never()).recordTurnBestEffort(
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                any(),
                anyList()
        );
    }

    @Test
    void doesNotBreakScheduledRunWhenTrajectoryPersistenceFails() {
        ScheduledAgentRuntimeTrajectoryRecorder recorder = new ScheduledAgentRuntimeTrajectoryRecorder(
                trajectoryService,
                new ScheduledAgentRuntimeLeaseRegistry(),
                backgroundTaskSupervisor
        );
        when(trajectoryService.recordTurnBestEffort(any(), any(), any(), any(), any(), any(), any(), anyList()))
                .thenReturn(Mono.error(new IllegalStateException("storage unavailable")));

        assertThatCode(() -> recorder.record(
                scheduledJob(5_503L),
                request(UUID.randomUUID(), "Analyze scheduled failures"),
                UUID.randomUUID(),
                new AgentRuntimeResult("Готово", false, List.of(), List.of(),
                null,
                java.util.List.of()),
                new JobExecutionResult(true, "Готово", Map.of(), 10L, 20L, false, null)
        )).doesNotThrowAnyException();
    }

    private static ScheduledJob scheduledJob(Long id) {
        ScheduledJob job = new ScheduledJob();
        job.setId(id);
        job.setTargetType(ScheduleTargetType.AGENT);
        job.setTriggerType(JobTriggerType.CRON);
        job.setTimeoutMs(1_000L);
        return job;
    }

    private static UniversalRequest request(UUID sessionId, String query) {
        return new UniversalRequest(
                query,
                sessionId,
                null,
                null,
                List.of(),
                null,
                null,
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                "qa-model",
                InteractionMode.AGENT
        );
    }

    private static final class ImmediateBackgroundTaskSupervisor
            implements BackgroundTaskSupervisor {

        @Override
        public UUID launch(String operation, Mono<Void> work) {
            throw new AssertionError("Trajectory recorder must await persistence, not launch it");
        }

        @Override
        public <T> T await(String operation, Mono<T> work, Duration timeout) {
            return work.toFuture().join();
        }
    }
}
