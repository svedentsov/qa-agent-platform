package com.svedentsov.qa.schedule.service;

import com.svedentsov.qa.schedule.dto.ScheduleTimelineResponse;
import com.svedentsov.qa.schedule.entity.JobExecution;
import com.svedentsov.qa.schedule.entity.ScheduledJob;
import com.svedentsov.qa.schedule.model.CronExpressionValidator;
import com.svedentsov.qa.schedule.model.JobStatus;
import com.svedentsov.qa.schedule.model.JobTriggerType;
import com.svedentsov.qa.schedule.model.ScheduleTargetType;
import com.svedentsov.qa.schedule.model.ScheduledExecutionMode;
import com.svedentsov.qa.schedule.repository.JobExecutionRepository;
import com.svedentsov.qa.schedule.repository.ScheduledJobRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ScheduleTimelineServiceTest {

    @Mock
    private ScheduledJobRepository scheduledJobRepository;

    @Mock
    private JobExecutionRepository jobExecutionRepository;

    private ScheduleTimelineService service;

    @BeforeEach
    void setUp() {
        ScheduleCalculationService calculationService = new ScheduleCalculationService(new CronExpressionValidator());
        ScheduleOccurrenceService occurrenceService = new ScheduleOccurrenceService(calculationService);
        service = new ScheduleTimelineService(
                scheduledJobRepository,
                jobExecutionRepository,
                calculationService,
                occurrenceService,
                new ScheduleTimelineConflictDetector(),
                Clock.fixed(Instant.parse("2026-05-13T09:30:00Z"), ZoneOffset.UTC)
        );
    }

    @Test
    void shouldBuildTimelineAndDetectHandlerConflicts() {
        ScheduledJob first = oneTimeJob(1L, "supplier-risk", "risk.Handler", "2026-05-13T10:00:00Z");
        ScheduledJob second = oneTimeJob(2L, "s3-export", "risk.Handler", "2026-05-13T10:15:00Z");

        when(scheduledJobRepository.findAll()).thenReturn(Flux.just(first, second));
        when(jobExecutionRepository.findTimelineExecutions(any(), any())).thenReturn(Flux.empty());

        StepVerifier.create(service.getTimeline(
                        Instant.parse("2026-05-13T09:00:00Z"),
                        Instant.parse("2026-05-13T12:00:00Z"),
                        "UTC",
                        60,
                        null,
                        null,
                        null,
                        true,
                        null,
                        null,
                        null
                ))
                .assertNext(response -> {
                    assertEquals(2, response.summary().totalItems());
                    assertEquals(1, response.summary().conflictCount());
                    assertEquals("Пересечение по обработчику", response.conflicts().getFirst().reason());
                    assertEquals("warning", response.groups().getFirst().items().getFirst().severity());
                    assertFalse(response.resourceUtilization().isEmpty());
                })
                .verifyComplete();
    }

    @Test
    void shouldUseExecutionDurationAndStatusWhenExecutionMatchesOccurrence() {
        ScheduledJob job = oneTimeJob(1L, "clickstream", "etl.Handler", "2026-05-13T10:00:00Z");
        JobExecution execution = execution(99L, 1L, "2026-05-13T10:00:00Z", JobStatus.COMPLETED, 120_000L);

        when(scheduledJobRepository.findAll()).thenReturn(Flux.just(job));
        when(jobExecutionRepository.findTimelineExecutions(any(), any())).thenReturn(Flux.just(execution));

        StepVerifier.create(service.getTimeline(
                        Instant.parse("2026-05-13T09:00:00Z"),
                        Instant.parse("2026-05-13T12:00:00Z"),
                        "UTC",
                        60,
                        null,
                        null,
                        null,
                        true,
                        null,
                        null,
                        null
                ))
                .assertNext(response -> {
                    assertEquals(1, response.summary().totalItems());
                    assertEquals(99L, response.groups().getFirst().items().getFirst().executionId());
                    assertEquals(JobStatus.COMPLETED, response.groups().getFirst().items().getFirst().status());
                    assertEquals(120_000L, response.groups().getFirst().items().getFirst().estimatedDurationMs());
                })
                .verifyComplete();
    }

    @Test
    void shouldFilterByTargetTypeAndStatus() {
        ScheduledJob agent = oneTimeJob(1L, "agent-job", "agent.Handler", "2026-05-13T10:00:00Z");
        agent.setTargetType(ScheduleTargetType.AGENT);
        agent.setExecutionMode(ScheduledExecutionMode.GATED_AGENT);
        ScheduledJob pipeline = oneTimeJob(2L, "pipeline-job", "pipeline.Handler", "2026-05-13T10:00:00Z");
        pipeline.setTargetType(ScheduleTargetType.PIPELINE);

        when(scheduledJobRepository.findAll()).thenReturn(Flux.just(agent, pipeline));
        when(jobExecutionRepository.findTimelineExecutions(any(), any())).thenReturn(Flux.empty());

        StepVerifier.create(service.getTimeline(
                        Instant.parse("2026-05-13T09:00:00Z"),
                        Instant.parse("2026-05-13T12:00:00Z"),
                        "UTC",
                        60,
                        java.util.List.of(JobStatus.PENDING),
                        null,
                        null,
                        true,
                        null,
                        java.util.List.of(ScheduleTargetType.AGENT),
                        null
                ))
                .assertNext(response -> {
                    assertEquals(1, response.summary().totalItems());
                    assertEquals("AGENT", response.groups().getFirst().id());
                    assertEquals(ScheduledExecutionMode.GATED_AGENT, response.groups().getFirst().items().getFirst().executionMode());
                    assertTrue(response.groups().getFirst().items().stream().allMatch(item -> item.name().equals("agent-job")));
                })
                .verifyComplete();
    }

    private ScheduledJob oneTimeJob(Long id, String name, String handlerClass, String executeAt) {
        ScheduledJob job = new ScheduledJob();
        job.setId(id);
        job.setName(name);
        job.setTriggerType(JobTriggerType.ONE_TIME);
        job.setExecuteAt(Instant.parse(executeAt));
        job.setTimeZone("UTC");
        job.setHandlerClass(handlerClass);
        job.setStatus(JobStatus.PENDING);
        job.setTimeoutMs(30L * 60L * 1000L);
        job.setCreatedAt(Instant.parse("2026-05-13T00:00:00Z"));
        job.setEnabled(true);
        return job;
    }

    private JobExecution execution(Long id, Long jobId, String scheduledAt, JobStatus status, Long durationMs) {
        JobExecution execution = new JobExecution();
        execution.setId(id);
        execution.setScheduledJobId(jobId);
        execution.setScheduledAt(Instant.parse(scheduledAt));
        execution.setStartedAt(Instant.parse(scheduledAt));
        execution.setFinishedAt(Instant.parse(scheduledAt).plusMillis(durationMs));
        execution.setStatus(status);
        execution.setDurationMs(durationMs);
        execution.setHandlerClass("etl.Handler");
        return execution;
    }
}
