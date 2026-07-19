package com.svedentsov.qa.audit.infrastructure;

import com.svedentsov.qa.audit.application.AuditRetentionManifest;
import com.svedentsov.qa.audit.application.AuditRetentionPurgeReceipt;
import org.springframework.r2dbc.core.DatabaseClient;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.UUID;

/** Uses only the execute-only qa_audit_retention_operator connection. */
public final class AuditRetentionRepository {

    private final DatabaseClient databaseClient;

    public AuditRetentionRepository(DatabaseClient databaseClient) {
        this.databaseClient = databaseClient;
    }

    public Mono<AuditRetentionManifest> prepareManifest(
            String retentionClass,
            int hardMax,
            String operatorId,
            Duration manifestTtl
    ) {
        return databaseClient.sql("""
                        SELECT *
                          FROM audit_retention_prepare_manifest(
                              :retentionClass, :hardMax, :operatorId, CAST(:manifestTtl AS interval)
                          )
                        """)
                .bind("retentionClass", retentionClass)
                .bind("hardMax", hardMax)
                .bind("operatorId", operatorId)
                .bind("manifestTtl", manifestTtl.toString())
                .map((row, metadata) -> new AuditRetentionManifest(
                        row.get("manifest_id", UUID.class),
                        row.get("retention_class", String.class),
                        number(row.get("policy_version", Number.class)).longValue(),
                        instant(row.get("cutoff_at", OffsetDateTime.class)),
                        number(row.get("candidate_count", Number.class)).intValue(),
                        row.get("manifest_digest", String.class),
                        instant(row.get("created_at", OffsetDateTime.class)),
                        instant(row.get("expires_at", OffsetDateTime.class))
                ))
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "Audit retention dry run returned no manifest"
                )));
    }

    public Mono<AuditRetentionPurgeReceipt> applyManifest(
            UUID manifestId,
            String expectedDigest,
            int expectedCount,
            String operatorId
    ) {
        return databaseClient.sql("""
                        SELECT *
                          FROM audit_retention_apply_manifest(
                              :manifestId, :expectedDigest, :expectedCount, :operatorId
                          )
                        """)
                .bind("manifestId", manifestId)
                .bind("expectedDigest", expectedDigest)
                .bind("expectedCount", expectedCount)
                .bind("operatorId", operatorId)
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
                .one()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "Audit retention purge returned no receipt"
                )));
    }

    private static Number number(Number value) {
        return value == null ? 0L : value;
    }

    private static java.time.Instant instant(OffsetDateTime value) {
        if (value == null) {
            throw new IllegalStateException("Audit retention timestamp is missing");
        }
        return value.toInstant();
    }
}
