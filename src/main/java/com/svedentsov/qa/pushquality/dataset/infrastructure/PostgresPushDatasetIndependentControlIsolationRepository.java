package com.svedentsov.qa.pushquality.dataset.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.dataset.application
    .PushDatasetIndependentControlIsolationPort;
import com.svedentsov.qa.pushquality.infrastructure.r2dbc.PushR2dbcJsonCodec;
import io.r2dbc.postgresql.api.PostgresqlException;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.reactive.TransactionalOperator;
import org.springframework.transaction.support.DefaultTransactionDefinition;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.util.retry.Retry;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

import static com.svedentsov.qa.pushquality.application.PushQualityFailure
    .FailureKind.CONFLICT;

@Repository
public class PostgresPushDatasetIndependentControlIsolationRepository
    implements PushDatasetIndependentControlIsolationPort {

    private static final String RECEIPT_TABLE =
        "push_quality_dataset_control_isolation_receipts_v919";
    private static final Set<String> REPLAY_UNIQUE_CONSTRAINTS = Set.of(
        "uq_push_quality_dataset_control_isolation_scope_v919",
        "uq_push_quality_dataset_control_isolation_key_v919"
    );
    private static final Retry RECEIPT_RACE_RETRY = Retry.max(1)
        .filter(PostgresPushDatasetIndependentControlIsolationRepository
            ::isReceiptRace)
        .onRetryExhaustedThrow((spec, signal) -> signal.failure());

    private final DatabaseClient database;
    private final PushR2dbcJsonCodec json;
    private final TransactionalOperator transactions;

    public PostgresPushDatasetIndependentControlIsolationRepository(
        DatabaseClient database,
        ObjectMapper mapper,
        ReactiveTransactionManager transactionManager
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.json = new PushR2dbcJsonCodec(
            Objects.requireNonNull(mapper, "mapper")
        );
        DefaultTransactionDefinition definition =
            new DefaultTransactionDefinition();
        definition.setIsolationLevel(
            TransactionDefinition.ISOLATION_REPEATABLE_READ
        );
        this.transactions = TransactionalOperator.create(
            Objects.requireNonNull(transactionManager, "transactionManager"),
            definition
        );
    }

    @Override
    public <T> Mono<T> inProjectIsolationTransaction(
        UUID projectId,
        Supplier<Mono<T>> work
    ) {
        if (projectId == null || work == null) {
            return Mono.error(new PushQualityFailure(
                CONFLICT, "PUSH_DATASET_CONTROL_ISOLATION_SCOPE_INVALID"
            ));
        }
        // The receipt's scope and idempotency constraints serialize concurrent
        // inserts. Under REPEATABLE READ, however, the losing transaction keeps
        // its pre-wait snapshot and cannot observe the winner's row. Restart the
        // entire transaction once so the normal replay/conflict lookup runs with
        // a fresh snapshot. Only the two receipt uniqueness constraints qualify;
        // census, ACL, and validation failures remain final.
        return Mono.defer(() -> transactions.transactional(Mono.defer(work)))
            .retryWhen(RECEIPT_RACE_RETRY);
    }

    @Override
    public Mono<Instant> transactionCutoff() {
        return database.sql("SELECT statement_timestamp() AS cutoff")
            .map((row, ignored) -> required(row, "cutoff",
                OffsetDateTime.class).toInstant())
            .one();
    }

    @Override
    public Mono<RevisionScope> findTemporalRevisionScope(
        UUID projectId,
        UUID datasetId,
        UUID revisionId
    ) {
        return database.sql("""
                SELECT revision.id AS revision_id,
                       revision.project_id,
                       revision.dataset_id,
                       dataset.purpose AS dataset_purpose,
                       revision.revision_number,
                       revision.dataset_revision,
                       revision.purpose AS revision_purpose,
                       revision.item_count AS revision_item_count,
                       revision.content_sha256,
                       revision.source_ready_manifest_id,
                       revision.source_ready_manifest_sha256,
                       manifest.purpose AS manifest_purpose,
                       manifest.revision AS manifest_revision,
                       manifest.manifest_sha256,
                       manifest.item_count AS manifest_item_count,
                       manifest.target_evaluator_code,
                       manifest.anchor_evaluator_version_id,
                       manifest.published_at AS manifest_published_at
                  FROM push_quality_dataset_revisions revision
                  JOIN push_quality_datasets dataset
                    ON dataset.id = revision.dataset_id
                   AND dataset.project_id = revision.project_id
                  JOIN push_quality_dataset_ready_manifests manifest
                    ON manifest.id = revision.source_ready_manifest_id
                   AND manifest.project_id = revision.project_id
                   AND manifest.dataset_id = revision.dataset_id
                   AND manifest.revision = revision.dataset_revision
                   AND manifest.manifest_sha256 =
                       revision.source_ready_manifest_sha256
                 WHERE revision.project_id = :projectId
                   AND revision.dataset_id = :datasetId
                   AND revision.id = :revisionId
                   AND revision.source_ready_manifest_id IS NOT NULL
                   AND revision.source_ready_manifest_sha256 IS NOT NULL
                """)
            .bind("projectId", projectId)
            .bind("datasetId", datasetId)
            .bind("revisionId", revisionId)
            .map((row, ignored) -> new RevisionScope(
                required(row, "project_id", UUID.class),
                required(row, "dataset_id", UUID.class),
                required(row, "revision_id", UUID.class),
                required(row, "revision_number", Long.class),
                required(row, "dataset_revision", Long.class),
                required(row, "dataset_purpose", String.class),
                required(row, "revision_purpose", String.class),
                required(row, "revision_item_count", Integer.class),
                required(row, "content_sha256", String.class),
                required(row, "source_ready_manifest_id", UUID.class),
                required(row, "source_ready_manifest_sha256", String.class),
                required(row, "manifest_purpose", String.class),
                required(row, "manifest_revision", Long.class),
                required(row, "manifest_sha256", String.class),
                required(row, "manifest_item_count", Integer.class),
                row.get("target_evaluator_code", String.class),
                row.get("anchor_evaluator_version_id", UUID.class),
                required(row, "manifest_published_at",
                    OffsetDateTime.class).toInstant()
            )).one();
    }

    @Override
    public Flux<ReviewedItem> listReviewedItems(
        UUID projectId,
        UUID datasetId,
        UUID revisionId,
        UUID manifestId
    ) {
        return database.sql("""
                SELECT revision_item.item_id,
                       revision_item.ordinal,
                       revision_item.item_revision,
                       revision_item.source_item_version_id,
                       revision_item.label_status,
                       revision_item.source_input_sha256,
                       revision_item.source_oracle_sha256,
                       revision_item.source_input_snapshot,
                       manifest_item.final_label_status,
                       manifest_item.input_sha256 AS manifest_input_sha256,
                       manifest_item.oracle_sha256 AS manifest_oracle_sha256,
                       version.label_status AS version_label_status,
                       version.review_state,
                       version.adjudication_state,
                       version.input_sha256 AS version_input_sha256,
                       version.oracle_sha256 AS version_oracle_sha256,
                       version.labeled_by,
                       version.reviewed_by,
                       version.adjudicated_by,
                       (
                           manifest_item.item_id IS NOT NULL
                           AND manifest_item.item_version_id =
                               revision_item.source_item_version_id
                           AND manifest_item.item_revision =
                               revision_item.item_revision
                           AND manifest_item.input_sha256 =
                               revision_item.source_input_sha256
                           AND manifest_item.oracle_sha256 =
                               revision_item.source_oracle_sha256
                           AND manifest_item.final_label_status =
                               revision_item.label_status
                           AND version.id =
                               revision_item.source_item_version_id
                           AND version.project_id = revision_item.project_id
                           AND version.dataset_id = revision_item.dataset_id
                           AND version.item_id = revision_item.item_id
                           AND version.revision =
                               revision_item.item_revision
                           AND version.input_payload =
                               revision_item.source_input_snapshot
                           AND version.oracle_payload =
                               revision_item.source_oracle_snapshot
                           AND version.input_sha256 =
                               revision_item.source_input_sha256
                           AND version.oracle_sha256 =
                               revision_item.source_oracle_sha256
                           AND version.label_status =
                               revision_item.label_status
                           -- Validity is evaluated at the immutable manifest
                           -- revision; a later revision may close this version.
                           AND version.valid_from_revision <=
                               manifest.revision
                           AND (version.valid_to_revision IS NULL
                                OR version.valid_to_revision >
                                    manifest.revision)
                       ) AS exact_source_lineage
                  FROM push_quality_dataset_revision_items revision_item
                  JOIN push_quality_dataset_revisions revision
                    ON revision.id = revision_item.revision_id
                   AND revision.project_id = revision_item.project_id
                   AND revision.dataset_id = revision_item.dataset_id
                  JOIN push_quality_dataset_ready_manifests manifest
                    ON manifest.id = revision.source_ready_manifest_id
                   AND manifest.project_id = revision.project_id
                   AND manifest.dataset_id = revision.dataset_id
                   AND manifest.revision = revision.dataset_revision
                  LEFT JOIN push_quality_dataset_ready_manifest_items
                       manifest_item
                    ON manifest_item.manifest_id = manifest.id
                   AND manifest_item.project_id = revision.project_id
                   AND manifest_item.dataset_id = revision.dataset_id
                   AND manifest_item.item_id = revision_item.item_id
                   AND manifest_item.ordinal = revision_item.ordinal
                  LEFT JOIN push_quality_dataset_item_versions version
                    ON version.id = revision_item.source_item_version_id
                 WHERE revision_item.project_id = :projectId
                   AND revision_item.dataset_id = :datasetId
                   AND revision_item.revision_id = :revisionId
                   AND manifest.id = :manifestId
                 ORDER BY revision_item.ordinal, revision_item.item_id
                """)
            .bind("projectId", projectId)
            .bind("datasetId", datasetId)
            .bind("revisionId", revisionId)
            .bind("manifestId", manifestId)
            .map((row, ignored) -> new ReviewedItem(
                required(row, "item_id", UUID.class),
                required(row, "ordinal", Integer.class),
                required(row, "item_revision", Long.class),
                row.get("source_item_version_id", UUID.class),
                row.get("final_label_status", String.class),
                required(row, "label_status", String.class),
                row.get("review_state", String.class),
                row.get("adjudication_state", String.class),
                row.get("source_input_sha256", String.class),
                row.get("source_oracle_sha256", String.class),
                row.get("manifest_input_sha256", String.class),
                row.get("manifest_oracle_sha256", String.class),
                json.read(row.get("source_input_snapshot"),
                    "source_input_snapshot"),
                row.get("labeled_by", String.class),
                row.get("reviewed_by", String.class),
                row.get("adjudicated_by", String.class),
                Boolean.TRUE.equals(row.get("exact_source_lineage",
                    Boolean.class))
            )).all();
    }

    @Override
    public Mono<Receipt> findByScope(
        UUID projectId,
        UUID datasetId,
        UUID revisionId
    ) {
        return database.sql("""
                SELECT * FROM %s
                WHERE project_id = :projectId AND dataset_id = :datasetId
                  AND revision_id = :revisionId
                """.formatted(RECEIPT_TABLE))
            .bind("projectId", projectId)
            .bind("datasetId", datasetId)
            .bind("revisionId", revisionId)
            .map((row, ignored) -> receipt(row))
            .one();
    }

    @Override
    public Mono<Receipt> findByIdempotencyKey(
        UUID projectId,
        String issuedBy,
        String idempotencyKeyHash
    ) {
        return database.sql("""
                SELECT * FROM %s
                WHERE project_id = :projectId AND issued_by = :issuedBy
                  AND idempotency_key_hash = :keyHash
                """.formatted(RECEIPT_TABLE))
            .bind("projectId", projectId)
            .bind("issuedBy", issuedBy)
            .bind("keyHash", idempotencyKeyHash)
            .map((row, ignored) -> receipt(row))
            .one();
    }

    @Override
    public Mono<Receipt> seal(Seal command) {
        return database.sql("""
                INSERT INTO %s (
                    id, project_id, dataset_id, revision_id, content_sha256,
                    source_ready_manifest_id, source_ready_manifest_sha256,
                    profile_publication_id, evaluator_code,
                    evaluator_version_id, evaluator_version_number,
                    binding_canonical_json, binding_sha256, source_cutoff_at,
                    reference_scope_sha256, reference_count,
                    comparable_reference_count, reviewed_item_count,
                    actor_separation_sha256, evidence_sha256,
                    audit_evidence, audit_evidence_canonical_json, status,
                    idempotency_key_hash,
                    request_fingerprint, issued_by, issued_at
                ) VALUES (
                    :id, :projectId, :datasetId, :revisionId, :contentHash,
                    :manifestId, :manifestHash, :publicationId, :evaluatorCode,
                    :versionId, :versionNumber, :bindingJson, :bindingHash,
                    :cutoff,
                    :scopeHash, :referenceCount, :comparableReferenceCount,
                    :reviewedItemCount, :actorSeparationHash, :evidenceHash,
                    :auditEvidence, :auditEvidenceCanonicalJson, 'CLEAN',
                    :keyHash, :requestFingerprint,
                    :actor, :issuedAt
                ) RETURNING *
                """.formatted(RECEIPT_TABLE))
            .bind("id", command.id())
            .bind("projectId", command.projectId())
            .bind("datasetId", command.datasetId())
            .bind("revisionId", command.revisionId())
            .bind("contentHash", command.contentSha256())
            .bind("manifestId", command.sourceReadyManifestId())
            .bind("manifestHash", command.sourceReadyManifestSha256())
            .bind("publicationId", command.profilePublicationId())
            .bind("evaluatorCode", command.evaluatorCode())
            .bind("versionId", command.evaluatorVersionId())
            .bind("versionNumber", command.evaluatorVersionNumber())
            .bind("bindingJson", command.bindingCanonicalJson())
            .bind("bindingHash", command.bindingSha256())
            .bind("cutoff", timestamp(command.sourceCutoffAt()))
            .bind("scopeHash", command.referenceScopeSha256())
            .bind("referenceCount", command.referenceCount())
            .bind("comparableReferenceCount",
                command.comparableReferenceCount())
            .bind("reviewedItemCount", command.reviewedItemCount())
            .bind("actorSeparationHash", command.actorSeparationSha256())
            .bind("evidenceHash", command.evidenceSha256())
            .bind("auditEvidence", Json.of(command.auditEvidenceJson()))
            .bind("auditEvidenceCanonicalJson",
                command.auditEvidenceCanonicalJson())
            .bind("keyHash", command.idempotencyKeyHash())
            .bind("requestFingerprint", command.requestFingerprint())
            .bind("actor", command.issuedBy())
            .bind("issuedAt", timestamp(command.issuedAt()))
            .map((row, ignored) -> receipt(row))
            .one();
    }

    private Receipt receipt(Row row) {
        return new Receipt(
            required(row, "id", UUID.class),
            required(row, "project_id", UUID.class),
            required(row, "dataset_id", UUID.class),
            required(row, "revision_id", UUID.class),
            required(row, "content_sha256", String.class).trim(),
            required(row, "source_ready_manifest_id", UUID.class),
            required(row, "source_ready_manifest_sha256", String.class)
                .trim(),
            required(row, "profile_publication_id", UUID.class),
            required(row, "evaluator_code", String.class),
            required(row, "evaluator_version_id", UUID.class),
            required(row, "evaluator_version_number", Integer.class),
            required(row, "binding_sha256", String.class).trim(),
            json.read(row.get("binding_canonical_json"),
                "binding_canonical_json"),
            required(row, "source_cutoff_at", OffsetDateTime.class).toInstant(),
            required(row, "reference_scope_sha256", String.class).trim(),
            required(row, "reference_count", Integer.class),
            required(row, "comparable_reference_count", Integer.class),
            required(row, "reviewed_item_count", Integer.class),
            required(row, "actor_separation_sha256", String.class).trim(),
            required(row, "evidence_sha256", String.class).trim(),
            json.read(row.get("audit_evidence"), "audit_evidence"),
            required(row, "status", String.class),
            required(row, "idempotency_key_hash", String.class).trim(),
            required(row, "request_fingerprint", String.class).trim(),
            required(row, "issued_by", String.class),
            required(row, "issued_at", OffsetDateTime.class).toInstant(),
            false
        );
    }

    private static OffsetDateTime timestamp(Instant value) {
        return OffsetDateTime.ofInstant(value, java.time.ZoneOffset.UTC);
    }

    private static <T> T required(Row row, String name, Class<T> type) {
        T value = row.get(name, type);
        if (value == null) {
            throw new IllegalStateException(
                "PUSH_DATASET_CONTROL_ISOLATION_PERSISTENCE_INVALID"
            );
        }
        return value;
    }

    private static boolean isReceiptRace(Throwable error) {
        for (Throwable cause = error; cause != null;
             cause = cause.getCause()) {
            if (cause instanceof PostgresqlException postgres) {
                String constraint = postgres.getErrorDetails()
                    .getConstraintName().orElse(null);
                return REPLAY_UNIQUE_CONSTRAINTS.contains(constraint);
            }
        }
        return false;
    }
}
