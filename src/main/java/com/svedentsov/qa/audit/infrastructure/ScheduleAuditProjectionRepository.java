package com.svedentsov.qa.audit.infrastructure;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;

import java.time.OffsetDateTime;

@Repository
public class ScheduleAuditProjectionRepository {

    private final DatabaseClient databaseClient;

    public ScheduleAuditProjectionRepository(DatabaseClient databaseClient) {
        this.databaseClient = databaseClient;
    }

    public Flux<ScheduleAuditProjectionRow> findUnprojected(int limit) {
        if (limit < 1 || limit > 500) {
            return Flux.error(new IllegalArgumentException("Schedule Audit projection limit must be between 1 and 500"));
        }
        return databaseClient.sql("""
                SELECT source_event.id,
                       source_event.scheduled_job_id,
                       source_event.job_execution_id,
                       source_event.action,
                       source_event.source,
                       source_event.created_at
                  FROM schedule_audit_events source_event
                 WHERE source_event.action IN (
                           'execute', 'retry', 'complete', 'complete_with_warnings',
                           'fail', 'retry_exhausted', 'cancel'
                       )
                   AND NOT EXISTS (
                       SELECT 1
                         FROM audit_events projected
                        WHERE projected.source_system = 'schedule'
                          AND projected.source_record_type = 'schedule_audit_events'
                          AND projected.source_record_id = source_event.id::text
                          AND projected.source_sequence = 0
                   )
                 ORDER BY source_event.created_at, source_event.id
                 LIMIT :limit
                """)
                .bind("limit", limit)
                .map((row, metadata) -> new ScheduleAuditProjectionRow(
                        number(row.get("id", Number.class)),
                        number(row.get("scheduled_job_id", Number.class)),
                        nullableNumber(row.get("job_execution_id", Number.class)),
                        row.get("action", String.class),
                        row.get("source", String.class),
                        row.get("created_at", OffsetDateTime.class).toInstant()
                ))
                .all();
    }

    private static long number(Number value) {
        if (value == null) {
            throw new IllegalStateException("Schedule Audit source contains a null required identifier");
        }
        return value.longValue();
    }

    private static Long nullableNumber(Number value) {
        return value == null ? null : value.longValue();
    }
}
