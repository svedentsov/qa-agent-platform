package com.svedentsov.qa.audit.infrastructure;

import com.svedentsov.qa.audit.application.AuditRetentionPurgeReceipt;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.OffsetDateTime;
import java.util.UUID;

@Repository
public class AuditRetentionReceiptRepository {

    private final DatabaseClient databaseClient;

    public AuditRetentionReceiptRepository(DatabaseClient databaseClient) {
        this.databaseClient = databaseClient;
    }

    public Mono<Long> countMissingCompletionEvents() {
        return databaseClient.sql("""
                        SELECT count(*) AS value
                          FROM audit_retention_purge_runs receipt
                         WHERE NOT EXISTS (
                             SELECT 1
                               FROM audit_events event
                              WHERE event.source_system = 'audit_retention'
                                AND event.source_record_type = 'purge_run'
                                AND event.source_record_id = receipt.run_id::TEXT
                                AND event.source_sequence = 0
                         )
                        """)
                .map((row, metadata) -> number(row.get("value", Number.class)).longValue())
                .one()
                .defaultIfEmpty(0L);
    }

    public Flux<AuditRetentionPurgeReceipt> findMissingCompletionEvents(int limit) {
        return databaseClient.sql("""
                        SELECT run_id, manifest_id, retention_class, policy_version, cutoff_at,
                               deleted_count, manifest_digest, executed_by, executed_at
                          FROM audit_retention_purge_runs receipt
                         WHERE NOT EXISTS (
                             SELECT 1
                               FROM audit_events event
                              WHERE event.source_system = 'audit_retention'
                                AND event.source_record_type = 'purge_run'
                                AND event.source_record_id = receipt.run_id::TEXT
                                AND event.source_sequence = 0
                         )
                         ORDER BY executed_at, run_id
                         LIMIT :limit
                        """)
                .bind("limit", limit)
                .map((row, metadata) -> new AuditRetentionPurgeReceipt(
                        row.get("run_id", UUID.class),
                        row.get("manifest_id", UUID.class),
                        row.get("retention_class", String.class),
                        number(row.get("policy_version", Number.class)).longValue(),
                        instant(row.get("cutoff_at", OffsetDateTime.class)),
                        number(row.get("deleted_count", Number.class)).intValue(),
                        row.get("manifest_digest", String.class),
                        row.get("executed_by", String.class),
                        instant(row.get("executed_at", OffsetDateTime.class))
                ))
                .all();
    }

    private Number number(Number value) {
        return value == null ? 0L : value;
    }

    private java.time.Instant instant(OffsetDateTime value) {
        if (value == null) {
            throw new IllegalStateException("Audit retention receipt timestamp is missing");
        }
        return value.toInstant();
    }
}
