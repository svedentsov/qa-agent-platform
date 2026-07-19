package com.svedentsov.qa.audit.application;

import com.svedentsov.qa.audit.domain.AuditActorType;
import com.svedentsov.qa.audit.domain.AuditOutcome;
import com.svedentsov.qa.audit.infrastructure.ScheduleAuditProjectionRow;
import com.svedentsov.qa.shared.security.SecurityContextAccessor;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class ScheduleAuditEventMapperTest {

    private final ScheduleAuditEventMapper mapper = new ScheduleAuditEventMapper(
            new AuditTrustedContextResolver(new SecurityContextAccessor(""))
    );

    @Test
    void mapsScheduledStartWithoutInventingHumanOrCopyingLegacyMessage() {
        var projection = mapper.map(new ScheduleAuditProjectionRow(
                11, 22, 33L, "execute", "SCHEDULED", Instant.parse("2026-07-16T12:00:00Z")
        ));

        assertThat(projection.draft().eventType()).isEqualTo("system.scheduler.job_started");
        assertThat(projection.draft().outcome()).isEqualTo(AuditOutcome.SUCCESS);
        assertThat(projection.draft().target().id()).isEqualTo("22");
        assertThat(projection.draft().source().recordId()).isEqualTo("11");
        assertThat(projection.draft().metadata()).containsEntry("jobType", "SCHEDULED");
        assertThat(projection.trustedContext().actor().type()).isEqualTo(AuditActorType.SYSTEM);
        assertThat(projection.trustedContext().actor().id()).isEqualTo("scheduler");
        assertThat(projection.trustedContext().initiator()).isNull();
        assertThat(projection.trustedContext().correlation().correlationId())
                .isEqualTo("schedule-execution:33");
    }

    @Test
    void mapsWarningsAndTerminalFailureWithStableCodes() {
        var warning = mapper.map(new ScheduleAuditProjectionRow(
                12, 22, 34L, "complete_with_warnings", "RETRY_QUEUE",
                Instant.parse("2026-07-16T12:01:00Z")
        ));
        var failure = mapper.map(new ScheduleAuditProjectionRow(
                13, 22, 35L, "retry_exhausted", "RETRY_QUEUE",
                Instant.parse("2026-07-16T12:02:00Z")
        ));

        assertThat(warning.draft().eventType()).isEqualTo("system.scheduler.job_completed");
        assertThat(warning.draft().outcome()).isEqualTo(AuditOutcome.PARTIAL);
        assertThat(warning.draft().reasonCode()).isEqualTo("COMPLETED_WITH_WARNINGS");
        assertThat(failure.draft().eventType()).isEqualTo("system.scheduler.job_failed");
        assertThat(failure.draft().outcome()).isEqualTo(AuditOutcome.FAILURE);
        assertThat(failure.draft().metadata()).containsEntry("failureCode", "RETRY_EXHAUSTED");
    }
}
