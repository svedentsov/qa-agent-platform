package com.svedentsov.qa.schedule.service;

import com.svedentsov.qa.schedule.entity.ScheduledJob;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScheduleFailureSignatureServiceTest {

    private final ScheduleFailureSignatureService service = new ScheduleFailureSignatureService();

    @Test
    void shouldCreateStableClusterForSameNormalizedTimeout() {
        ScheduledJob job = job("billing.SyncAccountsHandler");

        ScheduleFailureSignatureService.FailureMetadata first = service.metadata(
                job,
                job.getHandlerClass(),
                "TIMEOUT",
                "connect ETIMEDOUT 10.23.45.67:443 at 2026-05-07T10:15:30Z request 12345",
                "{\"service\":\"AccountsService\",\"endpoint\":\"https://accounts.internal/api/v1/summary\"}",
                null
        );
        ScheduleFailureSignatureService.FailureMetadata second = service.metadata(
                job,
                job.getHandlerClass(),
                "TIMEOUT",
                "connect ETIMEDOUT 10.55.99.11:443 at 2026-05-08T10:15:30Z request 67890",
                "{\"service\":\"AccountsService\",\"endpoint\":\"https://accounts.internal/api/v1/summary\"}",
                null
        );

        assertEquals(first.failureClusterId(), second.failureClusterId());
        assertTrue(first.failureClusterId().startsWith("cluster-"));
        assertEquals("AccountsService", first.externalService());
        assertEquals("https://accounts.internal/api/v1/summary", first.externalEndpoint());
    }

    @Test
    void shouldSeparateDifferentHandlers() {
        ScheduleFailureSignatureService.FailureMetadata first = service.metadata(
                job("billing.SyncAccountsHandler"),
                "billing.SyncAccountsHandler",
                "TIMEOUT",
                "connect ETIMEDOUT",
                null,
                null
        );
        ScheduleFailureSignatureService.FailureMetadata second = service.metadata(
                job("analytics.GenerateReportsHandler"),
                "analytics.GenerateReportsHandler",
                "TIMEOUT",
                "connect ETIMEDOUT",
                null,
                null
        );

        assertNotEquals(first.failureClusterId(), second.failureClusterId());
    }

    private ScheduledJob job(String handlerClass) {
        ScheduledJob job = new ScheduledJob();
        job.setHandlerClass(handlerClass);
        return job;
    }
}
