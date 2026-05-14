package com.svedentsov.qa.schedule.service;

import com.svedentsov.qa.schedule.dto.ScheduleResourceRequirementResponse;
import com.svedentsov.qa.schedule.dto.ScheduleTimelineItem;
import com.svedentsov.qa.schedule.model.JobStatus;
import com.svedentsov.qa.schedule.model.JobTriggerType;
import com.svedentsov.qa.schedule.model.ScheduleTargetType;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class ScheduleResourceServiceTest {

    private final ScheduleResourceService service = new ScheduleResourceService(null, null);

    @Test
    void shouldDetectResourceOverloadForSharedPool() {
        ScheduleTimelineItem first = item("first", 1L);
        ScheduleTimelineItem second = item("second", 2L);

        ScheduleResourceService.ResourceAnalysis analysis = service.analyze(
                List.of(first, second),
                Instant.parse("2026-05-13T10:00:00Z"),
                Instant.parse("2026-05-13T11:00:00Z"),
                60,
                ScheduleResourceService.defaultSnapshot()
        );

        assertFalse(analysis.utilization().isEmpty());
        assertFalse(analysis.conflicts().isEmpty());
        assertEquals("RESOURCE_CAPACITY", analysis.conflicts().getFirst().conflictType());
        assertEquals(List.of("GPU_POOL"), analysis.conflicts().getFirst().resourceCodes());
    }

    @Test
    void shouldFallbackToWorkerPoolWhenRequirementsAreEmpty() {
        List<ScheduleResourceRequirementResponse> requirements = service.requirementsForJob(
                42L,
                ScheduleResourceService.defaultSnapshot()
        );

        assertEquals(1, requirements.size());
        assertEquals(ScheduleResourceService.DEFAULT_WORKER_POOL_CODE, requirements.getFirst().resourceCode());
        assertEquals(1, requirements.getFirst().requiredUnits());
        assertEquals("SHARED", requirements.getFirst().usageMode());
    }

    private ScheduleTimelineItem item(String itemId, Long jobId) {
        Instant start = Instant.parse("2026-05-13T10:00:00Z");
        Instant end = Instant.parse("2026-05-13T10:30:00Z");
        return new ScheduleTimelineItem(
                itemId,
                jobId,
                null,
                "job-" + jobId,
                null,
                "AGENT",
                ScheduleTargetType.AGENT,
                "agent-" + jobId,
                "example.Handler",
                JobTriggerType.CRON,
                "CRON",
                start,
                end,
                "2026-05-13 10:00",
                "2026-05-13 10:30",
                1_800_000L,
                true,
                JobStatus.PENDING,
                true,
                "info",
                List.of(),
                List.of(),
                List.of(new ScheduleResourceRequirementResponse(
                        null,
                        jobId,
                        "GPU_POOL",
                        "Пул GPU",
                        "GPU",
                        1,
                        "SHARED",
                        null
                )),
                0,
                1,
                0,
                null
        );
    }
}
