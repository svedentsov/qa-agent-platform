package com.svedentsov.qa.pushquality.dataset.infrastructure;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetReadyManifestFactory.HeldOutBinding;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetReadyManifestFactory.ManifestItem;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetReadyManifestFactory.ReadyManifest;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetReadyManifestPort;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetReadyManifestPort.PublishedManifest;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.UUID;

/**
 * PostgreSQL-only publish transaction for an exact ready-manifest. It writes
 * the immutable header and ordered entries before advancing
 * latest_ready_revision and has no legacy snapshot or latest fallback.
 */
@Repository
public class PostgresPushDatasetReadyManifestRepository
        implements PushDatasetReadyManifestPort {

    private static final String INSERT_HEADER = """
        INSERT INTO push_quality_dataset_ready_manifests(
            id, project_id, dataset_id, dataset_version_id, revision, purpose,
            manifest_contract_version, canonicalizer_version, hash_algorithm,
            manifest_sha256, subject_type, adapter_version,
            input_schema_fingerprint, expected_output_schema_fingerprint,
            oracle_schema_fingerprint, metric_set_fingerprint,
            review_policy_version, coverage_policy_version,
            target_evaluator_code, anchor_evaluator_version_id,
            compatibility_metadata, pinned_reference_coordinates,
            item_count, aggregate_counts, coverage_summary, published_by,
            published_at
        )
        SELECT :manifestId, :projectId, :datasetId, :datasetVersionId,
               :revision, :purpose,
               'push-dataset-ready-manifest-v1',
               'push-evaluator-quality-canonical-json-v1', 'SHA-256',
               :manifestSha256, :subjectType, :adapterVersion,
               :inputSchemaFingerprint, :expectedOutputSchemaFingerprint,
               :oracleSchemaFingerprint, :metricSetFingerprint,
               :reviewPolicyVersion, :coveragePolicyVersion,
               %s,
               :itemCount, CAST(:aggregateCounts AS jsonb),
               CAST(:coverageSummary AS jsonb), :publishedBy, :publishedAt
          FROM push_quality_datasets dataset
          JOIN push_quality_dataset_versions descriptor
           ON descriptor.id = :datasetVersionId
           AND descriptor.project_id = dataset.project_id
           AND descriptor.dataset_id = dataset.id
           AND descriptor.valid_from_revision <= :revision
           AND (
               descriptor.valid_to_revision IS NULL
               OR descriptor.valid_to_revision > :revision
           )
         WHERE dataset.project_id = :projectId
           AND dataset.id = :datasetId
           AND dataset.current_revision = :revision
           AND dataset.purpose = :purpose
           AND descriptor.purpose = :purpose
           AND descriptor.subject_type = :subjectType
           AND descriptor.adapter_version = :adapterVersion
           AND descriptor.input_schema_id = :inputSchemaId
           AND descriptor.input_schema_version = :inputSchemaVersion
           AND descriptor.input_schema_fingerprint = :inputSchemaFingerprint
           AND descriptor.expected_output_schema_id = :expectedOutputSchemaId
           AND descriptor.expected_output_schema_version =
               :expectedOutputSchemaVersion
           AND descriptor.expected_output_schema_fingerprint =
               :expectedOutputSchemaFingerprint
           AND descriptor.oracle_schema_id = :oracleSchemaId
           AND descriptor.oracle_schema_version = :oracleSchemaVersion
           AND descriptor.oracle_schema_fingerprint = :oracleSchemaFingerprint
           AND descriptor.metric_set_id = :metricSetId
           AND descriptor.metric_set_version = :metricSetVersion
           AND descriptor.metric_set_fingerprint = :metricSetFingerprint
           %s
        ON CONFLICT (dataset_id, revision) DO NOTHING
        """;

    private final DatabaseClient database;
    private final ObjectMapper mapper;
    private final TransactionalOperator transactions;

    public PostgresPushDatasetReadyManifestRepository(
            DatabaseClient database,
            ObjectMapper mapper,
            ReactiveTransactionManager transactionManager
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
        this.transactions = TransactionalOperator.create(
            Objects.requireNonNull(transactionManager, "transactionManager")
        );
    }

    @Override
    public Mono<PublishedManifest> publish(ReadyManifest manifest) {
        Objects.requireNonNull(manifest, "manifest");
        return transactions.transactional(
            insertHeader(manifest).flatMap(inserted -> inserted
                ? insertItems(manifest)
                    .then(advanceLatestReadyRevision(manifest))
                    .thenReturn(new PublishedManifest(manifest, true))
                : findExistingExact(manifest)
            )
        );
    }

    private Mono<Boolean> insertHeader(ReadyManifest manifest) {
        HeldOutBinding heldOut = manifest.heldOutBinding();
        String heldOutValues = heldOut == null
            ? "NULL, NULL, NULL, NULL"
            : ":targetEvaluatorCode, :anchorEvaluatorVersionId,"
                + " CAST(:compatibilityMetadata AS jsonb),"
                + " CAST(:pinnedReferenceCoordinates AS jsonb)";
        String targetPredicate = heldOut == null
            ? """
                AND dataset.target_evaluator_code IS NULL
                AND dataset.anchor_evaluator_version_id IS NULL
                """
            : """
                AND dataset.target_evaluator_code = :targetEvaluatorCode
                AND dataset.anchor_evaluator_version_id = :anchorEvaluatorVersionId
                """;
        DatabaseClient.GenericExecuteSpec statement = database.sql(
            INSERT_HEADER.formatted(heldOutValues, targetPredicate)
        )
            .bind("manifestId", manifest.manifestId())
            .bind("projectId", manifest.projectId())
            .bind("datasetId", manifest.datasetId())
            .bind("datasetVersionId", manifest.datasetVersionId())
            .bind("revision", manifest.revision())
            .bind("purpose", manifest.purpose().name())
            .bind("manifestSha256", manifest.manifestSha256())
            .bind("subjectType", manifest.subjectType())
            .bind("adapterVersion", manifest.adapterVersion())
            .bind("inputSchemaId", manifest.inputSchema().schemaId())
            .bind("inputSchemaVersion", manifest.inputSchema().version())
            .bind(
                "inputSchemaFingerprint",
                manifest.inputSchema().fingerprint()
            )
            .bind(
                "expectedOutputSchemaId",
                manifest.expectedOutputSchema().schemaId()
            )
            .bind(
                "expectedOutputSchemaVersion",
                manifest.expectedOutputSchema().version()
            )
            .bind(
                "expectedOutputSchemaFingerprint",
                manifest.expectedOutputSchema().fingerprint()
            )
            .bind("oracleSchemaId", manifest.oracleSchema().schemaId())
            .bind("oracleSchemaVersion", manifest.oracleSchema().version())
            .bind(
                "oracleSchemaFingerprint",
                manifest.oracleSchema().fingerprint()
            )
            .bind("metricSetId", manifest.metricSet().schemaId())
            .bind("metricSetVersion", manifest.metricSet().version())
            .bind("metricSetFingerprint", manifest.metricSet().fingerprint())
            .bind("reviewPolicyVersion", manifest.reviewPolicyVersion())
            .bind("coveragePolicyVersion", manifest.coveragePolicyVersion())
            .bind("itemCount", manifest.items().size())
            .bind("aggregateCounts", write(manifest.aggregateCounts()))
            .bind("coverageSummary", write(manifest.coverageSummary()))
            .bind("publishedBy", manifest.publishedBy())
            .bind("publishedAt", at(manifest.publishedAt()));
        if (heldOut != null) {
            statement = statement
                .bind("targetEvaluatorCode", heldOut.targetEvaluatorCode())
                .bind(
                    "anchorEvaluatorVersionId",
                    heldOut.anchorEvaluatorVersionId()
                )
                .bind(
                    "compatibilityMetadata",
                    write(heldOut.compatibilityMetadata())
                )
                .bind(
                    "pinnedReferenceCoordinates",
                    write(heldOut.pinnedReferenceCoordinates())
                );
        }
        return statement.fetch().rowsUpdated().map(rows -> rows == 1);
    }

    private Mono<Void> insertItems(ReadyManifest manifest) {
        return Flux.fromIterable(manifest.items())
            .concatMap(item -> insertItem(manifest, item))
            .then();
    }

    private Mono<Void> insertItem(
            ReadyManifest manifest,
            ManifestItem item
    ) {
        String targetPredicate = manifest.heldOutBinding() == null
            ? ""
            : """
                AND jsonb_typeof(version.oracle_payload
                    -> 'evaluatorExpectations') = 'array'
                AND jsonb_array_length(version.oracle_payload
                    -> 'evaluatorExpectations') = 1
                AND version.oracle_payload #>> '{evaluatorExpectations,0,evaluatorCode}'
                    = :targetEvaluatorCode
                AND version.labeled_by <> version.reviewed_by
                AND (
                    version.label_status <> 'ADJUDICATED'
                    OR (
                        version.adjudicated_by <> version.labeled_by
                        AND version.adjudicated_by <> version.reviewed_by
                    )
                )
                """;
        DatabaseClient.GenericExecuteSpec statement = database.sql("""
                INSERT INTO push_quality_dataset_ready_manifest_items(
                    manifest_id, ordinal, project_id, dataset_id, item_id,
                    item_version_id, item_revision, input_sha256, oracle_sha256,
                    final_label_status, coverage_slice_fingerprint
                )
                SELECT :manifestId, :ordinal, :projectId, :datasetId,
                       :itemId, :itemVersionId, :itemRevision,
                       :inputSha256, :oracleSha256, :finalLabelStatus,
                       :coverageSliceFingerprint
                  FROM push_quality_dataset_item_versions version
                 WHERE version.id = :itemVersionId
                   AND version.project_id = :projectId
                   AND version.dataset_id = :datasetId
                   AND version.item_id = :itemId
                   AND version.revision = :itemRevision
                   AND version.valid_from_revision <= :datasetRevision
                   AND (
                       version.valid_to_revision IS NULL
                       OR version.valid_to_revision > :datasetRevision
                   )
                   AND version.lifecycle = 'ACTIVE'
                   AND version.input_sha256 = :inputSha256
                   AND version.oracle_sha256 = :oracleSha256
                   AND version.label_status = :finalLabelStatus
                   AND (
                        version.label_status = 'REVIEWED'
                        AND version.review_state = 'APPROVED'
                        AND version.adjudication_state = 'NOT_REQUIRED'
                        AND version.labeled_by IS NOT NULL
                        AND version.reviewed_by IS NOT NULL
                        OR version.label_status = 'ADJUDICATED'
                        AND version.review_state = 'CONFLICT'
                        AND version.adjudication_state = 'RESOLVED'
                        AND version.labeled_by IS NOT NULL
                        AND version.reviewed_by IS NOT NULL
                        AND version.adjudicated_by IS NOT NULL
                   )
                %s
                """.formatted(targetPredicate))
            .bind("manifestId", manifest.manifestId())
            .bind("projectId", manifest.projectId())
            .bind("datasetId", manifest.datasetId())
            .bind("datasetRevision", manifest.revision())
            .bind("ordinal", item.ordinal())
            .bind("itemId", item.itemId())
            .bind("itemVersionId", item.itemVersionId())
            .bind("itemRevision", item.itemRevision())
            .bind("inputSha256", item.inputSha256())
            .bind("oracleSha256", item.oracleSha256())
            .bind("finalLabelStatus", item.finalLabelStatus())
            .bind(
                "coverageSliceFingerprint",
                item.coverageSliceFingerprint()
            );
        if (manifest.heldOutBinding() != null) {
            statement = statement.bind(
                "targetEvaluatorCode",
                manifest.heldOutBinding().targetEvaluatorCode()
            );
        }
        return statement.fetch().rowsUpdated()
            .flatMap(rows -> rows == 1
                ? Mono.<Void>empty()
                : Mono.error(new IllegalStateException(
                    "PUSH_DATASET_READY_MANIFEST_ITEM_INVALID"
                )));
    }

    private Mono<Void> advanceLatestReadyRevision(ReadyManifest manifest) {
        return database.sql("""
                UPDATE push_quality_datasets
                   SET latest_ready_revision = :revision,
                       updated_by = :publishedBy,
                       updated_at = :publishedAt
                 WHERE project_id = :projectId
                   AND id = :datasetId
                   AND current_revision = :revision
                   AND (
                       latest_ready_revision IS NULL
                       OR latest_ready_revision <= :revision
                   )
                """)
            .bind("revision", manifest.revision())
            .bind("publishedBy", manifest.publishedBy())
            .bind("publishedAt", at(manifest.publishedAt()))
            .bind("projectId", manifest.projectId())
            .bind("datasetId", manifest.datasetId())
            .fetch()
            .rowsUpdated()
            .flatMap(rows -> rows == 1
                ? Mono.<Void>empty()
                : Mono.error(new IllegalStateException(
                    "PUSH_DATASET_READY_MANIFEST_COORDINATES_INVALID"
                )));
    }

    private Mono<PublishedManifest> findExistingExact(ReadyManifest manifest) {
        return database.sql("""
                SELECT id, manifest_sha256
                  FROM push_quality_dataset_ready_manifests
                 WHERE project_id = :projectId
                   AND dataset_id = :datasetId
                   AND revision = :revision
                """)
            .bind("projectId", manifest.projectId())
            .bind("datasetId", manifest.datasetId())
            .bind("revision", manifest.revision())
            .map((row, metadata) -> new ExistingManifest(
                required(row.get("id", UUID.class), "id"),
                required(row.get("manifest_sha256", String.class), "manifest_sha256")
            ))
            .one()
            .flatMap(existing -> existing.manifestSha256().equals(
                manifest.manifestSha256()
            )
                ? Mono.just(new PublishedManifest(
                    manifest.withManifestId(existing.id()),
                    false
                ))
                : Mono.error(new IllegalStateException(
                    "PUSH_DATASET_READY_MANIFEST_CONFLICT"
                )))
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "PUSH_DATASET_READY_MANIFEST_COORDINATES_INVALID"
            )));
    }

    private String write(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException(
                "PUSH_DATASET_READY_MANIFEST_JSON_INVALID",
                error
            );
        }
    }

    private static OffsetDateTime at(Instant value) {
        return OffsetDateTime.ofInstant(value, ZoneOffset.UTC);
    }

    private static <T> T required(T value, String column) {
        if (value == null) {
            throw new IllegalStateException(
                "PUSH_DATASET_READY_MANIFEST_ROW_INVALID:" + column
            );
        }
        return value;
    }

    private record ExistingManifest(UUID id, String manifestSha256) {
    }
}
