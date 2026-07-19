package com.svedentsov.qa.audit.infrastructure;

import com.svedentsov.qa.audit.application.AuditOperationsSnapshot;
import com.svedentsov.qa.audit.application.AuditOperationsSnapshotProvider;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

@Repository
public class AuditOperationsRepository implements AuditOperationsSnapshotProvider {

    private final DatabaseClient databaseClient;

    public AuditOperationsRepository(DatabaseClient databaseClient) {
        this.databaseClient = databaseClient;
    }

    @Override
    public Mono<AuditOperationsSnapshot> snapshot() {
        return databaseClient.sql("""
                        SELECT
                            (
                                SELECT count(*)
                                  FROM audit_events event
                                  JOIN audit_retention_policies policy
                                    ON policy.retention_class = event.retention_class
                                 WHERE policy.enabled
                                   AND event.recorded_at < now() - policy.retain_for
                            ) AS retention_backlog,
                            (
                                SELECT count(*)
                                  FROM audit_events
                                 WHERE encode(
                                     digest(convert_to(canonical_payload, 'UTF8'), 'sha256'),
                                     'hex'
                                 ) <> btrim(integrity_hash)
                            ) AS integrity_mismatches,
                            (
                                SELECT count(*)
                                  FROM audit_retention_purge_runs receipt
                                 WHERE NOT EXISTS (
                                     SELECT 1
                                       FROM audit_events event
                                      WHERE event.source_system = 'audit_retention'
                                        AND event.source_record_type = 'purge_run'
                                        AND event.source_record_id = receipt.run_id::TEXT
                                        AND event.source_sequence = 0
                                 )
                            ) AS missing_retention_events,
                            (
                                SELECT count(*) FROM audit_event_outbox
                                 WHERE status = 'QUARANTINED'
                            ) AS quarantined_outbox,
                            (
                                SELECT count(*) FROM audit_event_outbox
                                 WHERE (status IN ('PENDING', 'RETRY') AND available_at <= now())
                                    OR (status = 'PROCESSING' AND lease_until < now())
                            ) AS claimable_outbox,
                            COALESCE((
                                SELECT EXTRACT(EPOCH FROM (now() - min(created_at)))
                                  FROM audit_event_outbox
                                 WHERE status IN ('PENDING', 'RETRY')
                                   AND available_at <= now()
                            ), 0) AS oldest_claimable_age_seconds
                        """)
                .map((row, metadata) -> new AuditOperationsSnapshot(
                        number(row.get("retention_backlog", Number.class)),
                        number(row.get("integrity_mismatches", Number.class)),
                        number(row.get("missing_retention_events", Number.class)),
                        number(row.get("quarantined_outbox", Number.class)),
                        number(row.get("claimable_outbox", Number.class)),
                        Math.max(0L, number(row.get("oldest_claimable_age_seconds", Number.class)))
                ))
                .one()
                .defaultIfEmpty(new AuditOperationsSnapshot(0, 0, 0, 0, 0, 0));
    }

    private long number(Number value) {
        return value == null ? 0L : value.longValue();
    }
}
