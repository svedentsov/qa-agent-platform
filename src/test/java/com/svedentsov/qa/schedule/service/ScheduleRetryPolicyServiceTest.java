package com.svedentsov.qa.schedule.service;

import com.svedentsov.qa.schedule.dto.RetryPolicyView;
import com.svedentsov.qa.schedule.entity.ScheduledJob;
import com.svedentsov.qa.schedule.model.RetryStrategy;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScheduleRetryPolicyServiceTest {

    private final ScheduleRetryPolicyService service = new ScheduleRetryPolicyService();

    @Test
    void shouldBuildDefaultExponentialPolicy() {
        ScheduledJob job = new ScheduledJob();
        job.setMaxRetries(3L);

        RetryPolicyView view = service.view(job);

        assertEquals(3L, view.maxRetries());
        assertEquals(4L, view.maxAttempts());
        assertEquals(RetryStrategy.EXPONENTIAL, view.strategy());
        assertEquals(List.of(30_000L, 60_000L, 120_000L), view.delaySequenceMs());
        assertEquals(Instant.parse("2026-05-06T00:01:00Z"),
                service.nextRetryAt(job, Instant.parse("2026-05-06T00:00:00Z"), 2L));
        assertTrue(view.humanDescription().contains("3 повторных попыток"));
    }

    @Test
    void shouldUseExplicitCustomDelaySequence() {
        ScheduledJob job = new ScheduledJob();
        job.setMaxRetries(4L);
        job.setRetryStrategy(RetryStrategy.CUSTOM);
        job.setRetryDelaySequence("10000, 30000, 120000");

        RetryPolicyView view = service.view(job);

        assertEquals(RetryStrategy.CUSTOM, view.strategy());
        assertEquals(List.of(10_000L, 30_000L, 120_000L, 120_000L), view.delaySequenceMs());
        assertEquals(Instant.parse("2026-05-06T00:02:00Z"),
                service.nextRetryAt(job, Instant.parse("2026-05-06T00:00:00Z"), 4L));
    }

    @Test
    void shouldClampFixedDelayByMaxDelay() {
        ScheduledJob job = new ScheduledJob();
        job.setMaxRetries(2L);
        job.setRetryStrategy(RetryStrategy.FIXED);
        job.setRetryInitialDelayMs(60_000L);
        job.setRetryMaxDelayMs(15_000L);

        RetryPolicyView view = service.view(job);

        assertEquals(List.of(15_000L, 15_000L), view.delaySequenceMs());
        assertEquals(Instant.parse("2026-05-06T00:00:15Z"),
                service.nextRetryAt(job, Instant.parse("2026-05-06T00:00:00Z"), 1L));
    }
}
