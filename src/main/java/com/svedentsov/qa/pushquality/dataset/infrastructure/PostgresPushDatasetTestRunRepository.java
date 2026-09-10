package com.svedentsov.qa.pushquality.dataset.infrastructure;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushEvaluatorQualityCanonicalizer;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTemporalOracleProjection;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTestRunPort;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.*;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetTestRunContracts.*;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;

@Repository
public class PostgresPushDatasetTestRunRepository
    implements PushDatasetTestRunPort {

    private static final TypeReference<Map<String, com.svedentsov.qa.pushquality
        .dataset.domain.PushDatasetQualityContracts.Prediction>> PREDICTIONS =
        new TypeReference<>() { };
    private static final TypeReference<Map<String, com.svedentsov.qa.pushquality
        .dataset.domain.PushDatasetQualityContracts.QualityMetrics>> QUALITY =
        new TypeReference<>() { };
    private final DatabaseClient database;
    private final ObjectMapper mapper;
    private final TransactionalOperator transactions;
    private final PushEvaluatorQualityCanonicalizer canonicalizer;
    private final PushDatasetTemporalOracleProjection temporalOracleProjection;

    public PostgresPushDatasetTestRunRepository(
        DatabaseClient database,
        ObjectMapper mapper,
        ReactiveTransactionManager transactionManager
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
        this.canonicalizer = new PushEvaluatorQualityCanonicalizer(mapper);
        this.temporalOracleProjection = new PushDatasetTemporalOracleProjection(mapper);
        this.transactions = TransactionalOperator.create(
            Objects.requireNonNull(transactionManager, "transactionManager")
        );
    }

    @Override
    public Mono<GoldenWorkingTarget> findGoldenWorkingTarget(
        UUID projectId,
        UUID datasetId
    ) {
        return database.sql("""
                SELECT golden.program_id,
                       program.profile_publication_id,
                       golden.evaluator_code,
                       golden.anchor_evaluator_version_id,
                       golden.anchor_evaluator_version_number,
                       golden.aggregate_revision
                  FROM push_quality_golden_datasets golden
                  JOIN push_quality_golden_programs program
                    ON program.id = golden.program_id
                   AND program.project_id = golden.project_id
                  JOIN push_quality_datasets working
                    ON working.id = golden.id
                   AND working.project_id = golden.project_id
                   AND working.status = 'ACTIVE'
                   AND working.purpose = 'CALIBRATION'
                 WHERE golden.project_id = :projectId
                   AND golden.id = :datasetId
                   AND golden.status NOT IN ('CANCELLED', 'SUPERSEDED')
                   AND program.status <> 'CANCELLED'
                 ORDER BY program.updated_at DESC, program.id DESC
                """)
            .bind("projectId", projectId)
            .bind("datasetId", datasetId)
            .map((row, ignored) -> new GoldenWorkingTarget(
                required(row, "program_id", UUID.class),
                required(row, "profile_publication_id", UUID.class),
                required(row, "evaluator_code", String.class),
                required(row, "anchor_evaluator_version_id", UUID.class),
                required(row, "anchor_evaluator_version_number", Integer.class),
                required(row, "aggregate_revision", Long.class)
            ))
            .one();
    }

    @Override
    public Mono<DatasetRevision> createRevision(CreateRevisionCommand command) {
        Mono<DatasetRevision> work = lockDataset(command.projectId(), command.datasetId()).then(database.sql("""
                INSERT INTO push_quality_dataset_revisions (
                    id, project_id, dataset_id, revision_number,
                    dataset_revision, purpose, item_count, content_sha256,
                    created_by, created_at
                )
                SELECT :id, d.project_id, d.id,
                       COALESCE((SELECT max(r.revision_number) + 1
                                   FROM push_quality_dataset_revisions r
                                  WHERE r.dataset_id = d.id), 1),
                       d.revision, d.purpose, count(i.id)::integer,
                       :contentSha256, :actor, :now
                  FROM push_quality_datasets d
                  JOIN push_quality_dataset_items i
                    ON i.dataset_id = d.id AND i.project_id = d.project_id
                   AND i.lifecycle = 'ACTIVE'
                   AND i.label_status IN ('LABELED', 'REVIEWED', 'ADJUDICATED')
                 WHERE d.project_id = :projectId AND d.id = :datasetId
                   AND d.status = 'ACTIVE' AND d.revision = :datasetRevision
              GROUP BY d.id
                HAVING count(i.id) > 0
                ON CONFLICT (dataset_id, content_sha256) DO NOTHING
                RETURNING *
                """)
            .bind("id", command.id())
            .bind("contentSha256", command.contentSha256())
            .bind("actor", command.actor())
            .bind("now", timestamp(command.now()))
            .bind("projectId", command.projectId())
            .bind("datasetId", command.datasetId())
            .bind("datasetRevision", command.expectedDatasetRevision())
            .map((row, ignored) -> revision(row))
            .one()
            .flatMap(created -> insertRevisionItems(created)
                .thenReturn(created))
            .switchIfEmpty(findRevisionByContent(
                command.projectId(), command.datasetId(),
                command.expectedDatasetRevision(), command.contentSha256()
            )));
        return work.as(transactions::transactional);
    }

    @Override
    public Mono<DatasetRevision> createReadyManifestRevision(
        CreateReadyManifestRevisionCommand command
    ) {
        Mono<DatasetRevision> work = lockDataset(
                command.projectId(), command.datasetId()
            )
            .then(lockCurrentReadyDataset(command))
            .then(insertReadyManifestRevision(command)
                .flatMap(revision -> insertReadyManifestRevisionItems(revision)
                    .thenReturn(revision))
                .switchIfEmpty(findReadyManifestRevision(command)))
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "PUSH_DATASET_READY_MANIFEST_NOT_READY"
            )));
        return work.as(transactions::transactional);
    }

    private Mono<Void> lockCurrentReadyDataset(
        CreateReadyManifestRevisionCommand command
    ) {
        return database.sql("""
                SELECT id, status, current_revision,
                       latest_ready_revision
                  FROM push_quality_datasets
                 WHERE project_id = :projectId
                   AND id = :datasetId
                 FOR UPDATE
                """)
            .bind("projectId", command.projectId())
            .bind("datasetId", command.datasetId())
            .map((row, ignored) -> new LockedDataset(
                required(row, "status", String.class),
                row.get("current_revision", Long.class),
                row.get("latest_ready_revision", Long.class)
            ))
            .one()
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "PUSH_DATASET_NOT_FOUND"
            )))
            .flatMap(dataset -> {
                if (!"ACTIVE".equals(dataset.status())) {
                    return Mono.error(new IllegalStateException(
                        "PUSH_DATASET_NOT_FOUND"
                    ));
                }
                if (!Objects.equals(dataset.currentRevision(),
                    command.expectedDatasetRevision())) {
                    return Mono.error(new IllegalStateException(
                        "PUSH_DATASET_REVISION_CONFLICT"
                    ));
                }
                if (!Objects.equals(
                    dataset.latestReadyRevision(),
                    command.expectedDatasetRevision()
                )) {
                    return Mono.error(new IllegalStateException(
                        "PUSH_DATASET_READY_MANIFEST_NOT_READY"
                    ));
                }
                return Mono.empty();
            })
            .then();
    }

    private record LockedDataset(
        String status,
        Long currentRevision,
        Long latestReadyRevision
    ) {
    }

    private Mono<DatasetRevision> insertReadyManifestRevision(
        CreateReadyManifestRevisionCommand command
    ) {
        return database.sql("""
                WITH source_items AS MATERIALIZED (
                    SELECT manifest.id AS manifest_id,
                           manifest.project_id,
                           manifest.dataset_id,
                           manifest.revision AS dataset_revision,
                           manifest.purpose,
                           manifest.manifest_sha256,
                           manifest.item_count AS manifest_item_count,
                           manifest_item.ordinal,
                           manifest_item.item_id,
                           version.id AS source_item_version_id,
                           version.revision AS item_revision,
                           identity.item_name,
                           version.input_payload AS source_input_snapshot,
                           version.oracle_payload AS source_oracle_snapshot,
                           version.input_sha256 AS source_input_sha256,
                           version.oracle_sha256 AS source_oracle_sha256,
                           version.label_status
                      FROM push_quality_dataset_ready_manifests manifest
                      JOIN push_quality_dataset_ready_manifest_items manifest_item
                        ON manifest_item.manifest_id = manifest.id
                       AND manifest_item.project_id = manifest.project_id
                       AND manifest_item.dataset_id = manifest.dataset_id
                      JOIN push_quality_dataset_item_versions version
                        ON version.id = manifest_item.item_version_id
                       AND version.project_id = manifest_item.project_id
                       AND version.dataset_id = manifest_item.dataset_id
                       AND version.item_id = manifest_item.item_id
                       AND version.revision = manifest_item.item_revision
                       AND version.valid_from_revision <= manifest.revision
                       AND (version.valid_to_revision IS NULL
                            OR version.valid_to_revision > manifest.revision)
                       AND version.lifecycle = 'ACTIVE'
                       AND version.label_status IN (
                            'LABELED', 'REVIEWED', 'ADJUDICATED'
                       )
                      JOIN push_quality_dataset_items identity
                        ON identity.id = version.item_id
                       AND identity.project_id = version.project_id
                       AND identity.dataset_id = version.dataset_id
                       AND identity.lifecycle = 'ACTIVE'
                      JOIN push_quality_dataset_versions descriptor
                        ON descriptor.id = manifest.dataset_version_id
                       AND descriptor.project_id = manifest.project_id
                       AND descriptor.dataset_id = manifest.dataset_id
                       AND descriptor.valid_from_revision <= manifest.revision
                       AND (descriptor.valid_to_revision IS NULL
                            OR descriptor.valid_to_revision > manifest.revision)
                       AND descriptor.purpose = manifest.purpose
                     WHERE manifest.project_id = :projectId
                       AND manifest.dataset_id = :datasetId
                       AND manifest.revision = :datasetRevision
                       AND manifest.item_count > 0
                ), snapshot AS MATERIALIZED (
                    SELECT source.manifest_id,
                           source.project_id,
                           source.dataset_id,
                           source.dataset_revision,
                           source.purpose,
                           source.manifest_sha256,
                           source.manifest_item_count,
                           count(*)::integer AS selected_item_count,
                           jsonb_agg(
                               jsonb_build_object(
                                   'ordinal', source.ordinal,
                                   'itemId', source.item_id,
                                   'sourceItemVersionId',
                                       source.source_item_version_id,
                                   'itemRevision', source.item_revision,
                                   'itemName', source.item_name,
                                   'inputSnapshot',
                                       push_quality_temporal_input_projection_v920(
                                           source.source_input_snapshot
                                       ),
                                   'oracleSnapshot',
                                       push_quality_temporal_oracle_projection_v920(
                                           source.source_oracle_snapshot
                                       ),
                                   'sourceInputSnapshot',
                                       source.source_input_snapshot,
                                   'sourceOracleSnapshot',
                                       source.source_oracle_snapshot,
                                   'sourceInputSha256',
                                       source.source_input_sha256,
                                   'sourceOracleSha256',
                                       source.source_oracle_sha256,
                                   'labelStatus', source.label_status
                               ) ORDER BY source.ordinal
                           ) AS snapshot_items
                      FROM source_items source
                  GROUP BY source.manifest_id, source.project_id,
                           source.dataset_id, source.dataset_revision,
                           source.purpose, source.manifest_sha256,
                           source.manifest_item_count
                    HAVING count(*) = source.manifest_item_count
                ), digest AS MATERIALIZED (
                    SELECT snapshot.*,
                           push_quality_temporal_revision_digest_v920(
                               snapshot.project_id,
                               snapshot.dataset_id,
                               snapshot.dataset_revision,
                               snapshot.purpose,
                               snapshot.manifest_id,
                               snapshot.manifest_sha256,
                               snapshot.snapshot_items
                           ) AS content_sha256
                      FROM snapshot
                )
                INSERT INTO push_quality_dataset_revisions (
                    id, project_id, dataset_id, revision_number,
                    dataset_revision, purpose, item_count, content_sha256,
                    source_ready_manifest_id,
                    source_ready_manifest_sha256, created_by, created_at
                )
                SELECT :id, source.project_id, source.dataset_id,
                       COALESCE((
                           SELECT max(existing.revision_number) + 1
                             FROM push_quality_dataset_revisions existing
                            WHERE existing.dataset_id = source.dataset_id
                       ), 1),
                       source.dataset_revision, source.purpose,
                       source.selected_item_count, source.content_sha256,
                       source.manifest_id, source.manifest_sha256,
                       :actor, :now
                  FROM digest source
                  JOIN push_quality_datasets dataset
                    ON dataset.id = source.dataset_id
                   AND dataset.project_id = source.project_id
                   AND dataset.status = 'ACTIVE'
                   AND dataset.current_revision = source.dataset_revision
                   AND dataset.latest_ready_revision = source.dataset_revision
                 WHERE source.project_id = :projectId
                   AND source.dataset_id = :datasetId
                   AND source.dataset_revision = :datasetRevision
                ON CONFLICT (dataset_id, source_ready_manifest_id)
                    WHERE source_ready_manifest_id IS NOT NULL
                DO NOTHING
                RETURNING *
                """)
            .bind("id", command.id())
            .bind("projectId", command.projectId())
            .bind("datasetId", command.datasetId())
            .bind("datasetRevision", command.expectedDatasetRevision())
            .bind("actor", command.actor())
            .bind("now", timestamp(command.now()))
            .map((row, ignored) -> revision(row))
            .one();
    }

    private Mono<Void> insertReadyManifestRevisionItems(
        DatasetRevision revision
    ) {
        return database.sql("""
                INSERT INTO push_quality_dataset_revision_items (
                    revision_id, item_id, project_id, dataset_id,
                    ordinal, item_revision, item_name,
                    input_snapshot, oracle_snapshot, label_status,
                    source_item_version_id, source_input_snapshot,
                    source_oracle_snapshot, source_input_sha256,
                    source_oracle_sha256
                )
                SELECT :revisionId, manifest_item.item_id,
                       manifest_item.project_id, manifest_item.dataset_id,
                       manifest_item.ordinal, version.revision,
                       identity.item_name,
                       push_quality_temporal_input_projection_v920(
                           version.input_payload
                       ),
                       push_quality_temporal_oracle_projection_v920(
                           version.oracle_payload
                       ),
                       version.label_status, version.id,
                       version.input_payload, version.oracle_payload,
                       version.input_sha256, version.oracle_sha256
                  FROM push_quality_dataset_ready_manifest_items manifest_item
                  JOIN push_quality_dataset_ready_manifests manifest
                    ON manifest.id = manifest_item.manifest_id
                   AND manifest.project_id = manifest_item.project_id
                   AND manifest.dataset_id = manifest_item.dataset_id
                  JOIN push_quality_dataset_item_versions version
                    ON version.id = manifest_item.item_version_id
                   AND version.project_id = manifest_item.project_id
                   AND version.dataset_id = manifest_item.dataset_id
                   AND version.item_id = manifest_item.item_id
                   AND version.revision = manifest_item.item_revision
                  JOIN push_quality_dataset_items identity
                    ON identity.id = version.item_id
                   AND identity.project_id = version.project_id
                   AND identity.dataset_id = version.dataset_id
                 WHERE manifest.id = :manifestId
                   AND manifest.project_id = :projectId
                   AND manifest.dataset_id = :datasetId
                   AND manifest.revision = :datasetRevision
                ORDER BY manifest_item.ordinal
                """)
            .bind("revisionId", revision.id())
            .bind("manifestId", revision.sourceReadyManifestId())
            .bind("projectId", revision.projectId())
            .bind("datasetId", revision.datasetId())
            .bind("datasetRevision", revision.datasetRevision())
            .fetch().rowsUpdated()
            .filter(count -> count == revision.itemCount())
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "PUSH_DATASET_READY_MANIFEST_ITEM_SOURCE_CONFLICT"
            )))
            .then();
    }

    private Mono<DatasetRevision> findReadyManifestRevision(
        CreateReadyManifestRevisionCommand command
    ) {
        return database.sql("""
                SELECT evidence.*, revision.source_ready_manifest_id,
                       revision.source_ready_manifest_sha256
                  FROM push_evaluator_quality_dataset_revision_evidence evidence
                  JOIN push_quality_dataset_revisions revision
                    ON revision.id = evidence.id
                   AND revision.project_id = evidence.project_id
                   AND revision.dataset_id = evidence.dataset_id
                  JOIN push_quality_dataset_ready_manifests manifest
                    ON manifest.id = revision.source_ready_manifest_id
                   AND manifest.project_id = revision.project_id
                   AND manifest.dataset_id = revision.dataset_id
                   AND manifest.revision = revision.dataset_revision
                  CROSS JOIN LATERAL (
                       SELECT count(*)::integer AS item_count,
                              COALESCE(
                                  jsonb_agg(
                                      jsonb_build_object(
                                          'ordinal', item.ordinal,
                                          'itemId', item.item_id,
                                          'sourceItemVersionId',
                                              item.source_item_version_id,
                                          'itemRevision', item.item_revision,
                                          'itemName', item.item_name,
                                          'inputSnapshot',
                                              item.input_snapshot,
                                          'oracleSnapshot',
                                              item.oracle_snapshot,
                                          'sourceInputSnapshot',
                                              item.source_input_snapshot,
                                          'sourceOracleSnapshot',
                                              item.source_oracle_snapshot,
                                          'sourceInputSha256',
                                              item.source_input_sha256,
                                          'sourceOracleSha256',
                                              item.source_oracle_sha256,
                                          'labelStatus', item.label_status
                                      ) ORDER BY item.ordinal
                                  ),
                                  '[]'::jsonb
                              ) AS snapshot_items
                         FROM push_quality_dataset_revision_items item
                        WHERE item.revision_id = revision.id
                          AND item.project_id = revision.project_id
                          AND item.dataset_id = revision.dataset_id
                  ) snapshot
                 WHERE revision.project_id = :projectId
                   AND revision.dataset_id = :datasetId
                   AND revision.dataset_revision = :datasetRevision
                   AND manifest.revision = :datasetRevision
                   AND revision.source_ready_manifest_sha256 =
                       manifest.manifest_sha256
                   AND revision.item_count = manifest.item_count
                   AND snapshot.item_count = revision.item_count
                   AND revision.content_sha256 =
                       push_quality_temporal_revision_digest_v920(
                           revision.project_id,
                           revision.dataset_id,
                           revision.dataset_revision,
                           revision.purpose,
                           revision.source_ready_manifest_id,
                           revision.source_ready_manifest_sha256,
                           snapshot.snapshot_items
                       )
                """)
            .bind("projectId", command.projectId())
            .bind("datasetId", command.datasetId())
            .bind("datasetRevision", command.expectedDatasetRevision())
            .map((row, ignored) -> revision(row))
            .one();
    }

    @Override
    public Mono<DatasetRevision> attestContamination(
        ContaminationAttestationCommand command
    ) {
        DatabaseClient.GenericExecuteSpec statement = database.sql("""
                WITH inserted AS (
                    INSERT INTO push_evaluator_quality_revision_contamination_events (
                        id, project_id, revision_id, target_status,
                        reason_code, rationale, actor_id, request_hash,
                        idempotency_key_hash, occurred_at
                    )
                    SELECT :id, revision.project_id, revision.id,
                           :targetStatus, :reasonCode, :rationale, :actor,
                           :requestHash, :idempotencyKeyHash, :now
                      FROM push_quality_dataset_revisions revision
                     WHERE revision.project_id = :projectId
                       AND revision.dataset_id = :datasetId
                       AND revision.id = :revisionId
                    ON CONFLICT (project_id, actor_id, idempotency_key_hash)
                    DO NOTHING
                    RETURNING revision_id, request_hash
                )
                SELECT revision_id, request_hash FROM inserted
                UNION ALL
                SELECT existing.revision_id, existing.request_hash
                  FROM push_evaluator_quality_revision_contamination_events existing
                 WHERE existing.project_id = :projectId
                   AND existing.actor_id = :actor
                   AND existing.idempotency_key_hash = :idempotencyKeyHash
                   AND NOT EXISTS (SELECT 1 FROM inserted)
                LIMIT 1
                """)
            .bind("id", command.id())
            .bind("targetStatus", command.targetStatus().name())
            .bind("rationale", command.rationale())
            .bind("actor", command.actor())
            .bind("requestHash", command.requestHash())
            .bind("idempotencyKeyHash", command.idempotencyKeyHash())
            .bind("now", timestamp(command.now()))
            .bind("projectId", command.projectId())
            .bind("datasetId", command.datasetId())
            .bind("revisionId", command.revisionId());
        statement = nullable(
            statement, "reasonCode", command.reasonCode(), String.class
        );
        Mono<DatasetRevision> work = statement
            .map((row, ignored) -> new ContaminationReceipt(
                required(row, "revision_id", UUID.class),
                required(row, "request_hash", String.class)
            ))
            .one()
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "PUSH_DATASET_REVISION_NOT_FOUND"
            )))
            .flatMap(receipt -> {
                if (!receipt.requestHash().equals(command.requestHash())
                    || !receipt.revisionId().equals(command.revisionId())) {
                    return Mono.error(new IllegalStateException(
                        "PUSH_DATASET_CONTAMINATION_IDEMPOTENCY_CONFLICT"
                    ));
                }
                return findRevision(
                    command.projectId(), command.datasetId(), command.revisionId()
                );
            });
        return work.as(transactions::transactional);
    }

    @Override
    public Mono<Boolean> hasIndependentControlIsolation(UUID projectId, UUID datasetId,
        UUID revisionId, String contentHash, UUID profilePublicationId,
        String evaluatorCode, UUID evaluatorVersionId,
        int evaluatorVersionNumber, String bindingSha256) {
        return database.sql("""
                SELECT EXISTS (
                    SELECT 1 FROM push_quality_golden_control_isolation_receipts proof
                    JOIN push_quality_golden_datasets golden
                      ON golden.id = proof.golden_dataset_id AND golden.project_id = proof.project_id
                    JOIN push_quality_golden_programs program
                      ON program.id = golden.program_id AND program.project_id = golden.project_id
                     AND program.profile_publication_id = :publicationId
                    JOIN push_quality_golden_evaluator_plans plan
                      ON plan.id = golden.evaluator_plan_id AND plan.project_id = golden.project_id
                     AND plan.program_id = golden.program_id AND plan.evaluator_code = proof.evaluator_code
                     AND plan.evaluator_version_id = proof.anchor_evaluator_version_id
                     AND plan.profile_binding_snapshot = proof.binding_canonical_json::JSONB
                    WHERE proof.project_id = :projectId AND proof.control_dataset_id = :datasetId
                      AND proof.control_revision_id = :revisionId AND proof.control_content_hash = :contentHash
                      AND proof.evaluator_code = :evaluatorCode AND proof.anchor_evaluator_version_id = :versionId
                    UNION ALL
                    SELECT 1
                      FROM push_quality_golden_working_control_isolation_receipts proof
                      JOIN push_quality_golden_working_successors successor
                        ON successor.id = proof.successor_id
                       AND successor.project_id = proof.project_id
                       AND successor.golden_dataset_id = proof.golden_dataset_id
                       AND successor.evaluator_code = proof.evaluator_code
                       AND successor.evaluator_version_id = proof.evaluator_version_id
                       AND successor.profile_publication_id = proof.profile_publication_id
                      JOIN push_quality_golden_working_revision_gates gate
                        ON gate.id = successor.readiness_gate_id
                       AND gate.state = 'READINESS_PASSED'
                     WHERE proof.project_id = :projectId
                       AND proof.control_dataset_id = :datasetId
                       AND proof.control_revision_id = :revisionId
                       AND proof.control_content_sha256 = :contentHash
                       AND proof.profile_publication_id = :publicationId
                       AND proof.evaluator_code = :evaluatorCode
                       AND proof.evaluator_version_id = :versionId
                    UNION ALL
                    SELECT 1
                      FROM push_quality_dataset_control_isolation_receipts_v919 proof
                      JOIN push_quality_dataset_revisions revision
                        ON revision.id = proof.revision_id
                       AND revision.project_id = proof.project_id
                       AND revision.dataset_id = proof.dataset_id
                      JOIN push_evaluator_quality_dataset_revision_evidence evidence
                        ON evidence.id = revision.id
                       AND evidence.project_id = revision.project_id
                       AND evidence.dataset_id = revision.dataset_id
                      JOIN push_quality_dataset_ready_manifests manifest
                        ON manifest.id = revision.source_ready_manifest_id
                       AND manifest.project_id = revision.project_id
                       AND manifest.dataset_id = revision.dataset_id
                       AND manifest.revision = revision.dataset_revision
                      JOIN push_evaluator_profile_publications publication
                        ON publication.id = proof.profile_publication_id
                       AND publication.project_id = proof.project_id
                      JOIN LATERAL jsonb_array_elements(
                           publication.evaluator_bindings_json
                       ) AS selected_binding(value)
                        ON selected_binding.value ->> 'evaluatorCode' =
                               proof.evaluator_code
                       AND selected_binding.value ->> 'evaluatorVersionId' =
                               proof.evaluator_version_id::TEXT
                       AND (selected_binding.value ->> 'evaluatorVersion')::INTEGER =
                               proof.evaluator_version_number
                       AND (
                           SELECT count(*)
                             FROM jsonb_array_elements(
                                 publication.evaluator_bindings_json
                             ) AS candidate(value)
                            WHERE candidate.value ->> 'evaluatorCode' =
                                      proof.evaluator_code
                              AND candidate.value ->> 'evaluatorVersionId' =
                                      proof.evaluator_version_id::TEXT
                       ) = 1
                     WHERE proof.project_id = :projectId
                       AND proof.dataset_id = :datasetId
                       AND proof.revision_id = :revisionId
                       AND proof.content_sha256 = :contentHash
                       AND revision.content_sha256 = proof.content_sha256
                       AND revision.source_ready_manifest_id =
                           proof.source_ready_manifest_id
                       AND revision.source_ready_manifest_sha256 =
                           proof.source_ready_manifest_sha256
                       AND manifest.manifest_sha256 =
                           proof.source_ready_manifest_sha256
                       AND evidence.contamination_status = 'CLEAN'
                       AND revision.purpose = 'HELD_OUT'
                       AND revision.item_count >= 120
                       AND proof.profile_publication_id = :publicationId
                       AND proof.evaluator_code = :evaluatorCode
                       AND proof.evaluator_version_id = :versionId
                       AND proof.evaluator_version_number = :versionNumber
                       AND selected_binding.value =
                           proof.binding_canonical_json::JSONB
                       AND proof.binding_sha256 = :bindingSha256
                       AND proof.status = 'CLEAN'
                ) AS found
                """).bind("projectId", projectId).bind("datasetId", datasetId).bind("revisionId", revisionId)
            .bind("contentHash", contentHash).bind("publicationId", profilePublicationId)
            .bind("evaluatorCode", evaluatorCode).bind("versionId", evaluatorVersionId)
            .bind("versionNumber", evaluatorVersionNumber)
            .bind("bindingSha256", bindingSha256)
            .map((row, metadata) -> Boolean.TRUE.equals(row.get("found", Boolean.class))).one();
    }

    private record ContaminationReceipt(UUID revisionId, String requestHash) {
    }

    private Mono<Void> insertRevisionItems(DatasetRevision revision) {
        return database.sql("""
                INSERT INTO push_quality_dataset_revision_items (
                    revision_id, item_id, project_id, dataset_id,
                    ordinal, item_revision, item_name,
                    input_snapshot, oracle_snapshot, label_status
                )
                SELECT :revisionId, i.id, :projectId, :datasetId,
                       row_number() OVER (ORDER BY i.created_at, i.id)::integer,
                       i.revision, i.item_name,
                       jsonb_build_object(
                           'title', i.push_title, 'body', i.push_body,
                           'id', i.user_id,
                           'insightTitle', i.insight_title,
                           'insightDescription', i.insight_description,
                           'subjectGroupKey', i.subject_group_key,
                           'locale', i.locale, 'platform', i.platform,
                           'campaignType', i.campaign_type,
                           'campaignContext', i.campaign_context
                       ),
                       jsonb_build_object(
                           'overallVerdict', i.overall_verdict,
                           'evaluatorExpectations', i.evaluator_expectations
                       ),
                       i.label_status
                  FROM push_quality_dataset_items i
                 WHERE i.project_id = :projectId AND i.dataset_id = :datasetId
                   AND i.lifecycle = 'ACTIVE'
                   AND i.label_status IN ('LABELED', 'REVIEWED', 'ADJUDICATED')
                 ORDER BY i.created_at, i.id
                """)
            .bind("revisionId", revision.id())
            .bind("projectId", revision.projectId())
            .bind("datasetId", revision.datasetId())
            .fetch().rowsUpdated()
            .filter(count -> count == revision.itemCount())
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "PUSH_DATASET_REVISION_SNAPSHOT_CONFLICT"
            )))
            .then();
    }

    private Mono<DatasetRevision> findRevisionByContent(
        UUID projectId, UUID datasetId, long expectedDatasetRevision, String digest
    ) {
        return database.sql("""
                SELECT evidence.*, revision.source_ready_manifest_id,
                       revision.source_ready_manifest_sha256
                  FROM push_evaluator_quality_dataset_revision_evidence evidence
                  JOIN push_quality_dataset_revisions revision
                    ON revision.id = evidence.id
                   AND revision.project_id = evidence.project_id
                   AND revision.dataset_id = evidence.dataset_id
                  JOIN push_quality_datasets dataset
                    ON dataset.project_id = evidence.project_id
                   AND dataset.id = evidence.dataset_id
                   AND dataset.status = 'ACTIVE'
                   AND dataset.revision = :datasetRevision
                 WHERE evidence.project_id = :projectId
                   AND evidence.dataset_id = :datasetId
                   AND evidence.content_sha256 = :digest
                """)
            .bind("projectId", projectId).bind("datasetId", datasetId)
            .bind("datasetRevision", expectedDatasetRevision)
            .bind("digest", digest)
            .map((row, ignored) -> revision(row)).one();
    }

    private Mono<Void> lockDataset(UUID projectId, UUID datasetId) {
        return database.sql("""
                SELECT pg_advisory_xact_lock(hashtextextended(:scope, 0))
                """)
            .bind("scope", projectId + ":" + datasetId)
            .then();
    }

    @Override
    public Flux<DatasetRevision> listRevisions(UUID projectId, UUID datasetId) {
        return database.sql("""
                SELECT evidence.*, revision.source_ready_manifest_id,
                       revision.source_ready_manifest_sha256
                  FROM push_evaluator_quality_dataset_revision_evidence evidence
                  JOIN push_quality_dataset_revisions revision
                    ON revision.id = evidence.id
                   AND revision.project_id = evidence.project_id
                   AND revision.dataset_id = evidence.dataset_id
                 WHERE evidence.project_id = :projectId
                   AND evidence.dataset_id = :datasetId
                 ORDER BY evidence.revision_number DESC
                """)
            .bind("projectId", projectId).bind("datasetId", datasetId)
            .map((row, ignored) -> revision(row)).all();
    }

    @Override
    public Mono<DatasetRevision> findRevision(
        UUID projectId, UUID datasetId, UUID revisionId
    ) {
        return database.sql("""
                SELECT evidence.*, revision.source_ready_manifest_id,
                       revision.source_ready_manifest_sha256
                  FROM push_evaluator_quality_dataset_revision_evidence evidence
                  JOIN push_quality_dataset_revisions revision
                    ON revision.id = evidence.id
                   AND revision.project_id = evidence.project_id
                   AND revision.dataset_id = evidence.dataset_id
                 WHERE evidence.project_id = :projectId
                   AND evidence.dataset_id = :datasetId
                   AND evidence.id = :revisionId
                """)
            .bind("projectId", projectId).bind("datasetId", datasetId)
            .bind("revisionId", revisionId)
            .map((row, ignored) -> revision(row)).one();
    }

    @Override
    public Flux<RevisionItemSnapshot> loadRevisionItems(UUID revisionId) {
        return database.sql("""
                SELECT item_id, ordinal, item_revision, item_name,
                       input_snapshot::text AS input_json,
                       oracle_snapshot::text AS oracle_json, label_status,
                       source_item_version_id,
                       source_input_snapshot::text AS source_input_json,
                       source_oracle_snapshot::text AS source_oracle_json,
                       source_input_sha256, source_oracle_sha256
                  FROM push_quality_dataset_revision_items
                 WHERE revision_id = :revisionId ORDER BY ordinal
                """)
            .bind("revisionId", revisionId)
            .map((row, ignored) -> revisionItem(row)).all();
    }

    @Override
    public Mono<TestRun> createRun(CreateRunCommand command) {
        DatabaseClient.GenericExecuteSpec insert = database.sql("""
                INSERT INTO push_quality_dataset_test_runs (
                    id, project_id, dataset_id, dataset_revision_id, suite_id,
                    parent_run_id, profile_publication_id, profile_id,
                    profile_version, execution_plan_digest, run_plan, purpose,
                    status, revision, attempt, item_count, request_fingerprint,
                    idempotency_key_hash, created_by, created_at, updated_at
                )
                SELECT :id, r.project_id, r.dataset_id, r.id, :suiteId,
                       :parentRunId, :publicationId, :profileId,
                       :profileVersion, :planDigest, :runPlan, r.purpose,
                       'PREPARING', 1, :attempt, r.item_count,
                       :requestFingerprint, :idempotencyKeyHash,
                       :actor, :now, :now
                  FROM push_quality_dataset_revisions r
                 WHERE r.id = :revisionId AND r.project_id = :projectId
                   AND r.dataset_id = :datasetId
                ON CONFLICT (project_id, created_by, idempotency_key_hash)
                DO NOTHING
                RETURNING *
                """)
            .bind("id", command.id())
            .bind("publicationId", command.profilePublicationId())
            .bind("profileId", command.profileId())
            .bind("profileVersion", command.profileVersion())
            .bind("planDigest", command.executionPlanDigest())
            .bind("runPlan", json(command.runPlan()))
            .bind("attempt", command.attempt())
            .bind("requestFingerprint", command.requestFingerprint())
            .bind("idempotencyKeyHash", command.idempotencyKeyHash())
            .bind("actor", command.actor())
            .bind("now", timestamp(command.now()))
            .bind("revisionId", command.datasetRevisionId())
            .bind("projectId", command.projectId())
            .bind("datasetId", command.datasetId());
        insert = nullable(insert, "suiteId", command.suiteId(), UUID.class);
        insert = nullable(
            insert, "parentRunId", command.parentRunId(), UUID.class
        );
        Mono<TestRun> work = insert
            .map((row, ignored) -> run(row)).one()
            .flatMap(created -> cloneRunItems(created).thenReturn(created))
            .switchIfEmpty(findRunByIdempotency(command)
                .flatMap(existing -> existing.executionPlanDigest().equals(
                    command.executionPlanDigest()
                ) ? Mono.just(existing) : Mono.error(new IllegalStateException(
                    "PUSH_DATASET_TEST_RUN_IDEMPOTENCY_CONFLICT"
                )))
                .switchIfEmpty(Mono.error(new IllegalStateException(
                    "PUSH_DATASET_TEST_RUN_IDEMPOTENCY_CONFLICT"
                ))));
        return work.as(transactions::transactional);
    }

    @Override
    public Mono<Void> createExactBinding(ExactEvaluatorBinding binding) {
        Mono<Void> work = database.sql("""
                INSERT INTO push_quality_dataset_test_run_bindings (
                    run_id, project_id, dataset_id, dataset_revision_id,
                    evaluator_code, evaluator_version_id,
                    evaluator_version_number, artifact_digest,
                    output_schema_digest, binding_fingerprint, created_at
                ) VALUES (
                    :runId, :projectId, :datasetId, :datasetRevisionId,
                    :evaluatorCode, :evaluatorVersionId,
                    :evaluatorVersionNumber, :artifactDigest,
                    :outputSchemaDigest, :bindingFingerprint, :createdAt
                )
                ON CONFLICT (run_id, evaluator_code) DO NOTHING
                """)
            .bind("runId", binding.runId())
            .bind("projectId", binding.projectId())
            .bind("datasetId", binding.datasetId())
            .bind("datasetRevisionId", binding.datasetRevisionId())
            .bind("evaluatorCode", binding.evaluatorCode())
            .bind("evaluatorVersionId", binding.evaluatorVersionId())
            .bind("evaluatorVersionNumber", binding.evaluatorVersionNumber())
            .bind("artifactDigest", binding.artifactDigest())
            .bind("outputSchemaDigest", binding.outputSchemaDigest())
            .bind("bindingFingerprint", binding.bindingFingerprint())
            .bind("createdAt", timestamp(binding.createdAt()))
            .fetch().rowsUpdated()
            .then(findExactBinding(binding.projectId(), binding.runId())
                .filter(existing -> sameExactBinding(binding, existing))
                .switchIfEmpty(Mono.error(new IllegalStateException(
                    "PUSH_DATASET_EXACT_BINDING_IDEMPOTENCY_CONFLICT"
                )))
                .then());
        return work.as(transactions::transactional);
    }

    @Override
    public Mono<ExactEvaluatorBinding> findExactBinding(
        UUID projectId,
        UUID runId
    ) {
        return database.sql("""
                SELECT *
                  FROM push_quality_dataset_test_run_bindings
                 WHERE project_id = :projectId AND run_id = :runId
                 ORDER BY evaluator_code
                """)
            .bind("projectId", projectId)
            .bind("runId", runId)
            .map((row, ignored) -> new ExactEvaluatorBinding(
                required(row, "run_id", UUID.class),
                required(row, "project_id", UUID.class),
                required(row, "dataset_id", UUID.class),
                required(row, "dataset_revision_id", UUID.class),
                required(row, "evaluator_code", String.class),
                required(row, "evaluator_version_id", UUID.class),
                required(row, "evaluator_version_number", Integer.class),
                required(row, "artifact_digest", String.class),
                required(row, "output_schema_digest", String.class),
                required(row, "binding_fingerprint", String.class),
                instant(row, "created_at")
            ))
            .one();
    }

    private static boolean sameExactBinding(
        ExactEvaluatorBinding expected,
        ExactEvaluatorBinding existing
    ) {
        return expected.runId().equals(existing.runId())
            && expected.projectId().equals(existing.projectId())
            && expected.datasetId().equals(existing.datasetId())
            && expected.datasetRevisionId().equals(existing.datasetRevisionId())
            && expected.evaluatorCode().equals(existing.evaluatorCode())
            && expected.evaluatorVersionId().equals(existing.evaluatorVersionId())
            && expected.evaluatorVersionNumber()
                == existing.evaluatorVersionNumber()
            && expected.artifactDigest().equals(existing.artifactDigest())
            && expected.outputSchemaDigest().equals(existing.outputSchemaDigest())
            && expected.bindingFingerprint().equals(existing.bindingFingerprint());
    }

    private Mono<Void> cloneRunItems(TestRun run) {
        return database.sql("""
                INSERT INTO push_quality_dataset_test_run_items (
                    run_id, revision_item_id, project_id, dataset_id,
                    dataset_revision_id, ordinal, item_snapshot, status
                )
                SELECT :runId, item.item_id, :projectId, :datasetId,
                       :revisionId, item.ordinal,
                       jsonb_build_object(
                           'itemId', item.item_id,
                           'name', item.item_name,
                           'input', item.input_snapshot,
                           'oracle', item.oracle_snapshot,
                           'labelStatus', item.label_status
                       ), 'QUEUED'
                  FROM push_quality_dataset_revision_items item
                 WHERE item.revision_id = :revisionId
                 ORDER BY item.ordinal
                """)
            .bind("runId", run.id())
            .bind("projectId", run.projectId())
            .bind("datasetId", run.datasetId())
            .bind("revisionId", run.datasetRevisionId())
            .fetch().rowsUpdated().filter(count -> count == run.itemCount())
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "PUSH_DATASET_TEST_RUN_SNAPSHOT_CONFLICT"
            ))).then();
    }

    @Override
    public Mono<TestRun> findRunByKey(UUID projectId, String actor, String keyHash) {
        return database.sql(runSelect() + " WHERE run.project_id=:project AND run.created_by=:actor AND run.idempotency_key_hash=:key")
            .bind("project", projectId).bind("actor", actor).bind("key", keyHash)
            .map((row, ignored) -> run(row)).one();
    }

    @Override
    public Mono<Provisioning> reserveProvisioning(UUID projectId, UUID runId, String sourceHash) {
        UUID operationalId = UUID.nameUUIDFromBytes(("dataset-operational-v1:" + runId)
            .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        String startKey = "dataset-provision-start-v1:" + runId;
        Mono<Provisioning> work = database.sql("""
            INSERT INTO push_quality_dataset_run_provisioning(run_id, project_id, operational_run_id, source_hash, start_key)
            SELECT id,project_id,:operational,:source,:startKey FROM push_quality_dataset_test_runs
            WHERE project_id=:project AND id=:run AND status='PREPARING'
                AND run_plan->>'provisioningVersion'='push-dataset-provisioning-v1'
            ON CONFLICT DO NOTHING
            """).bind("project", projectId).bind("run", runId).bind("operational", operationalId)
            .bind("source", sourceHash).bind("startKey", startKey).fetch().rowsUpdated()
            .then(findProvisioning(projectId, runId))
            .filter(state -> state.operationalRunId().equals(operationalId) && state.sourceHash().equals(sourceHash)
                && state.startKey().equals(startKey))
            .switchIfEmpty(Mono.error(new IllegalStateException("PUSH_DATASET_PROVISIONING_IDENTITY_CONFLICT")));
        return transactions.execute(ignored -> work).single();
    }

    @Override
    public Mono<Provisioning> findProvisioning(UUID projectId, UUID runId) {
        return database.sql("SELECT *,start_command::text AS start_json FROM push_quality_dataset_run_provisioning WHERE project_id=:project AND run_id=:run")
            .bind("project", projectId).bind("run", runId).map((row, ignored) -> provisioning(row)).one();
    }

    @Override
    public <T> Mono<T> withProvisioningFence(UUID projectId, UUID runId,
        java.util.function.Function<Provisioning, Mono<T>> operation) {
        // The UPDATE holds the ownership row through every nested repository call.
        // A process crash/cancellation releases that transaction's lock. Sequence
        // epochs never roll back; txid additionally forbids reusing a committed token.
        Mono<T> work = database.sql("""
            UPDATE push_quality_dataset_run_provisioning SET owner_epoch=nextval('push_quality_dataset_provisioning_epoch'),
                owner_transaction=txid_current(),updated_at=clock_timestamp()
            WHERE project_id=:project AND run_id=:run
            RETURNING *,start_command::text AS start_json
            """).bind("project", projectId).bind("run", runId)
            .map((row, ignored) -> provisioning(row)).one()
            .switchIfEmpty(Mono.error(new IllegalStateException("PUSH_DATASET_PROVISIONING_MISSING")))
            .flatMap(operation);
        return transactions.execute(ignored -> work).single();
    }

    @Override
    public Mono<Provisioning> advanceProvisioning(Provisioning owner, String nextPhase,
        com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.StartCommit start) {
        var statement = database.sql("""
            UPDATE push_quality_dataset_run_provisioning
            SET phase=:nextPhase,start_command=COALESCE(start_command,:start),updated_at=clock_timestamp()
            WHERE project_id=:project AND run_id=:run AND owner_epoch=:epoch AND phase=:phase AND owner_transaction=txid_current()
            RETURNING *,start_command::text AS start_json
            """).bind("project", owner.projectId()).bind("run", owner.runId())
            .bind("epoch", owner.ownerEpoch()).bind("phase", owner.phase()).bind("nextPhase", nextPhase);
        statement = start == null ? statement.bindNull("start", io.r2dbc.postgresql.codec.Json.class)
            : statement.bind("start", json(start));
        return statement.map((row, ignored) -> provisioning(row)).one()
            .switchIfEmpty(Mono.error(new IllegalStateException("PUSH_DATASET_PROVISIONING_FENCE_LOST")));
    }

    private Provisioning provisioning(io.r2dbc.spi.Row row) {
        String start = row.get("start_json", String.class);
        try {
            return new Provisioning(row.get("project_id",UUID.class),row.get("run_id",UUID.class),
                row.get("operational_run_id",UUID.class),row.get("source_hash",String.class),
                row.get("start_key",String.class),row.get("phase",String.class),row.get("owner_epoch",Long.class),
                start == null ? null : restoreStart(start));
        } catch (com.fasterxml.jackson.core.JsonProcessingException error) {
            throw new IllegalStateException("PUSH_DATASET_PROVISIONING_START_INVALID",error);
        }
    }

    private com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.StartCommit restoreStart(String json)
        throws com.fasterxml.jackson.core.JsonProcessingException {
        var start = mapper.readValue(json, com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.StartCommit.class);
        Map<String,Object> snapshot = new LinkedHashMap<>(start.inputSnapshot());
        if (snapshot.containsKey("profileRuntime")) snapshot.put("profileRuntime", mapper.convertValue(snapshot.get("profileRuntime"),
            com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.ProfileRuntimeSnapshot.class));
        if (snapshot.containsKey("inputSchema")) snapshot.put("inputSchema", mapper.convertValue(snapshot.get("inputSchema"),
            com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.InputSchemaSnapshot.class));
        return new com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.StartCommit(start.runId(),start.projectId(),
            start.ownerId(),start.expectedVersion(),start.profileId(),start.profileVersion(),snapshot,start.inputSnapshotHash(),
            start.configFingerprint(),start.semanticApprovalId(),start.idempotencyKeyHash(),start.startedAt());
    }

    private Mono<TestRun> findRunByIdempotency(CreateRunCommand command) {
        return database.sql(runSelect() + """
                 WHERE run.project_id = :projectId
                   AND run.created_by = :actor
                   AND run.idempotency_key_hash = :keyHash
                   AND run.request_fingerprint = :requestFingerprint
                """)
            .bind("projectId", command.projectId())
            .bind("actor", command.actor())
            .bind("keyHash", command.idempotencyKeyHash())
            .bind("requestFingerprint", command.requestFingerprint())
            .map((row, ignored) -> run(row)).one();
    }

    @Override
    public Mono<TestRun> findRun(UUID projectId, UUID runId) {
        return database.sql(runSelect() +
                " WHERE run.project_id = :projectId AND run.id = :runId")
            .bind("projectId", projectId).bind("runId", runId)
            .map((row, ignored) -> run(row)).one();
    }

    @Override
    public Flux<TestRun> listRuns(UUID projectId, UUID datasetId) {
        return database.sql(runSelect() + """
                 WHERE run.project_id = :projectId AND run.dataset_id = :datasetId
                 ORDER BY run.created_at DESC, run.id
                """)
            .bind("projectId", projectId).bind("datasetId", datasetId)
            .map((row, ignored) -> run(row)).all();
    }

    @Override
    public Mono<Map<String, Object>> loadRunPlan(UUID projectId, UUID runId) {
        return database.sql("""
                SELECT run_plan::text AS run_plan
                  FROM push_quality_dataset_test_runs
                 WHERE project_id = :projectId AND id = :runId
                """)
            .bind("projectId", projectId).bind("runId", runId)
            .map((row, ignored) -> {
                try {
                    // Frozen plans contain exact decimal timestamps/settings. Default
                    // untyped Double decoding silently changes them on a JSONB copy.
                    return mapper.readerFor(new TypeReference<Map<String, Object>>() { })
                        .with(com.fasterxml.jackson.databind.DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
                        .<Map<String, Object>>readValue(required(row, "run_plan", String.class));
                } catch (com.fasterxml.jackson.core.JsonProcessingException error) {
                    throw new IllegalStateException("PUSH_DATASET_FROZEN_PLAN_INVALID", error);
                }
            }).one();
    }

    @Override
    public Mono<NativeControlRecovery> requireNativeControlRecovery(UUID projectId, UUID controlId) {
        return database.sql("""
                SELECT e.previous_test_run_id,e.dataset_revision_id,e.proof_hash
                FROM push_quality_golden_native_controls c
                JOIN push_quality_native_control_execution_recoveries e ON e.previous_control_id=c.execution_recovery_id
                JOIN push_quality_golden_pipeline_runs p ON p.id=c.run_id AND p.project_id=e.project_id
                    AND p.status='RUNNING' AND p.lease_until>clock_timestamp()
                WHERE c.id=:control AND e.project_id=:project AND c.state IN ('ISOLATING','RUNNING')
                    AND c.revision_id=e.dataset_revision_id AND native_control_execution_recovery_valid_v849(e.previous_control_id)
                """).bind("project",projectId).bind("control",controlId)
            .map((row,ignored)->new NativeControlRecovery(required(row,"previous_test_run_id",UUID.class),
                required(row,"dataset_revision_id",UUID.class),required(row,"proof_hash",String.class)))
            .one().switchIfEmpty(Mono.error(new IllegalStateException("GOLDEN_CONTROL_EXECUTION_RECOVERY_NOT_PROVEN")));
    }

    @Override
    public Flux<TestRunItem> listRunItems(UUID projectId, UUID runId) {
        return database.sql("""
                SELECT item.revision_item_id, source.id AS operational_row_id,
                       item.ordinal,
                       item.item_snapshot::text AS snapshot_json,
                       item.status, item.prediction::text AS prediction_json,
                       item.quality::text AS quality_json,
                       item.error_code, item.started_at, item.completed_at
                   FROM push_quality_dataset_test_run_items item
                   JOIN push_quality_dataset_test_runs run ON run.id = item.run_id
              LEFT JOIN push_evaluation_rows source
                     ON source.run_id = run.operational_run_id
                    AND source.project_id = run.project_id
                    AND source.row_number = item.ordinal
                 WHERE run.project_id = :projectId AND run.id = :runId
                 ORDER BY item.ordinal
                """)
            .bind("projectId", projectId).bind("runId", runId)
            .map((row, ignored) -> runItem(row)).all();
    }

    @Override
    public Mono<GoldenEvaluatorTraceBinding> findGoldenEvaluatorTraceBinding(
        UUID projectId,
        UUID runId,
        UUID itemId,
        String evaluatorCode
    ) {
        return database.sql("""
                WITH exact_dataset_item AS (
                    SELECT run.id AS test_run_id,
                           run.project_id,
                           item.revision_item_id AS item_id,
                           run.operational_run_id,
                           source.id AS operational_row_id,
                           evaluation.id AS row_evaluation_id,
                           binding.evaluator_code,
                           binding.evaluator_version_id,
                           binding.evaluator_version_number,
                           item.ordinal
                      FROM push_quality_dataset_test_runs run
                      JOIN push_quality_golden_datasets golden
                        ON golden.id = run.dataset_id
                       AND golden.project_id = run.project_id
                       AND golden.evaluator_code = :evaluatorCode
                      JOIN push_evaluation_runs operational
                        ON operational.id = run.operational_run_id
                       AND operational.project_id = run.project_id
                       AND operational.deleted_at IS NULL
                       AND operational.dataset_test_run_id = run.id
                       AND operational.evaluator_test_run_id IS NULL
                      JOIN push_quality_dataset_test_run_bindings binding
                        ON binding.run_id = run.id
                       AND binding.project_id = run.project_id
                       AND binding.dataset_id = run.dataset_id
                       AND binding.dataset_revision_id = run.dataset_revision_id
                      JOIN push_quality_dataset_test_run_items item
                        ON item.run_id = run.id
                       AND item.project_id = run.project_id
                       AND item.dataset_id = run.dataset_id
                       AND item.dataset_revision_id = run.dataset_revision_id
                       AND item.revision_item_id = :itemId
                      JOIN push_evaluation_rows source
                        ON source.project_id = run.project_id
                       AND source.run_id = run.operational_run_id
                       AND source.row_number = item.ordinal
                      JOIN push_row_evaluations evaluation
                        ON evaluation.id = source.initial_row_evaluation_id
                       AND evaluation.project_id = source.project_id
                       AND evaluation.source_run_id = source.run_id
                       AND evaluation.source_row_id = source.id
                       AND evaluation.contributes_to_batch_verdict
                     WHERE run.project_id = :projectId
                       AND run.id = :runId
                       AND run.purpose = 'CALIBRATION'
                       AND run.run_plan ->> 'launchPurpose'
                           = 'GOLDEN_WORKING_EVALUATION'
                       AND binding.evaluator_code = :evaluatorCode
                       AND golden.anchor_evaluator_version_id
                           = binding.evaluator_version_id
                       AND golden.anchor_evaluator_version_number
                           = binding.evaluator_version_number
                       AND (
                           SELECT count(*)
                             FROM push_quality_dataset_test_run_bindings exact_binding
                            WHERE exact_binding.project_id = run.project_id
                              AND exact_binding.run_id = run.id
                              AND exact_binding.dataset_id = run.dataset_id
                              AND exact_binding.dataset_revision_id
                                  = run.dataset_revision_id
                       ) = 1
                ), exact_lineage AS (
                    SELECT exact.test_run_id,
                           exact.project_id,
                           exact.item_id,
                           exact.operational_run_id,
                           exact.operational_row_id,
                           exact.row_evaluation_id,
                           exact.evaluator_code,
                           exact.evaluator_version_id,
                           exact.evaluator_version_number,
                           attempt.id AS stage_attempt_id,
                           attempt.attempt_number,
                           COUNT(*) AS manifest_subject_count
                      FROM exact_dataset_item exact
                      JOIN push_evaluator_template_versions version
                        ON version.id = exact.evaluator_version_id
                       AND version.evaluator_code = exact.evaluator_code
                       AND version.version_number
                           = exact.evaluator_version_number
                      JOIN push_evaluator_quality_attempt_members member
                        ON member.project_id = exact.project_id
                       AND member.run_id = exact.operational_run_id
                       AND member.evaluator_version_id
                           = exact.evaluator_version_id
                      JOIN push_semantic_stage_attempts attempt
                        ON attempt.project_id = member.project_id
                       AND attempt.run_id = member.run_id
                       AND attempt.id = member.attempt_id
                       AND attempt.row_evaluation_id
                           = exact.row_evaluation_id
                       AND attempt.semantic_task_type
                           = 'CONFIGURABLE_EVALUATOR_EXECUTE'
                      JOIN push_evaluator_quality_attempt_subjects manifest
                        ON manifest.project_id = attempt.project_id
                       AND manifest.run_id = attempt.run_id
                       AND manifest.attempt_id = attempt.id
                       AND manifest.semantic_batch_id = attempt.semantic_batch_id
                      CROSS JOIN LATERAL (
                          SELECT candidate AS value
                            FROM jsonb_array_elements(manifest.subjects_json)
                                 candidate
                           WHERE candidate ->> 'rowId'
                                     = exact.operational_row_id::text
                             AND candidate ->> 'rowEvaluationId'
                                     = exact.row_evaluation_id::text
                             AND candidate ->> 'rowNumber'
                                     = exact.ordinal::text
                             AND candidate ->> 'evaluatorCode'
                                     = exact.evaluator_code
                             AND candidate ->> 'evaluatorVersionId'
                                     = exact.evaluator_version_id::text
                      ) subject
                     GROUP BY exact.test_run_id,
                              exact.project_id,
                              exact.item_id,
                              exact.operational_run_id,
                              exact.operational_row_id,
                              exact.row_evaluation_id,
                              exact.evaluator_code,
                              exact.evaluator_version_id,
                              exact.evaluator_version_number,
                              attempt.id,
                              attempt.attempt_number
                ), selected_lineage AS (
                    SELECT exact_lineage.*,
                           count(*) OVER () AS selected_lineage_count
                      FROM exact_lineage
                     WHERE attempt_number = (
                           SELECT max(maximum.attempt_number)
                             FROM exact_lineage maximum
                     )
                )
                SELECT test_run_id,
                       project_id,
                       item_id,
                       operational_run_id,
                       operational_row_id,
                       row_evaluation_id,
                       stage_attempt_id,
                       evaluator_code,
                       evaluator_version_id,
                       evaluator_version_number
                  FROM selected_lineage
                 WHERE selected_lineage_count = 1
                   AND manifest_subject_count = 1
                """)
            .bind("projectId", projectId)
            .bind("runId", runId)
            .bind("itemId", itemId)
            .bind("evaluatorCode", evaluatorCode)
            .map((row, ignored) -> new GoldenEvaluatorTraceBinding(
                required(row, "project_id", UUID.class),
                required(row, "test_run_id", UUID.class),
                required(row, "item_id", UUID.class),
                required(row, "operational_run_id", UUID.class),
                required(row, "operational_row_id", UUID.class),
                required(row, "row_evaluation_id", UUID.class),
                required(row, "stage_attempt_id", UUID.class),
                required(row, "evaluator_code", String.class),
                required(row, "evaluator_version_id", UUID.class),
                required(row, "evaluator_version_number", Integer.class)
            ))
            .all()
            .collectList()
            .flatMap(matches -> {
                if (matches.isEmpty()) {
                    return Mono.empty();
                }
                if (matches.size() != 1) {
                    return Mono.error(new PushQualityFailure(
                        PushQualityFailure.FailureKind.CONFLICT,
                        "PUSH_DATASET_GOLDEN_TRACE_LINEAGE_CONFLICT"
                    ));
                }
                return Mono.just(matches.getFirst());
            });
    }

    @Override
    public Mono<Void> bindOperationalDraft(UUID projectId, UUID runId, long expectedRevision, UUID operationalRunId) {
        return database.sql("""
                UPDATE push_evaluation_runs draft SET dataset_test_run_id=:testRun
                 WHERE draft.project_id=:project AND draft.id=:operational
                   AND draft.status='UPLOADED' AND draft.started_at IS NULL
                   AND (draft.dataset_test_run_id IS NULL OR draft.dataset_test_run_id=:testRun)
                   AND EXISTS(SELECT 1 FROM push_quality_dataset_test_runs test
                       WHERE test.project_id=:project AND test.id=:testRun AND test.revision=:revision
                           AND test.status='PREPARING' AND test.operational_run_id IS NULL)
                """).bind("project", projectId).bind("testRun", runId).bind("revision", expectedRevision)
            .bind("operational", operationalRunId).fetch().rowsUpdated()
            .flatMap(updated -> updated == 1 ? Mono.<Void>empty() : Mono.error(
                new com.svedentsov.qa.pushquality.application.PushQualityFailure(
                    com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind.CONFLICT,
                    "PUSH_DATASET_OPERATIONAL_SCOPE_CONFLICT")));
    }

    @Override
    public Mono<TestRun> attachOperationalRun(
        UUID projectId, UUID runId, long expectedRevision,
        UUID operationalRunId, Instant startedAt
    ) {
        return database.sql("""
                UPDATE push_quality_dataset_test_runs
                   SET operational_run_id = :operationalRunId,
                       status = 'RUNNING', revision = revision + 1,
                       started_at = :startedAt, updated_at = :startedAt
                 WHERE project_id = :projectId AND id = :runId
                   AND revision = :expectedRevision AND status = 'PREPARING'
                   AND EXISTS(SELECT 1 FROM push_evaluation_runs draft
                       WHERE draft.project_id=:projectId AND draft.id=:operationalRunId AND draft.dataset_test_run_id=:runId
                           AND draft.started_at IS NOT NULL)
                RETURNING *
                """)
            .bind("operationalRunId", operationalRunId)
            .bind("startedAt", timestamp(startedAt))
            .bind("projectId", projectId).bind("runId", runId)
            .bind("expectedRevision", expectedRevision)
            .map((row, ignored) -> run(row)).one();
    }

    @Override
    public Flux<TestRun> findActiveRuns(int limit) {
        return database.sql(runSelect() + """
                 WHERE run.status IN ('PREPARING', 'RUNNING')
                 ORDER BY run.updated_at, run.id LIMIT :limit
                """)
            .bind("limit", limit).map((row, ignored) -> run(row)).all();
    }

    @Override
    public Mono<OperationalRunSnapshot> loadOperationalRun(UUID runId) {
        return database.sql("""
                SELECT id, status, failure_code, total_rows, processed_rows,
                       completed_at
                  FROM push_evaluation_runs WHERE id = :runId
                """)
            .bind("runId", runId)
            .map((row, ignored) -> new OperationalRunSnapshot(
                required(row, "id", UUID.class),
                required(row, "status", String.class),
                row.get("failure_code", String.class),
                required(row, "total_rows", Integer.class),
                required(row, "processed_rows", Integer.class),
                nullableInstant(row.get("completed_at"))
            )).one();
    }

    @Override
    public Flux<OperationalItemResult> loadOperationalItems(UUID operationalRunId) {
        return database.sql("""
                SELECT item.ordinal, item.revision_item_id,
                       evaluation.system_verdict, evaluation.semantic_state,
                       evaluation.display_metrics_json -> 'evaluatorResults'
                           AS evaluator_results,
                       evaluation.failure_code, evaluation.completed_at
                  FROM push_quality_dataset_test_runs run
                  JOIN push_quality_dataset_test_run_items item ON item.run_id = run.id
             LEFT JOIN push_evaluation_rows source
                    ON source.run_id = run.operational_run_id
                   AND source.project_id = run.project_id
                   AND source.row_number = item.ordinal
             LEFT JOIN push_row_evaluations evaluation
                    ON evaluation.id = source.initial_row_evaluation_id
                   AND evaluation.project_id = source.project_id
                   AND evaluation.source_run_id = source.run_id
                   AND evaluation.source_row_id = source.id
                   AND evaluation.contributes_to_batch_verdict
                 WHERE run.operational_run_id = :operationalRunId
                 ORDER BY item.ordinal
                """)
            .bind("operationalRunId", operationalRunId)
            .map((row, ignored) -> new OperationalItemResult(
                required(row, "ordinal", Integer.class),
                required(row, "revision_item_id", UUID.class),
                row.get("system_verdict", String.class),
                Optional.ofNullable(row.get("semantic_state", String.class))
                    .orElse("FAILED"),
                evaluatorOutputs(row.get("evaluator_results")),
                row.get("failure_code", String.class),
                nullableInstant(row.get("completed_at"))
            )).all();
    }

    @Override
    public Mono<TestRun> completeRun(CompleteRunCommand command) {
        Mono<TestRun> work = Flux.fromIterable(command.items())
            .concatMap(item -> updateRunItem(command.runId(), item)
                .filter(count -> count == 1)
                .switchIfEmpty(Mono.error(new IllegalStateException(
                    "PUSH_DATASET_TEST_RUN_ITEM_SNAPSHOT_CONFLICT"
                ))))
            .then(database.sql("""
                UPDATE push_quality_dataset_test_runs
                   SET status = :status, revision = revision + 1,
                       completed_item_count = :completedItems,
                       failed_item_count = :failedItems,
                       metrics = :metrics, failure_code = NULL,
                       completed_at = :completedAt, updated_at = :completedAt
                 WHERE project_id = :projectId AND id = :runId
                   AND revision = :expectedRevision AND status = 'RUNNING'
                RETURNING *
                """)
                .bind("status", command.status().name())
                .bind("completedItems", command.metrics().completedItems())
                .bind("failedItems", command.metrics().failedItems())
                .bind("metrics", json(command.metrics()))
                .bind("completedAt", timestamp(command.completedAt()))
                .bind("projectId", command.projectId())
                .bind("runId", command.runId())
                .bind("expectedRevision", command.expectedRevision())
                .map((row, ignored) -> run(row)).one()
                .switchIfEmpty(Mono.error(new IllegalStateException(
                    "PUSH_DATASET_TEST_RUN_COMPLETION_CONFLICT"
                ))));
        return work.as(transactions::transactional);
    }

    private Mono<Long> updateRunItem(UUID runId, CompletedItem item) {
        DatabaseClient.GenericExecuteSpec statement = database.sql("""
                UPDATE push_quality_dataset_test_run_items
                   SET status = :status, prediction = :prediction,
                       quality = :quality,
                       error_code = :errorCode,
                       started_at = COALESCE(started_at, :completedAt),
                       completed_at = :completedAt
                 WHERE run_id = :runId AND revision_item_id = :itemId
                   AND ordinal = :ordinal
                """)
            .bind("status", item.status().name())
            .bind("prediction", json(item.predictions()))
            .bind("quality", json(item.quality()))
            .bind("completedAt", timestamp(item.completedAt()))
            .bind("runId", runId).bind("itemId", item.itemId())
            .bind("ordinal", item.ordinal());
        statement = nullable(
            statement, "errorCode", item.errorCode(), String.class
        );
        return statement.fetch().rowsUpdated();
    }

    @Override
    public Mono<TestRun> failRun(
        UUID projectId, UUID runId, long expectedRevision,
        String failureCode, Instant completedAt
    ) {
        return database.sql("""
                UPDATE push_quality_dataset_test_runs
                   SET status = 'FAILED', revision = revision + 1,
                       failure_code = :failureCode,
                       completed_at = :completedAt, updated_at = :completedAt
                 WHERE project_id = :projectId AND id = :runId
                   AND revision = :expectedRevision
                   AND status IN ('PREPARING', 'RUNNING')
                   AND NOT(status='PREPARING' AND COALESCE(run_plan->>'provisioningVersion','')='push-dataset-provisioning-v1')
                RETURNING *
                """)
            .bind("failureCode", failureCode)
            .bind("completedAt", timestamp(completedAt))
            .bind("projectId", projectId).bind("runId", runId)
            .bind("expectedRevision", expectedRevision)
            .map((row, ignored) -> run(row)).one();
    }

    @Override
    public Mono<TestSuite> createSuite(CreateSuiteCommand command) {
        return database.sql("""
                INSERT INTO push_quality_dataset_test_suites (
                    id, project_id, name, status, revision,
                    request_fingerprint, idempotency_key_hash,
                    created_by, created_at, updated_at
                ) VALUES (
                    :id, :projectId, :name, 'PREPARING', 1,
                    :fingerprint, :keyHash, :actor, :now, :now
                )
                ON CONFLICT (project_id, created_by, idempotency_key_hash)
                DO NOTHING RETURNING *
                """)
            .bind("id", command.id()).bind("projectId", command.projectId())
            .bind("name", command.name()).bind("fingerprint", command.requestFingerprint())
            .bind("keyHash", command.idempotencyKeyHash()).bind("actor", command.actor())
            .bind("now", timestamp(command.now()))
            .map((row, ignored) -> suite(row, List.of())).one()
            .switchIfEmpty(findSuiteByIdempotency(command))
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "PUSH_DATASET_TEST_SUITE_IDEMPOTENCY_CONFLICT"
            )));
    }

    private Mono<TestSuite> findSuiteByIdempotency(CreateSuiteCommand command) {
        return database.sql("""
                SELECT * FROM push_quality_dataset_test_suites
                 WHERE project_id = :projectId AND created_by = :actor
                   AND idempotency_key_hash = :keyHash
                   AND request_fingerprint = :fingerprint
                """)
            .bind("projectId", command.projectId()).bind("actor", command.actor())
            .bind("keyHash", command.idempotencyKeyHash())
            .bind("fingerprint", command.requestFingerprint())
            .map((row, ignored) -> suite(row, List.of())).one();
    }

    @Override
    public Mono<TestSuite> findSuite(UUID projectId, UUID suiteId) {
        return Mono.zip(
            database.sql("""
                    SELECT * FROM push_quality_dataset_test_suites
                     WHERE project_id = :projectId AND id = :suiteId
                    """)
                .bind("projectId", projectId).bind("suiteId", suiteId)
                .map((row, ignored) -> suite(row, List.of())).one(),
            database.sql(runSelect() + """
                     WHERE run.project_id = :projectId AND run.suite_id = :suiteId
                     ORDER BY run.created_at, run.id
                    """)
                .bind("projectId", projectId).bind("suiteId", suiteId)
                .map((row, ignored) -> run(row)).all().collectList()
        ).map(parts -> new TestSuite(
            parts.getT1().id(), parts.getT1().projectId(), parts.getT1().name(),
            parts.getT1().status(), parts.getT1().revision(),
            parts.getT1().summary(), parts.getT1().failureCode(),
            parts.getT1().createdAt(), parts.getT1().updatedAt(),
            parts.getT1().completedAt(), parts.getT2()
        ));
    }

    @Override
    public Flux<TestSuite> findActiveSuites(int limit) {
        return database.sql("""
                SELECT * FROM push_quality_dataset_test_suites
                 WHERE status IN ('PREPARING', 'RUNNING')
                 ORDER BY updated_at, id LIMIT :limit
                """)
            .bind("limit", limit)
            .map((row, ignored) -> suite(row, List.of())).all();
    }

    @Override
    public Mono<TestSuite> refreshSuite(UUID projectId, UUID suiteId, Instant now) {
        return database.sql("""
                WITH counts AS (
                    SELECT count(*)::integer AS total,
                           count(*) FILTER (WHERE status = 'COMPLETED')::integer AS completed,
                           count(*) FILTER (WHERE status = 'FAILED')::integer AS failed,
                           count(*) FILTER (WHERE status = 'PARTIAL')::integer AS partial,
                           count(*) FILTER (WHERE status IN ('PREPARING','RUNNING'))::integer AS active
                      FROM push_quality_dataset_test_runs WHERE suite_id = :suiteId
                )
                UPDATE push_quality_dataset_test_suites suite
                   SET status = CASE
                         WHEN counts.total = 0 THEN 'PREPARING'
                         WHEN counts.active > 0 THEN 'RUNNING'
                         WHEN counts.failed = counts.total THEN 'FAILED'
                         WHEN counts.failed > 0 OR counts.partial > 0 THEN 'PARTIAL'
                         ELSE 'COMPLETED' END,
                       summary = jsonb_build_object(
                         'totalRuns', counts.total,
                         'completedRuns', counts.completed,
                         'failedRuns', counts.failed,
                         'partialRuns', counts.partial),
                       revision = suite.revision + 1, updated_at = :now,
                       completed_at = CASE WHEN counts.active = 0 AND counts.total > 0
                                           THEN :now ELSE NULL END
                  FROM counts
                 WHERE suite.project_id = :projectId AND suite.id = :suiteId
                RETURNING suite.*
                """)
            .bind("suiteId", suiteId).bind("projectId", projectId)
            .bind("now", timestamp(now))
            .map((row, ignored) -> suite(row, List.of())).one()
            .flatMap(updated -> findSuite(projectId, suiteId));
    }

    private DatasetRevision revision(Row row) {
        return new DatasetRevision(
            required(row, "id", UUID.class), required(row, "project_id", UUID.class),
            required(row, "dataset_id", UUID.class), required(row, "revision_number", Long.class),
            required(row, "dataset_revision", Long.class),
            DatasetPurpose.valueOf(required(row, "purpose", String.class)),
            required(row, "item_count", Integer.class),
            required(row, "content_sha256", String.class),
            row.get("source_ready_manifest_id", UUID.class),
            trimToNull(row.get("source_ready_manifest_sha256", String.class)),
            ContaminationStatus.valueOf(required(
                row, "contamination_status", String.class
            )),
            row.get("contamination_reason_code", String.class),
            required(row, "created_by", String.class), instant(row, "created_at")
        );
    }

    private TestRun run(Row row) {
        String metrics = jsonText(row.get("metrics"));
        return new TestRun(
            required(row, "id", UUID.class), required(row, "project_id", UUID.class),
            required(row, "dataset_id", UUID.class), required(row, "dataset_revision_id", UUID.class),
            row.get("suite_id", UUID.class), row.get("parent_run_id", UUID.class),
            row.get("operational_run_id", UUID.class), required(row, "profile_publication_id", UUID.class),
            required(row, "profile_id", UUID.class), required(row, "profile_version", Long.class),
            required(row, "execution_plan_digest", String.class),
            runEvaluatorVersions(row),
            DatasetPurpose.valueOf(required(row, "purpose", String.class)),
            RunStatus.valueOf(required(row, "status", String.class)),
            required(row, "revision", Long.class), required(row, "attempt", Integer.class),
            required(row, "item_count", Integer.class), required(row, "completed_item_count", Integer.class),
            required(row, "failed_item_count", Integer.class),
            metrics == null ? null : read(metrics, RunMetrics.class),
            row.get("failure_code", String.class), instant(row, "created_at"),
            nullableInstant(row.get("started_at")), instant(row, "updated_at"),
            nullableInstant(row.get("completed_at")), runTarget(row)
        );
    }

    private RevisionItemSnapshot revisionItem(Row row) {
        UUID itemId = required(row, "item_id", UUID.class);
        int ordinal = required(row, "ordinal", Integer.class);
        long itemRevision = required(row, "item_revision", Long.class);
        String name = required(row, "item_name", String.class);
        String inputJson = required(row, "input_json", String.class);
        String oracleJson = required(row, "oracle_json", String.class);
        LabelStatus labelStatus = LabelStatus.valueOf(
            required(row, "label_status", String.class)
        );
        UUID sourceItemVersionId = row.get("source_item_version_id", UUID.class);
        String sourceInputJson = row.get("source_input_json", String.class);
        String sourceOracleJson = row.get("source_oracle_json", String.class);
        String sourceInputSha256 = trimToNull(
            row.get("source_input_sha256", String.class)
        );
        String sourceOracleSha256 = trimToNull(
            row.get("source_oracle_sha256", String.class)
        );

        if (sourceItemVersionId == null) {
            if (sourceInputJson != null || sourceOracleJson != null
                || sourceInputSha256 != null || sourceOracleSha256 != null) {
                throw new IllegalStateException(
                    "PUSH_DATASET_REVISION_SOURCE_SNAPSHOT_INVALID"
                );
            }
            return new RevisionItemSnapshot(
                itemId, ordinal, itemRevision, name,
                read(inputJson, PushInput.class),
                read(oracleJson, Oracle.class), labelStatus
            );
        }

        if (sourceInputJson == null || sourceOracleJson == null
            || sourceInputSha256 == null || sourceOracleSha256 == null) {
            throw new IllegalStateException(
                "PUSH_DATASET_REVISION_SOURCE_SNAPSHOT_INVALID"
            );
        }
        JsonNode rawInput = read(sourceInputJson, JsonNode.class);
        JsonNode rawOracle = read(sourceOracleJson, JsonNode.class);
        if (!canonicalizer.sha256(rawInput).equals(sourceInputSha256)
            || !canonicalizer.sha256(rawOracle).equals(sourceOracleSha256)) {
            throw new IllegalStateException(
                "PUSH_DATASET_REVISION_SOURCE_HASH_CONFLICT"
            );
        }
        PushInput input = read(sourceInputJson, PushInput.class);
        Oracle oracle = temporalOracleProjection.project(rawOracle);
        PushInput storedInput = read(inputJson, PushInput.class);
        Oracle storedOracle = read(oracleJson, Oracle.class);
        if (!input.equals(storedInput) || !oracle.equals(storedOracle)) {
            throw new IllegalStateException(
                "PUSH_DATASET_REVISION_RUNTIME_PROJECTION_CONFLICT"
            );
        }
        return new RevisionItemSnapshot(
            itemId, ordinal, itemRevision, name, input, oracle, labelStatus
        );
    }

    /**
     * `target` is part of every new immutable run plan. Older immutable plans
     * predate the field, but their server-owned provenance still determines the
     * only truthful projection: an exact-launch provenance is one evaluator;
     * every other plan is a profile target, including version overrides.
     */
    private RunTarget runTarget(Row row) {
        String planJson = jsonText(row.get("run_plan"));
        if (planJson == null) {
            throw new IllegalStateException("PUSH_DATASET_RUN_TARGET_UNAVAILABLE");
        }
        JsonNode plan = tree(planJson);
        String persisted = plan.path("target").asText();
        if (!persisted.isBlank()) {
            try {
                return RunTarget.valueOf(persisted);
            } catch (IllegalArgumentException error) {
                throw new IllegalStateException(
                    "PUSH_DATASET_RUN_TARGET_INVALID", error
                );
            }
        }
        return plan.hasNonNull("launchPurpose")
            ? RunTarget.EVALUATOR_VERSION
            : RunTarget.PROFILE;
    }

    private List<TestRunEvaluatorVersion> runEvaluatorVersions(Row row) {
        String planJson = jsonText(row.get("run_plan"));
        if (planJson == null) return List.of();
        JsonNode bindings = tree(planJson).path("publication").path("bindings");
        if (!bindings.isArray()) return List.of();
        List<TestRunEvaluatorVersion> result = new ArrayList<>();
        bindings.forEach(binding -> result.add(new TestRunEvaluatorVersion(
            binding.path("evaluatorCode").asText(),
            UUID.fromString(binding.path("evaluatorVersionId").asText()),
            binding.path("evaluatorVersion").asLong()
        )));
        return List.copyOf(result);
    }

    private TestRunItem runItem(Row row) {
        JsonNode snapshot = tree(required(row, "snapshot_json", String.class));
        String predictions = row.get("prediction_json", String.class);
        String quality = row.get("quality_json", String.class);
        return new TestRunItem(
            required(row, "revision_item_id", UUID.class),
            row.get("operational_row_id", UUID.class),
            required(row, "ordinal", Integer.class), snapshot.path("name").asText(),
            mapper.convertValue(snapshot.path("input"), PushInput.class),
            ItemStatus.valueOf(required(row, "status", String.class)),
            predictions == null ? Map.of() : read(predictions, PREDICTIONS),
            quality == null ? Map.of() : read(quality, QUALITY),
            row.get("error_code", String.class), false,
            nullableInstant(row.get("started_at")), nullableInstant(row.get("completed_at"))
        );
    }

    private TestSuite suite(Row row, List<TestRun> runs) {
        String summary = jsonText(row.get("summary"));
        return new TestSuite(
            required(row, "id", UUID.class), required(row, "project_id", UUID.class),
            required(row, "name", String.class),
            SuiteStatus.valueOf(required(row, "status", String.class)),
            required(row, "revision", Long.class),
            summary == null ? null : read(summary, SuiteSummary.class),
            row.get("failure_code", String.class), instant(row, "created_at"),
            instant(row, "updated_at"), nullableInstant(row.get("completed_at")), runs
        );
    }

    private List<EvaluatorOutput> evaluatorOutputs(Object raw) {
        String json = jsonText(raw);
        if (json == null) return List.of();
        JsonNode values = tree(json);
        if (!values.isArray()) return List.of();
        List<EvaluatorOutput> outputs = new ArrayList<>();
        values.forEach(value -> {
            try {
                String status = value.path("status").asText("UNAVAILABLE");
                Double score = value.hasNonNull("rawScore")
                    ? value.get("rawScore").asDouble() : null;
                outputs.add(new EvaluatorOutput(
                    value.path("evaluatorCode").asText(),
                    UUID.fromString(value.path("evaluatorVersionId").asText()),
                    value.path("evaluatorVersion").asInt(), status,
                    value.hasNonNull("outcomeCode") ? value.get("outcomeCode").asText() : null,
                    score,
                    "COMPLETED".equals(status) || "ABSTAINED".equals(status)
                        ? null : value.path("safeSummaryCode").asText("EVALUATOR_FAILED"),
                    List.of()
                ));
            } catch (RuntimeException ignored) {
                // A malformed safe projection becomes an item failure upstream.
            }
        });
        return List.copyOf(outputs);
    }

    private static String runSelect() {
        return "SELECT run.* FROM push_quality_dataset_test_runs run";
    }

    private Json json(Object value) {
        try { return Json.of(mapper.writeValueAsString(value)); }
        catch (Exception error) { throw new IllegalStateException("Could not encode dataset run", error); }
    }

    private <T> T read(String value, Class<T> type) {
        try { return mapper.readValue(value, type); }
        catch (Exception error) { throw new IllegalStateException("Could not decode dataset run", error); }
    }

    private <T> T read(String value, TypeReference<T> type) {
        try { return mapper.readValue(value, type); }
        catch (Exception error) { throw new IllegalStateException("Could not decode dataset run", error); }
    }

    private JsonNode tree(String value) {
        try { return mapper.readTree(value); }
        catch (Exception error) { throw new IllegalStateException("Could not decode dataset run", error); }
    }

    private static String jsonText(Object value) {
        if (value == null) return null;
        return value instanceof Json json ? json.asString() : value.toString();
    }

    private static <T> DatabaseClient.GenericExecuteSpec nullable(
        DatabaseClient.GenericExecuteSpec statement,
        String name,
        T value,
        Class<T> type
    ) {
        return value == null
            ? statement.bindNull(name, type)
            : statement.bind(name, value);
    }

    private static <T> T required(Row row, String name, Class<T> type) {
        return Objects.requireNonNull(row.get(name, type), name);
    }

    private static String trimToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static Instant instant(Row row, String name) {
        return required(row, name, OffsetDateTime.class).toInstant();
    }

    private static Instant nullableInstant(Object value) {
        return value == null ? null : ((OffsetDateTime) value).toInstant();
    }

    private static OffsetDateTime timestamp(Instant value) {
        return OffsetDateTime.ofInstant(value, ZoneOffset.UTC);
    }
}
