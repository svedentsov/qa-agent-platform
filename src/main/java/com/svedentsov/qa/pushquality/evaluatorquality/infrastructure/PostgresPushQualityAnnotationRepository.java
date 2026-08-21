package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushQualityAnnotationPort;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.AnnotationBatchStatus;
import com.svedentsov.qa.pushquality.evaluatorquality.domain.PushEvaluatorQualityContracts.AnnotationRole;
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
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Repository
public class PostgresPushQualityAnnotationRepository
    implements PushQualityAnnotationPort {

    private static final int CLAIM_CONFLICT_RETRY_LIMIT = 64;

    private static final String BATCH_COLUMNS = """
        batch.id, batch.project_id, batch.evaluator_code,
        batch.policy_version_id, batch.pilot_snapshot_id,
        batch.golden_program_id,
        batch.status, batch.target_size,
        COALESCE(stats.selected_size, batch.selected_size) AS selected_size,
        COALESCE(stats.adjudicated_size, batch.adjudicated_size)
            AS adjudicated_size,
        COALESCE(stats.disagreement_count, 0) AS disagreement_count,
        GREATEST(
            COALESCE(batch.target_size, batch.selected_size)
                - COALESCE(stats.adjudicated_size, batch.adjudicated_size),
            0
        ) AS remaining_labels,
        batch.aggregate_revision, batch.published_dataset_id,
        batch.published_revision_id, batch.correction_of_batch_id,
        batch.correction_of_dataset_id, batch.correction_of_revision_id,
        batch.correction_reason, batch.sampling_seed, batch.created_by,
        batch.pilot_hash, batch.sample_size_method,
        batch.retention_policy_version, batch.raw_content_retention_until,
        batch.retention_hold_active,
        batch.created_at, batch.updated_at
        """;

    private final DatabaseClient database;
    private final ObjectMapper mapper;
    private final TransactionalOperator transactions;

    public PostgresPushQualityAnnotationRepository(
        DatabaseClient database,
        ReactiveTransactionManager transactionManager,
        ObjectMapper mapper
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.mapper = Objects.requireNonNull(mapper, "mapper");
        this.transactions = TransactionalOperator.create(
            Objects.requireNonNull(transactionManager, "transactionManager")
        );
    }

    @Override
    public Flux<Batch> list(UUID projectId) {
        return database.sql("""
                SELECT %s
                  FROM push_quality_annotation_batches batch
                  LEFT JOIN LATERAL (
                      SELECT count(*)::INTEGER AS selected_size,
                             count(*) FILTER (
                                 WHERE unit.assignment_state = 'ADJUDICATED'
                             )::INTEGER AS adjudicated_size,
                             count(*) FILTER (
                                 WHERE unit.assignment_state = 'DISAGREEMENT'
                             )::INTEGER AS disagreement_count
                        FROM push_quality_annotation_units unit
                       WHERE unit.batch_id = batch.id
                  ) stats ON TRUE
                 WHERE batch.project_id = :projectId
                 ORDER BY batch.updated_at DESC, batch.id
                """.formatted(BATCH_COLUMNS))
            .bind("projectId", projectId)
            .map((row, ignored) -> batch(row))
            .all();
    }

    @Override
    public Mono<Batch> find(UUID projectId, UUID batchId) {
        return findBatch(projectId, batchId, false);
    }

    @Override
    public Mono<Batch> create(CreateBatch command) {
        return transactions.transactional(Mono.defer(() ->
            lockCommand(command.projectId(), command.actorId(),
                command.idempotencyKeyHash(), 739)
                .then(findReceipt(
                    command.projectId(), command.actorId(),
                    "ANNOTATION_BATCH_CREATE", command.idempotencyKeyHash()
                ))
                .map(Optional::of).defaultIfEmpty(Optional.empty())
                .flatMap(receipt -> {
                    if (receipt.isPresent()) {
                        return receipt.get().requestHash().equals(command.requestHash())
                            ? find(command.projectId(), receipt.get().resourceId())
                            : Mono.empty();
                    }
                    return insertBatch(command)
                        .flatMap(created -> insertReceipt(
                                command.projectId(), command.actorId(),
                                "ANNOTATION_BATCH_CREATE",
                                command.idempotencyKeyHash(), command.requestHash(),
                                created.id(), command.correlationId(), command.now(),
                                java.util.Map.of("batchId", created.id())
                            ).thenReturn(created));
                })
        ));
    }

    @Override
    public Mono<Batch> createCorrection(CreateCorrection command) {
        return transactions.transactional(Mono.defer(() ->
            lockCommand(command.projectId(), command.actorId(),
                command.idempotencyKeyHash(), 746)
                .then(findReceipt(
                    command.projectId(), command.actorId(),
                    "ANNOTATION_BATCH_CORRECT", command.idempotencyKeyHash()
                ))
                .map(Optional::of).defaultIfEmpty(Optional.empty())
                .flatMap(receipt -> {
                    if (receipt.isPresent()) {
                        return receipt.get().requestHash().equals(command.requestHash())
                            ? find(command.projectId(), receipt.get().resourceId())
                            : Mono.empty();
                    }
                    return insertCorrection(command)
                        .flatMap(created -> insertReceipt(
                                command.projectId(), command.actorId(),
                                "ANNOTATION_BATCH_CORRECT",
                                command.idempotencyKeyHash(), command.requestHash(),
                                created.id(), command.correlationId(), command.now(),
                                java.util.Map.of(
                                    "batchId", created.id(),
                                    "correctionOfBatchId", command.sourceBatchId()
                                )
                            ).thenReturn(created));
                })
        ));
    }

    private Mono<Batch> insertCorrection(CreateCorrection command) {
        return database.sql("""
                INSERT INTO push_quality_annotation_batches (
                    id, project_id, evaluator_code, policy_version_id,
                    pilot_snapshot_id,
                    source_type, status, target_size, selected_size,
                    adjudicated_size, remaining_labels,
                    retention_policy_version, correction_of_batch_id,
                    correction_of_dataset_id, correction_of_revision_id,
                    correction_reason, aggregate_revision,
                    pilot_snapshot, pilot_hash, sample_size_method,
                    sample_size_calculated_at, raw_content_retention_until,
                    retention_hold_active,
                    created_by, created_at, updated_at
                )
                SELECT :id, source.project_id, source.evaluator_code,
                       pilot.policy_version_id, pilot.id,
                       source.source_type, 'DRAFT',
                       pilot.target_size, 0, 0, pilot.target_size,
                       source.retention_policy_version, source.id,
                       source.published_dataset_id, source.published_revision_id,
                       :reason, 1, pilot.ready_snapshot, pilot.snapshot_hash,
                       pilot.sample_size_method, pilot.ready_at,
                       source.raw_content_retention_until, TRUE,
                       :actorId, :now, :now
                  FROM push_quality_annotation_batches source
                  JOIN push_evaluator_quality_annotation_pilots pilot
                    ON pilot.id = :pilotSnapshotId
                   AND pilot.project_id = source.project_id
                   AND pilot.evaluator_code = source.evaluator_code
                   AND pilot.policy_version_id = source.policy_version_id
                   AND pilot.status = 'READY'
                   AND pilot.ready_snapshot IS NOT NULL
                   AND pilot.snapshot_hash IS NOT NULL
                   AND pilot.sample_size_method IS NOT NULL
                   AND pilot.target_size IS NOT NULL
                   AND pilot.ready_at IS NOT NULL
                 WHERE source.id = :sourceBatchId
                   AND source.project_id = :projectId
                   AND source.status = 'PUBLISHED'
                   AND source.published_dataset_id IS NOT NULL
                   AND source.published_revision_id IS NOT NULL
                RETURNING id
                """)
            .bind("id", command.id()).bind("reason", command.reason())
            .bind("actorId", command.actorId()).bind("now", at(command.now()))
            .bind("sourceBatchId", command.sourceBatchId())
            .bind("pilotSnapshotId", command.pilotSnapshotId())
            .bind("projectId", command.projectId())
            .map((row, ignored) -> required(row, "id", UUID.class)).one()
            .flatMap(id -> find(command.projectId(), id));
    }

    @Override
    public Flux<FrameUnit> loadFrame(UUID projectId, UUID sourceRunId) {
        return database.sql("""
                SELECT row.run_id AS source_run_id,
                       row.id AS source_row_id, row.row_number,
                       row.origin_row_id, row.content_hash,
                       COALESCE(row.max_severity, 'NONE') || ':'
                           || COALESCE(row.effective_verdict, 'UNKNOWN') AS stratum,
                       row.origin_row_id::TEXT AS sampling_unit_id,
                       COALESCE(row.cluster_id, row.id)::TEXT AS cluster_id,
                       content.encrypted_artifact_locator
                  FROM push_evaluation_runs run
                  JOIN push_evaluation_rows row
                    ON row.run_id = run.id
                   AND row.project_id = run.project_id
                  JOIN LATERAL (
                      SELECT revision.encrypted_artifact_locator
                        FROM push_content_revisions revision
                       WHERE revision.project_id = row.project_id
                         AND revision.origin_row_id = row.origin_row_id
                         AND revision.content_hash = row.content_hash
                         AND revision.content_visibility = 'AVAILABLE'
                       ORDER BY revision.created_at DESC, revision.id DESC
                       LIMIT 1
                  ) content ON TRUE
                 WHERE run.project_id = :projectId
                   AND run.id = :sourceRunId
                   AND run.status = 'COMPLETED'
                   AND run.source_state = 'AVAILABLE'
                   AND row.source_state = 'AVAILABLE'
                   AND row.content_visibility = 'AVAILABLE'
                 ORDER BY row.row_number, row.id
                """)
            .bind("projectId", projectId)
            .bind("sourceRunId", sourceRunId)
            .map((row, ignored) -> new FrameUnit(
                required(row, "source_run_id", UUID.class),
                required(row, "source_row_id", UUID.class),
                required(row, "row_number", Integer.class),
                required(row, "origin_row_id", UUID.class),
                required(row, "content_hash", String.class),
                required(row, "stratum", String.class),
                required(row, "sampling_unit_id", String.class),
                required(row, "cluster_id", String.class),
                required(row, "encrypted_artifact_locator", String.class)
            ))
            .all();
    }

    @Override
    public Mono<Batch> freezeAndReserveScreening(FreezeFrame command) {
        return transactions.transactional(Mono.defer(() ->
            lockCommand(command.projectId(), command.actorId(),
                command.idempotencyKeyHash(), 747)
                .then(findReceipt(
                    command.projectId(), command.actorId(),
                    "ANNOTATION_SCREENING_FREEZE", command.idempotencyKeyHash()
                ))
                .map(Optional::of).defaultIfEmpty(Optional.empty())
                .flatMap(receipt -> {
                    if (receipt.isPresent()) {
                        return receipt.get().requestHash().equals(command.requestHash())
                            ? find(command.projectId(), receipt.get().resourceId())
                            : Mono.empty();
                    }
                    return freezeFrameOnly(command)
                        .then(materializeScreeningRevision(command))
                        .thenMany(Flux.fromIterable(command.frame())
                            .index()
                            .concatMap(indexed -> insertFrameUnit(
                                command, indexed.getT2(),
                                Math.toIntExact(indexed.getT1() + 1)
                            )))
                        .then(validateScreeningRevision(command))
                        .flatMap(valid -> valid
                            ? Flux.fromIterable(command.slots())
                                .concatMap(slot -> insertScreeningSlot(command, slot))
                                .then()
                            : Mono.error(new IllegalArgumentException(
                                "SCREENING_REVISION_DOES_NOT_MATCH_FROZEN_FRAME"
                            )))
                        .then(advanceBatch(
                            command.projectId(), command.batchId(),
                            "FRAME_FROZEN", "SCREENING", command.now()
                        ))
                        .then(find(command.projectId(), command.batchId()))
                        .flatMap(result -> insertReceipt(
                                command.projectId(), command.actorId(),
                                "ANNOTATION_SCREENING_FREEZE",
                                command.idempotencyKeyHash(), command.requestHash(),
                                result.id(), command.correlationId(), command.now(),
                                java.util.Map.of(
                                    "batchId", result.id(),
                                    "frameSize", command.frame().size(),
                                    "screeningSlotCount", command.slots().size()
                                )
                            ).thenReturn(result));
                })
        ));
    }

    private Mono<Void> materializeScreeningRevision(FreezeFrame command) {
        return insertScreeningDataset(command)
            .thenMany(Flux.fromIterable(command.frame())
                .index()
                .concatMap(indexed -> insertScreeningDatasetItem(
                    command, indexed.getT2(), Math.toIntExact(indexed.getT1() + 1)
                )))
            .then(insertScreeningDatasetRevision(command))
            .thenMany(Flux.fromIterable(command.frame())
                .index()
                .concatMap(indexed -> insertScreeningRevisionItem(
                    command, indexed.getT2(), Math.toIntExact(indexed.getT1() + 1)
                )))
            .then();
    }

    private Mono<Void> insertScreeningDataset(FreezeFrame command) {
        return database.sql("""
                INSERT INTO push_quality_datasets (
                    id, project_id, name, description, purpose, status,
                    revision, created_by, created_at, updated_by, updated_at
                ) VALUES (
                    :id, :projectId, :name, :description, 'SCREENING', 'ACTIVE',
                    1, :actorId, :now, :actorId, :now
                )
                """)
            .bind("id", command.screeningDatasetId())
            .bind("projectId", command.projectId())
            .bind("name", "Private annotation screening " + command.batchId())
            .bind("description", "Server-owned exact screening input for batch "
                + command.batchId())
            .bind("actorId", command.actorId())
            .bind("now", at(command.now()))
            .fetch().rowsUpdated().filter(count -> count == 1).then();
    }

    private Mono<Void> insertScreeningDatasetItem(
        FreezeFrame command,
        FrameUnit unit,
        int ordinal
    ) {
        UUID itemId = deterministicScreeningItemId(
            command.batchId(), unit.sourceRowId()
        );
        return database.sql("""
                INSERT INTO push_quality_dataset_items (
                    id, project_id, dataset_id, item_name,
                    push_title, push_body, locale, platform, campaign_type,
                    user_id, overall_verdict, evaluator_expectations,
                    label_status, lifecycle, revision,
                    created_by, created_at, updated_by, updated_at
                ) VALUES (
                    :id, :projectId, :datasetId, :itemName,
                    '[SCREENING_CONTENT_REDACTED]',
                    '[SCREENING_CONTENT_REDACTED]', 'und', 'PUSH', 'SCREENING',
                    :sourceRowId, 'REVIEW', :expectations,
                    'ADJUDICATED', 'ACTIVE', 1,
                    :actorId, :now, :actorId, :now
                )
                """)
            .bind("id", itemId)
            .bind("projectId", command.projectId())
            .bind("datasetId", command.screeningDatasetId())
            .bind("itemName", "Screening row " + ordinal)
            .bind("sourceRowId", unit.sourceRowId().toString())
            .bind("expectations", Json.of(write(screeningExpectations(
                command.evaluatorCode()
            ))))
            .bind("actorId", command.actorId())
            .bind("now", at(command.now()))
            .fetch().rowsUpdated().filter(count -> count == 1).then();
    }

    private Mono<Void> insertScreeningDatasetRevision(FreezeFrame command) {
        return database.sql("""
                INSERT INTO push_quality_dataset_revisions (
                    id, project_id, dataset_id, revision_number,
                    dataset_revision, purpose, item_count, content_sha256,
                    created_by, created_at
                ) VALUES (
                    :id, :projectId, :datasetId, 1,
                    1, 'SCREENING', :itemCount, :contentHash,
                    :actorId, :now
                )
                """)
            .bind("id", command.screeningRevisionId())
            .bind("projectId", command.projectId())
            .bind("datasetId", command.screeningDatasetId())
            .bind("itemCount", command.frame().size())
            .bind("contentHash", command.frameHash())
            .bind("actorId", command.actorId())
            .bind("now", at(command.now()))
            .fetch().rowsUpdated().filter(count -> count == 1).then();
    }

    private Mono<Void> insertScreeningRevisionItem(
        FreezeFrame command,
        FrameUnit unit,
        int ordinal
    ) {
        UUID itemId = deterministicScreeningItemId(
            command.batchId(), unit.sourceRowId()
        );
        return database.sql("""
                INSERT INTO push_quality_dataset_revision_items (
                    revision_id, item_id, project_id, dataset_id,
                    ordinal, item_revision, item_name,
                    input_snapshot, oracle_snapshot, label_status
                ) VALUES (
                    :revisionId, :itemId, :projectId, :datasetId,
                    :ordinal, 1, :itemName,
                    :inputSnapshot, :oracleSnapshot, 'ADJUDICATED'
                )
                """)
            .bind("revisionId", command.screeningRevisionId())
            .bind("itemId", itemId)
            .bind("projectId", command.projectId())
            .bind("datasetId", command.screeningDatasetId())
            .bind("ordinal", ordinal)
            .bind("itemName", "Screening row " + ordinal)
            .bind("inputSnapshot", Json.of(write(screeningInput(unit))))
            .bind("oracleSnapshot", Json.of(write(Map.of(
                "overallVerdict", "REVIEW",
                "evaluatorExpectations", screeningExpectations(
                    command.evaluatorCode()
                )
            ))))
            .fetch().rowsUpdated().filter(count -> count == 1).then();
    }

    private static Map<String, Object> screeningInput(FrameUnit unit) {
        return Map.of(
            "title", "[SCREENING_CONTENT_REDACTED]",
            "body", "[SCREENING_CONTENT_REDACTED]",
            "locale", "und",
            "platform", "PUSH",
            "campaignType", "SCREENING",
            "id", unit.sourceRowId().toString(),
            "sourceRunId", unit.sourceRunId(),
            "encryptedArtifactLocator", unit.encryptedArtifactLocator()
        );
    }

    private static Map<String, Object> screeningExpectations(
        String evaluatorCode
    ) {
        return Map.of(evaluatorCode, Map.of(
            "decision", "ABSTAIN",
            "findingCodes", List.of()
        ));
    }

    private Mono<Void> freezeFrameOnly(FreezeFrame command) {
        return database.sql("""
                UPDATE push_quality_annotation_batches
                   SET status = 'FRAME_FROZEN',
                       sampling_frame_snapshot = :frameSnapshot,
                       sampling_frame_hash = :frameHash,
                       sampling_seed = :samplingSeed,
                       aggregate_revision = aggregate_revision + 1,
                       updated_at = :now
                 WHERE id = :batchId
                   AND project_id = :projectId
                   AND evaluator_code = :evaluatorCode
                   AND status = 'DRAFT'
                """)
            .bind("frameSnapshot", Json.of(command.frameSnapshotJson()))
            .bind("frameHash", command.frameHash())
            .bind("samplingSeed", command.samplingSeed())
            .bind("now", at(command.now())).bind("batchId", command.batchId())
            .bind("projectId", command.projectId())
            .bind("evaluatorCode", command.evaluatorCode())
            .fetch().rowsUpdated()
            .filter(count -> count == 1)
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "ANNOTATION_BATCH_FREEZE_CAS_FAILED"
            )))
            .then();
    }

    private Mono<Void> insertFrameUnit(
        FreezeFrame command,
        FrameUnit unit,
        int ordinal
    ) {
        return database.sql("""
                INSERT INTO push_quality_annotation_frame_units (
                    id, batch_id, project_id, evaluator_code,
                    source_run_id, source_row_id, source_row_number,
                    origin_row_id, ordinal, frozen_input_hash, base_stratum,
                    sampling_unit_id, cluster_id,
                    encrypted_artifact_locator, created_at
                ) VALUES (
                    :id, :batchId, :projectId, :evaluatorCode,
                    :sourceRunId, :sourceRowId, :sourceRowNumber,
                    :originRowId, :ordinal, :frozenInputHash, :baseStratum,
                    :samplingUnitId, :clusterId, :artifactLocator, :now
                )
                """)
            .bind("id", deterministicFrameId(command.batchId(), unit.sourceRowId()))
            .bind("batchId", command.batchId()).bind("projectId", command.projectId())
            .bind("evaluatorCode", command.evaluatorCode())
            .bind("sourceRunId", unit.sourceRunId())
            .bind("sourceRowId", unit.sourceRowId())
            .bind("sourceRowNumber", unit.sourceRowNumber())
            .bind("originRowId", unit.originRowId()).bind("ordinal", ordinal)
            .bind("frozenInputHash", unit.frozenInputHash())
            .bind("baseStratum", unit.stratum())
            .bind("samplingUnitId", unit.samplingUnitId())
            .bind("clusterId", unit.clusterId())
            .bind("artifactLocator", unit.encryptedArtifactLocator())
            .bind("now", at(command.now())).fetch().rowsUpdated().then();
    }

    private Mono<Boolean> validateScreeningRevision(FreezeFrame command) {
        return database.sql("""
                SELECT count(*) = revision.item_count
                       AND count(item.item_id) = count(*)
                       AND count(DISTINCT item.item_id) = count(*) AS valid
                  FROM push_quality_annotation_frame_units frame
                  JOIN push_quality_dataset_revisions revision
                    ON revision.id = :revisionId
                   AND revision.project_id = frame.project_id
                   AND revision.dataset_id = :datasetId
                  LEFT JOIN push_quality_dataset_revision_items item
                    ON item.revision_id = revision.id
                    AND item.input_snapshot ->> 'id' = frame.source_row_id::TEXT
                 WHERE frame.batch_id = :batchId
                   AND frame.project_id = :projectId
                 GROUP BY revision.item_count
                """)
            .bind("revisionId", command.screeningRevisionId())
            .bind("datasetId", command.screeningDatasetId())
            .bind("batchId", command.batchId())
            .bind("projectId", command.projectId())
            .map((row, ignored) -> Boolean.TRUE.equals(
                row.get("valid", Boolean.class)
            )).one().defaultIfEmpty(false);
    }

    private Mono<Void> insertScreeningSlot(
        FreezeFrame command,
        ScreeningSlotSpec slot
    ) {
        return database.sql("""
                INSERT INTO push_quality_annotation_screening_slots (
                    id, batch_id, project_id, evaluator_code, side,
                    dataset_id, dataset_revision_id, profile_publication_id,
                    evaluator_version_id, evaluator_version_number,
                    artifact_digest, request_fingerprint,
                    idempotency_key_hash, status, lease_owner,
                    fencing_token, aggregate_revision, attempt,
                    created_at, updated_at
                ) VALUES (
                    :id, :batchId, :projectId, :evaluatorCode, :side,
                    :datasetId, :revisionId, :publicationId,
                    :versionId, :versionNumber, :artifactDigest,
                    :requestFingerprint, :idempotencyKeyHash, 'RESERVED',
                    :actorId, 0, 1, 1, :now, :now
                )
                """)
            .bind("id", deterministicScreeningSlotId(command.batchId(), slot.side()))
            .bind("batchId", command.batchId()).bind("projectId", command.projectId())
            .bind("evaluatorCode", command.evaluatorCode()).bind("side", slot.side())
            .bind("datasetId", command.screeningDatasetId())
            .bind("revisionId", command.screeningRevisionId())
            .bind("publicationId", command.profilePublicationId())
            .bind("versionId", slot.version().versionId())
            .bind("versionNumber", slot.version().versionNumber())
            .bind("artifactDigest", slot.version().artifactDigest())
            .bind("requestFingerprint", slot.requestFingerprint())
            .bind("idempotencyKeyHash", slot.idempotencyKeyHash())
            .bind("actorId", command.actorId()).bind("now", at(command.now()))
            .fetch().rowsUpdated().then();
    }

    @Override
    public Flux<ScreeningSlot> screeningSlots(UUID projectId, UUID batchId) {
        return database.sql("""
                SELECT slot.id, slot.batch_id, slot.project_id,
                       slot.evaluator_code, slot.side, slot.dataset_id,
                       slot.dataset_revision_id, slot.profile_publication_id,
                       slot.evaluator_version_id,
                       slot.evaluator_version_number, slot.artifact_digest,
                       version.created_by, slot.request_fingerprint,
                       slot.idempotency_key_hash, slot.status,
                       slot.test_run_id, slot.lease_owner,
                       slot.fencing_token, slot.aggregate_revision,
                       slot.attempt, slot.failure_code
                  FROM push_quality_annotation_screening_slots slot
                  JOIN push_evaluator_template_versions version
                    ON version.id = slot.evaluator_version_id
                   AND version.evaluator_code = slot.evaluator_code
                 WHERE slot.project_id = :projectId
                   AND slot.batch_id = :batchId
                 ORDER BY slot.side, slot.id
                """)
            .bind("projectId", projectId).bind("batchId", batchId)
            .map((row, ignored) -> screeningSlot(row)).all();
    }

    private Mono<ScreeningSlot> findScreeningSlot(UUID slotId) {
        return database.sql("""
                SELECT slot.id, slot.batch_id, slot.project_id,
                       slot.evaluator_code, slot.side, slot.dataset_id,
                       slot.dataset_revision_id, slot.profile_publication_id,
                       slot.evaluator_version_id,
                       slot.evaluator_version_number, slot.artifact_digest,
                       version.created_by, slot.request_fingerprint,
                       slot.idempotency_key_hash, slot.status,
                       slot.test_run_id, slot.lease_owner,
                       slot.fencing_token, slot.aggregate_revision,
                       slot.attempt, slot.failure_code
                  FROM push_quality_annotation_screening_slots slot
                  JOIN push_evaluator_template_versions version
                    ON version.id = slot.evaluator_version_id
                   AND version.evaluator_code = slot.evaluator_code
                 WHERE slot.id = :slotId
                """)
            .bind("slotId", slotId)
            .map((row, ignored) -> screeningSlot(row)).one();
    }

    private ScreeningSlot screeningSlot(Row row) {
        return new ScreeningSlot(
            required(row, "id", UUID.class),
            required(row, "batch_id", UUID.class),
            required(row, "project_id", UUID.class),
            required(row, "evaluator_code", String.class),
            required(row, "side", String.class),
            required(row, "dataset_id", UUID.class),
            required(row, "dataset_revision_id", UUID.class),
            required(row, "profile_publication_id", UUID.class),
            new com.svedentsov.qa.pushquality.evaluatorquality.domain
                .PushEvaluatorQualityContracts.EvaluatorVersionRef(
                    required(row, "evaluator_version_id", UUID.class),
                    required(row, "evaluator_version_number", Integer.class),
                    required(row, "artifact_digest", String.class),
                    required(row, "created_by", String.class)
                ),
            required(row, "request_fingerprint", String.class),
            required(row, "idempotency_key_hash", String.class),
            required(row, "status", String.class),
            row.get("test_run_id", UUID.class),
            row.get("lease_owner", String.class),
            required(row, "fencing_token", Long.class),
            required(row, "aggregate_revision", Long.class),
            required(row, "attempt", Integer.class),
            row.get("failure_code", String.class)
        );
    }

    @Override
    public Mono<ScreeningSlot> bindScreeningRun(BindScreeningRun command) {
        return transactions.transactional(database.sql("""
                UPDATE push_quality_annotation_screening_slots
                   SET status = 'QUEUED', test_run_id = :testRunId,
                       fencing_token = fencing_token + 1,
                       aggregate_revision = aggregate_revision + 1,
                       updated_at = :now
                 WHERE id = :slotId
                   AND project_id = :projectId
                   AND batch_id = :batchId
                   AND status = 'RESERVED'
                   AND aggregate_revision = :expectedRevision
                   AND fencing_token = :expectedFencingToken
                RETURNING id
                """)
            .bind("testRunId", command.testRunId()).bind("now", at(command.now()))
            .bind("slotId", command.slotId()).bind("projectId", command.projectId())
            .bind("batchId", command.batchId())
            .bind("expectedRevision", command.expectedRevision())
            .bind("expectedFencingToken", command.expectedFencingToken())
            .map((row, ignored) -> required(row, "id", UUID.class)).one()
            .flatMap(this::findScreeningSlot));
    }

    @Override
    public Mono<Batch> refreshScreening(
        UUID projectId,
        UUID batchId,
        Instant now
    ) {
        return transactions.transactional(Mono.defer(() ->
            failTerminalScreeningRuns(projectId, batchId, now)
                .then(markScreeningRunning(projectId, batchId, now))
                .then(markScreeningCompleted(projectId, batchId, now))
                .then(find(projectId, batchId))
        ));
    }

    private Mono<Void> failTerminalScreeningRuns(
        UUID projectId, UUID batchId, Instant now
    ) {
        return database.sql("""
                UPDATE push_quality_annotation_screening_slots slot
                   SET status = 'FAILED',
                       failure_code = COALESCE(
                           run.failure_code,
                           CASE WHEN run.status = 'PARTIAL'
                                THEN 'SCREENING_RUN_PARTIAL'
                                ELSE 'SCREENING_RUN_FAILED' END
                       ),
                       fencing_token = slot.fencing_token + 1,
                       aggregate_revision = slot.aggregate_revision + 1,
                       updated_at = :now
                  FROM push_quality_dataset_test_runs run
                 WHERE slot.test_run_id = run.id
                   AND slot.project_id = :projectId
                   AND slot.batch_id = :batchId
                   AND slot.status IN ('QUEUED', 'RUNNING')
                   AND run.status IN ('PARTIAL', 'FAILED')
                """)
            .bind("now", at(now)).bind("projectId", projectId)
            .bind("batchId", batchId).fetch().rowsUpdated().then();
    }

    private Mono<Void> markScreeningRunning(
        UUID projectId, UUID batchId, Instant now
    ) {
        return database.sql("""
                UPDATE push_quality_annotation_screening_slots slot
                   SET status = 'RUNNING',
                       fencing_token = slot.fencing_token + 1,
                       aggregate_revision = slot.aggregate_revision + 1,
                       updated_at = :now
                  FROM push_quality_dataset_test_runs run
                 WHERE slot.test_run_id = run.id
                   AND slot.project_id = :projectId
                   AND slot.batch_id = :batchId
                   AND slot.status = 'QUEUED'
                   AND run.status IN ('RUNNING', 'COMPLETED')
                """)
            .bind("now", at(now)).bind("projectId", projectId)
            .bind("batchId", batchId).fetch().rowsUpdated().then();
    }

    private Mono<Void> markScreeningCompleted(
        UUID projectId, UUID batchId, Instant now
    ) {
        return database.sql("""
                UPDATE push_quality_annotation_screening_slots slot
                   SET status = 'COMPLETED', failure_code = NULL,
                       fencing_token = slot.fencing_token + 1,
                       aggregate_revision = slot.aggregate_revision + 1,
                       updated_at = :now
                  FROM push_quality_dataset_test_runs run
                 WHERE slot.test_run_id = run.id
                   AND slot.project_id = :projectId
                   AND slot.batch_id = :batchId
                   AND slot.status = 'RUNNING'
                   AND run.status = 'COMPLETED'
                """)
            .bind("now", at(now)).bind("projectId", projectId)
            .bind("batchId", batchId).fetch().rowsUpdated().then();
    }

    @Override
    public Flux<FrameUnit> loadScreenedFrame(UUID projectId, UUID batchId) {
        return database.sql("""
                SELECT frame.source_run_id, frame.source_row_id,
                       frame.source_row_number, frame.origin_row_id,
                       frame.frozen_input_hash,
                       frame.base_stratum || '|candidate=' || COALESCE(
                           candidate_item.prediction
                               -> frame.evaluator_code ->> 'decision',
                           candidate_item.status, 'MISSING'
                       ) || '|baseline=' || COALESCE(
                           baseline_item.prediction
                               -> frame.evaluator_code ->> 'decision',
                           CASE WHEN baseline_slot.id IS NULL
                                THEN 'NONE' ELSE baseline_item.status END,
                           'MISSING'
                       ) AS stratum,
                       frame.sampling_unit_id, frame.cluster_id,
                       frame.encrypted_artifact_locator
                  FROM push_quality_annotation_frame_units frame
                  JOIN push_quality_annotation_screening_slots candidate_slot
                    ON candidate_slot.batch_id = frame.batch_id
                   AND candidate_slot.side = 'CANDIDATE'
                   AND candidate_slot.status = 'COMPLETED'
                  JOIN push_quality_dataset_revision_items candidate_revision_item
                     ON candidate_revision_item.revision_id =
                        candidate_slot.dataset_revision_id
                    AND candidate_revision_item.input_snapshot ->> 'id' =
                        frame.source_row_id::TEXT
                  JOIN push_quality_dataset_test_run_items candidate_item
                    ON candidate_item.run_id = candidate_slot.test_run_id
                    AND candidate_item.revision_item_id = candidate_revision_item.item_id
                  LEFT JOIN push_quality_annotation_screening_slots baseline_slot
                    ON baseline_slot.batch_id = frame.batch_id
                   AND baseline_slot.side = 'BASELINE'
                   AND baseline_slot.status = 'COMPLETED'
                  LEFT JOIN push_quality_dataset_revision_items baseline_revision_item
                     ON baseline_revision_item.revision_id =
                        baseline_slot.dataset_revision_id
                    AND baseline_revision_item.input_snapshot ->> 'id' =
                        frame.source_row_id::TEXT
                  LEFT JOIN push_quality_dataset_test_run_items baseline_item
                    ON baseline_item.run_id = baseline_slot.test_run_id
                    AND baseline_item.revision_item_id = baseline_revision_item.item_id
                 WHERE frame.project_id = :projectId
                   AND frame.batch_id = :batchId
                   AND NOT EXISTS (
                       SELECT 1
                         FROM push_quality_annotation_screening_slots pending
                        WHERE pending.batch_id = frame.batch_id
                          AND pending.status <> 'COMPLETED'
                   )
                 ORDER BY frame.ordinal, frame.id
                """)
            .bind("projectId", projectId).bind("batchId", batchId)
            .map((row, ignored) -> new FrameUnit(
                required(row, "source_run_id", UUID.class),
                required(row, "source_row_id", UUID.class),
                required(row, "source_row_number", Integer.class),
                required(row, "origin_row_id", UUID.class),
                required(row, "frozen_input_hash", String.class),
                required(row, "stratum", String.class),
                required(row, "sampling_unit_id", String.class),
                required(row, "cluster_id", String.class),
                required(row, "encrypted_artifact_locator", String.class)
            )).all();
    }

    @Override
    public Mono<Batch> selectSample(SelectSample command) {
        return transactions.transactional(Mono.defer(() ->
            lockCommand(command.projectId(), command.actorId(),
                command.idempotencyKeyHash(), 748)
                .then(findReceipt(
                    command.projectId(), command.actorId(),
                    "ANNOTATION_SAMPLE_SELECT", command.idempotencyKeyHash()
                ))
                .map(Optional::of).defaultIfEmpty(Optional.empty())
                .flatMap(receipt -> {
                    if (receipt.isPresent()) {
                        return receipt.get().requestHash().equals(command.requestHash())
                            ? find(command.projectId(), receipt.get().resourceId())
                            : Mono.empty();
                    }
                    return findBatch(command.projectId(), command.batchId(), true)
                        .filter(batch -> batch.status() == AnnotationBatchStatus.SCREENING)
                        .flatMap(batch -> screeningReady(
                                command.projectId(), command.batchId()
                            ).filter(Boolean::booleanValue)
                            .then(advanceBatch(
                                command.projectId(), command.batchId(),
                                "SCREENING", "SAMPLING", command.now()
                            ))
                            .thenMany(Flux.fromIterable(command.selected())
                                .concatMap(unit -> insertUnit(
                                    command.projectId(), command.batchId(),
                                    command.evaluatorCode(), unit, command.now()
                                )))
                            .then(completeSampling(command))
                            .then(find(command.projectId(), command.batchId()))
                            .flatMap(result -> insertReceipt(
                                    command.projectId(), command.actorId(),
                                    "ANNOTATION_SAMPLE_SELECT",
                                    command.idempotencyKeyHash(),
                                    command.requestHash(), result.id(),
                                    command.correlationId(), command.now(),
                                    java.util.Map.of(
                                        "batchId", result.id(),
                                        "selectedSize", result.selectedSize()
                                    )
                                ).thenReturn(result)));
                })
        ));
    }

    private Mono<Boolean> screeningReady(UUID projectId, UUID batchId) {
        return database.sql("""
                SELECT count(*) > 0
                       AND bool_and(status = 'COMPLETED') AS ready
                  FROM push_quality_annotation_screening_slots
                 WHERE project_id = :projectId AND batch_id = :batchId
                """)
            .bind("projectId", projectId).bind("batchId", batchId)
            .map((row, ignored) -> Boolean.TRUE.equals(
                row.get("ready", Boolean.class)
            )).one();
    }

    private Mono<Void> completeSampling(SelectSample command) {
        return database.sql("""
                UPDATE push_quality_annotation_batches
                   SET status = 'LABELING',
                       selected_sample_manifest = :sampleManifest,
                       selected_sample_hash = :sampleHash,
                       sampling_design_digest = :designDigest,
                       selected_size = :selectedSize,
                       adjudicated_size = 0,
                       remaining_labels = :selectedSize,
                       aggregate_revision = aggregate_revision + 1,
                       updated_at = :now
                 WHERE id = :batchId
                   AND project_id = :projectId
                   AND status = 'SAMPLING'
                """)
            .bind("sampleManifest", Json.of(command.sampleManifestJson()))
            .bind("sampleHash", command.sampleHash())
            .bind("designDigest", command.designDigest())
            .bind("selectedSize", command.selected().size())
            .bind("now", at(command.now())).bind("batchId", command.batchId())
            .bind("projectId", command.projectId())
            .fetch().rowsUpdated().filter(count -> count == 1).then();
    }

    private Mono<Void> advanceBatch(
        UUID projectId, UUID batchId, String from, String to, Instant now
    ) {
        return database.sql("""
                UPDATE push_quality_annotation_batches
                   SET status = :to,
                       aggregate_revision = aggregate_revision + 1,
                       updated_at = :now
                 WHERE id = :batchId
                   AND project_id = :projectId
                   AND status = :from
                """)
            .bind("to", to).bind("now", at(now)).bind("batchId", batchId)
            .bind("projectId", projectId).bind("from", from)
            .fetch().rowsUpdated().filter(count -> count == 1).then();
    }

    private Mono<Batch> insertBatch(CreateBatch command) {
        return database.sql("""
                INSERT INTO push_quality_annotation_batches (
                    id, project_id, evaluator_code, policy_version_id,
                    pilot_snapshot_id,
                    source_type, status, target_size, selected_size,
                    adjudicated_size, remaining_labels,
                    retention_policy_version, pilot_snapshot, pilot_hash,
                    sample_size_method, sample_size_calculated_at,
                    raw_content_retention_until, retention_hold_active,
                    aggregate_revision,
                    created_by, created_at, updated_at
                )
                SELECT :id, pilot.project_id, pilot.evaluator_code,
                       pilot.policy_version_id, pilot.id,
                       'PRODUCTION_MONITORING', 'DRAFT', pilot.target_size,
                       0, 0, pilot.target_size, :retentionPolicyVersion,
                       pilot.ready_snapshot, pilot.snapshot_hash,
                       pilot.sample_size_method, pilot.ready_at,
                       :rawContentRetentionUntil, TRUE,
                       1, :actorId, :now, :now
                  FROM push_evaluator_quality_annotation_pilots pilot
                 WHERE pilot.id = :pilotSnapshotId
                   AND pilot.project_id = :projectId
                   AND pilot.evaluator_code = :evaluatorCode
                   AND pilot.status = 'READY'
                   AND pilot.ready_snapshot IS NOT NULL
                   AND pilot.snapshot_hash IS NOT NULL
                   AND pilot.sample_size_method IS NOT NULL
                   AND pilot.target_size IS NOT NULL
                   AND pilot.ready_at IS NOT NULL
                RETURNING id
                """)
            .bind("id", command.id())
            .bind("projectId", command.projectId())
            .bind("evaluatorCode", command.evaluatorCode())
            .bind("pilotSnapshotId", command.pilotSnapshotId())
            .bind("retentionPolicyVersion", command.retentionPolicyVersion())
            .bind("rawContentRetentionUntil", at(
                command.rawContentRetentionUntil()
            ))
            .bind("actorId", command.actorId())
            .bind("now", at(command.now()))
            .map((row, ignored) -> required(row, "id", UUID.class))
            .one()
            .flatMap(id -> find(command.projectId(), id));
    }

    private Mono<Void> insertUnit(
        UUID projectId,
        UUID batchId,
        String evaluatorCode,
        SelectedUnit selected,
        Instant now
    ) {
        FrameUnit unit = selected.unit();
        return database.sql("""
                INSERT INTO push_quality_annotation_units (
                    id, batch_id, project_id, evaluator_code,
                    source_run_id, source_row_id, source_row_number,
                    ordinal, frozen_input_hash, stratum,
                    inclusion_probability, sampling_unit_id, cluster_id,
                    sampling_stage, assignment_state, created_at
                ) VALUES (
                    :id, :batchId, :projectId, :evaluatorCode,
                    :sourceRunId, :sourceRowId, :sourceRowNumber,
                    :ordinal, :frozenInputHash, :stratum,
                    :inclusionProbability, :samplingUnitId, :clusterId,
                    1, 'AVAILABLE', :now
                )
                """)
            .bind("id", deterministicUnitId(batchId, unit.sourceRowId()))
            .bind("batchId", batchId)
            .bind("projectId", projectId)
            .bind("evaluatorCode", evaluatorCode)
            .bind("sourceRunId", unit.sourceRunId())
            .bind("sourceRowId", unit.sourceRowId())
            .bind("sourceRowNumber", unit.sourceRowNumber())
            .bind("ordinal", selected.ordinal())
            .bind("frozenInputHash", unit.frozenInputHash())
            .bind("stratum", unit.stratum())
            .bind("inclusionProbability", java.math.BigDecimal.valueOf(
                selected.inclusionProbability()
            ))
            .bind("samplingUnitId", unit.samplingUnitId())
            .bind("clusterId", unit.clusterId())
            .bind("now", at(now))
            .fetch().rowsUpdated().then();
    }

    private Mono<Batch> findBatch(UUID projectId, UUID batchId, boolean lock) {
        String suffix = lock ? " FOR UPDATE OF batch" : "";
        return database.sql(("""
                SELECT %s
                  FROM push_quality_annotation_batches batch
                  LEFT JOIN LATERAL (
                      SELECT count(*)::INTEGER AS selected_size,
                             count(*) FILTER (
                                 WHERE unit.assignment_state = 'ADJUDICATED'
                             )::INTEGER AS adjudicated_size,
                             count(*) FILTER (
                                 WHERE unit.assignment_state = 'DISAGREEMENT'
                             )::INTEGER AS disagreement_count
                        FROM push_quality_annotation_units unit
                       WHERE unit.batch_id = batch.id
                  ) stats ON TRUE
                 WHERE batch.project_id = :projectId
                   AND batch.id = :batchId
                """ + suffix).formatted(BATCH_COLUMNS))
            .bind("projectId", projectId)
            .bind("batchId", batchId)
            .map((row, ignored) -> batch(row))
            .one();
    }

    private Batch batch(Row row) {
        return new Batch(
            required(row, "id", UUID.class),
            required(row, "project_id", UUID.class),
            required(row, "evaluator_code", String.class),
            required(row, "policy_version_id", UUID.class),
            row.get("pilot_snapshot_id", UUID.class),
            row.get("golden_program_id", UUID.class),
            AnnotationBatchStatus.valueOf(required(row, "status", String.class)),
            row.get("target_size", Integer.class),
            required(row, "selected_size", Integer.class),
            required(row, "adjudicated_size", Integer.class),
            required(row, "disagreement_count", Integer.class),
            row.get("remaining_labels", Integer.class),
            required(row, "aggregate_revision", Long.class),
            row.get("published_dataset_id", UUID.class),
            row.get("published_revision_id", UUID.class),
            row.get("correction_of_batch_id", UUID.class),
            row.get("correction_of_dataset_id", UUID.class),
            row.get("correction_of_revision_id", UUID.class),
            row.get("correction_reason", String.class),
            row.get("sampling_seed", Long.class),
            row.get("pilot_hash", String.class),
            row.get("sample_size_method", String.class),
            row.get("retention_policy_version", String.class),
            instantNullable(row, "raw_content_retention_until"),
            Boolean.TRUE.equals(row.get("retention_hold_active", Boolean.class)),
            required(row, "created_by", String.class),
            instant(row, "created_at"), instant(row, "updated_at")
        );
    }

    private record Receipt(UUID resourceId, String requestHash) {
    }

    private Mono<Receipt> findReceipt(
        UUID projectId,
        String actorId,
        String commandType,
        String idempotencyKeyHash
    ) {
        return database.sql("""
                SELECT resource_id, request_hash
                  FROM push_evaluator_quality_command_receipts
                 WHERE project_id = :projectId
                   AND actor_id = :actorId
                   AND command_type = :commandType
                   AND idempotency_key_hash = :idempotencyKeyHash
                """)
            .bind("projectId", projectId).bind("actorId", actorId)
            .bind("commandType", commandType)
            .bind("idempotencyKeyHash", idempotencyKeyHash)
            .map((row, ignored) -> new Receipt(
                required(row, "resource_id", UUID.class),
                required(row, "request_hash", String.class)
            )).one();
    }

    private Mono<Void> insertReceipt(
        UUID projectId,
        String actorId,
        String commandType,
        String idempotencyKeyHash,
        String requestHash,
        UUID resourceId,
        UUID correlationId,
        Instant now,
        Object response
    ) {
        return database.sql("""
                INSERT INTO push_evaluator_quality_command_receipts (
                    id, project_id, actor_id, command_type,
                    idempotency_key_hash, request_hash, resource_id,
                    response_json, correlation_id, created_at
                ) VALUES (
                    :id, :projectId, :actorId, :commandType,
                    :idempotencyKeyHash, :requestHash, :resourceId,
                    :responseJson, :correlationId, :now
                )
                """)
            .bind("id", UUID.randomUUID()).bind("projectId", projectId)
            .bind("actorId", actorId).bind("commandType", commandType)
            .bind("idempotencyKeyHash", idempotencyKeyHash)
            .bind("requestHash", requestHash).bind("resourceId", resourceId)
            .bind("responseJson", Json.of(write(response)))
            .bind("correlationId", correlationId).bind("now", at(now))
            .fetch().rowsUpdated().then();
    }

    private Mono<Void> lockCommand(
        UUID projectId,
        String actorId,
        String key,
        long seed
    ) {
        return database.sql("""
                SELECT pg_advisory_xact_lock(hashtextextended(
                    'push-quality-annotation:' || :projectId::TEXT || ':'
                    || :actorId || ':' || :key,
                    :seed
                ))
                """)
            .bind("projectId", projectId).bind("actorId", actorId)
            .bind("key", key).bind("seed", seed)
            .fetch().rowsUpdated().then();
    }

    private static UUID deterministicUnitId(UUID batchId, UUID rowId) {
        return UUID.nameUUIDFromBytes(
            (batchId + ":" + rowId).getBytes(java.nio.charset.StandardCharsets.UTF_8)
        );
    }

    private static UUID deterministicFrameId(UUID batchId, UUID rowId) {
        return UUID.nameUUIDFromBytes(
            ("frame:" + batchId + ":" + rowId)
                .getBytes(java.nio.charset.StandardCharsets.UTF_8)
        );
    }

    private static UUID deterministicScreeningItemId(
        UUID batchId,
        UUID rowId
    ) {
        return UUID.nameUUIDFromBytes(
            ("screening-item:" + batchId + ":" + rowId)
                .getBytes(java.nio.charset.StandardCharsets.UTF_8)
        );
    }

    private static UUID deterministicScreeningSlotId(
        UUID batchId,
        String side
    ) {
        return UUID.nameUUIDFromBytes(
            ("screening-slot:" + batchId + ":" + side)
                .getBytes(java.nio.charset.StandardCharsets.UTF_8)
        );
    }

    private String write(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (Exception failure) {
            throw new IllegalArgumentException("Cannot encode annotation JSON", failure);
        }
    }

    private static OffsetDateTime at(Instant value) {
        return value.atOffset(ZoneOffset.UTC);
    }

    private static Instant instant(Row row, String column) {
        return required(row, column, OffsetDateTime.class).toInstant();
    }

    private static Instant instantNullable(Row row, String column) {
        OffsetDateTime value = row.get(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static <T> T required(Row row, String column, Class<T> type) {
        return Objects.requireNonNull(row.get(column, type), column);
    }

    @Override
    public Mono<Assignment> claim(ClaimAssignment command) {
        return transactions.transactional(Mono.defer(() ->
            expireStaleAssignments(command)
                .then(existingAssignment(command))
                .switchIfEmpty(Mono.defer(() -> insertAssignment(command)))
        ));
    }

    @Override
    public Flux<PrimaryVote> primaryVotesForAdjudication(
        UUID projectId,
        UUID unitId,
        UUID assignmentId,
        String actorId,
        Instant now
    ) {
        return database.sql("""
                WITH primary_votes AS MATERIALIZED (
                    SELECT vote.reviewer_role, vote.label, vote.rationale,
                           vote.submitted_at
                      FROM push_quality_annotation_votes vote
                      JOIN push_quality_annotation_assignments reviewer
                        ON reviewer.id = vote.assignment_id
                       AND reviewer.unit_id = vote.unit_id
                       AND reviewer.project_id = vote.project_id
                       AND reviewer.assignment_role = vote.reviewer_role
                       AND reviewer.status = 'SUBMITTED'
                     WHERE vote.project_id = :projectId
                       AND vote.unit_id = :unitId
                       AND vote.reviewer_role IN ('REVIEWER_A', 'REVIEWER_B')
                       AND vote.vote_revision = 1
                       AND vote.correction_of IS NULL
                       AND vote.rationale IS NOT NULL
                       AND btrim(vote.rationale) <> ''
                ), eligible AS MATERIALIZED (
                    SELECT 1
                      FROM push_quality_annotation_units unit
                      JOIN push_quality_annotation_assignments adjudicator
                        ON adjudicator.unit_id = unit.id
                       AND adjudicator.project_id = unit.project_id
                       AND adjudicator.batch_id = unit.batch_id
                       AND adjudicator.evaluator_code = unit.evaluator_code
                     WHERE unit.project_id = :projectId
                       AND unit.id = :unitId
                       AND unit.assignment_state = 'DISAGREEMENT'
                       AND adjudicator.id = :assignmentId
                       AND adjudicator.actor_id = :actorId
                       AND adjudicator.assignment_role = 'ADJUDICATOR'
                       AND adjudicator.status = 'CLAIMED'
                       AND adjudicator.lease_expires_at > :now
                       AND (SELECT count(*) FROM primary_votes) = 2
                       AND (SELECT count(DISTINCT reviewer_role)
                              FROM primary_votes) = 2
                       AND (SELECT count(DISTINCT label)
                              FROM primary_votes) = 2
                )
                SELECT vote.reviewer_role, vote.label, vote.rationale,
                       vote.submitted_at
                  FROM primary_votes vote
                  CROSS JOIN eligible
                 ORDER BY CASE vote.reviewer_role
                     WHEN 'REVIEWER_A' THEN 1
                     WHEN 'REVIEWER_B' THEN 2
                     ELSE 3
                 END
                """)
            .bind("projectId", projectId)
            .bind("unitId", unitId)
            .bind("assignmentId", assignmentId)
            .bind("actorId", actorId)
            .bind("now", at(now))
            .map((row, ignored) -> new PrimaryVote(
                AnnotationRole.valueOf(required(
                    row, "reviewer_role", String.class
                )),
                required(row, "label", String.class),
                required(row, "rationale", String.class),
                instant(row, "submitted_at")
            ))
            .all();
    }

    private Mono<Void> expireStaleAssignments(ClaimAssignment command) {
        return database.sql("""
                UPDATE push_quality_annotation_assignments
                   SET status = 'EXPIRED',
                       aggregate_revision = aggregate_revision + 1,
                       updated_at = :now
                 WHERE project_id = :projectId
                   AND batch_id = :batchId
                   AND status = 'CLAIMED'
                   AND lease_expires_at <= :now
                   AND (:adjudicator = FALSE
                        AND assignment_role IN ('REVIEWER_A','REVIEWER_B')
                        OR :adjudicator = TRUE
                        AND assignment_role = 'ADJUDICATOR')
                """)
            .bind("now", at(command.now()))
            .bind("projectId", command.projectId())
            .bind("batchId", command.batchId())
            .bind("adjudicator", command.adjudicator())
            .fetch().rowsUpdated().then();
    }

    private Mono<Assignment> existingAssignment(ClaimAssignment command) {
        return assignmentSelect("""
                 WHERE assignment.project_id = :projectId
                   AND assignment.batch_id = :batchId
                   AND assignment.actor_id = :actorId
                   AND assignment.status = 'CLAIMED'
                   AND assignment.lease_expires_at > :now
                   AND (:adjudicator = FALSE
                        AND assignment.assignment_role IN ('REVIEWER_A','REVIEWER_B')
                        OR :adjudicator = TRUE
                        AND assignment.assignment_role = 'ADJUDICATOR')
                 ORDER BY assignment.updated_at, assignment.id
                 LIMIT 1
                """)
            .bind("projectId", command.projectId())
            .bind("batchId", command.batchId())
            .bind("actorId", command.actorId())
            .bind("now", at(command.now()))
            .bind("adjudicator", command.adjudicator())
            .map((row, ignored) -> assignment(row))
            .one();
    }

    private Mono<Assignment> insertAssignment(ClaimAssignment command) {
        return insertAssignment(command, 0);
    }

    private Mono<Assignment> insertAssignment(
        ClaimAssignment command,
        int conflictRetries
    ) {
        String eligibility = command.adjudicator() ? """
                   AND batch.status = 'ADJUDICATING'
                   AND unit.assignment_state = 'DISAGREEMENT'
                   AND adjudicator.id IS NULL
                   AND reviewer_a.actor_id <> :actorId
                   AND reviewer_b.actor_id <> :actorId
                """ : """
                   AND batch.status IN ('LABELING', 'ADJUDICATING')
                   AND unit.assignment_state IN ('AVAILABLE', 'CLAIMED')
                   AND adjudicator.id IS NULL
                   AND (
                       reviewer_a.id IS NULL
                       OR reviewer_b.id IS NULL
                          AND reviewer_a.actor_id <> :actorId
                   )
                """;
        String role = command.adjudicator()
            ? "'ADJUDICATOR'"
            : "CASE WHEN reviewer_a.id IS NULL THEN 'REVIEWER_A' ELSE 'REVIEWER_B' END";
        String sql = """
            WITH candidate AS MATERIALIZED (
                SELECT unit.id AS unit_id, unit.assignment_state,
                       %s AS assignment_role
                  FROM push_quality_annotation_units unit
                  JOIN push_quality_annotation_batches batch
                    ON batch.id = unit.batch_id
                   AND batch.project_id = unit.project_id
                  LEFT JOIN push_quality_annotation_assignments reviewer_a
                    ON reviewer_a.unit_id = unit.id
                   AND reviewer_a.assignment_role = 'REVIEWER_A'
                   AND reviewer_a.status IN ('CLAIMED', 'SUBMITTED')
                  LEFT JOIN push_quality_annotation_assignments reviewer_b
                    ON reviewer_b.unit_id = unit.id
                   AND reviewer_b.assignment_role = 'REVIEWER_B'
                   AND reviewer_b.status IN ('CLAIMED', 'SUBMITTED')
                  LEFT JOIN push_quality_annotation_assignments adjudicator
                    ON adjudicator.unit_id = unit.id
                   AND adjudicator.assignment_role = 'ADJUDICATOR'
                   AND adjudicator.status IN ('CLAIMED', 'SUBMITTED')
                  WHERE unit.project_id = :projectId
                    AND unit.batch_id = :batchId
                    AND (
                        batch.source_type <> 'GOLDEN_HELD_OUT'
                        OR EXISTS (
                            SELECT 1
                              FROM push_quality_golden_programs program
                              JOIN push_quality_golden_program_participants
                                   participant
                                ON participant.program_id = program.id
                               AND participant.project_id = program.project_id
                               AND participant.participant_user_id::TEXT = :actorId
                               AND participant.participant_role = %s
                               AND participant.revoked_at IS NULL
                              JOIN project_memberships membership
                                ON membership.id = participant.membership_id
                               AND membership.project_id = participant.project_id
                               AND membership.user_id =
                                   participant.participant_user_id
                               AND membership.revoked_at IS NULL
                             WHERE program.id = batch.golden_program_id
                               AND program.project_id = batch.project_id
                               AND program.status = 'LABELING'
                               AND push_quality_golden_role_allowed_v758(
                                   participant.participant_user_id,
                                   participant.participant_role
                               )
                        )
                    )
                    AND NOT EXISTS (
                       SELECT 1
                         FROM push_quality_annotation_assignments own
                        WHERE own.unit_id = unit.id
                          AND own.actor_id = :actorId
                   )
                   %s
                 ORDER BY unit.ordinal, unit.id
                 FOR UPDATE OF unit SKIP LOCKED
                 LIMIT 1
            ), moved_unit AS (
                UPDATE push_quality_annotation_units unit
                   SET assignment_state = 'CLAIMED'
                  FROM candidate
                 WHERE unit.id = candidate.unit_id
                   AND unit.assignment_state = 'AVAILABLE'
                RETURNING unit.id
            ), inserted AS (
                INSERT INTO push_quality_annotation_assignments (
                    id, unit_id, batch_id, project_id, evaluator_code,
                    actor_id, assignment_role, status, lease_token_hash,
                    aggregate_revision, claimed_at, lease_expires_at, attempt,
                    created_at, updated_at
                )
                SELECT :assignmentId, unit.id, unit.batch_id, unit.project_id,
                       unit.evaluator_code, :actorId, candidate.assignment_role,
                       'CLAIMED', :leaseTokenHash, 1, :now, :leaseExpiresAt,
                       COALESCE((
                           SELECT max(history.attempt) + 1
                             FROM push_quality_annotation_assignments history
                            WHERE history.unit_id = unit.id
                              AND history.assignment_role = candidate.assignment_role
                       ), 1),
                       :now, :now
                  FROM candidate
                  JOIN push_quality_annotation_units unit
                    ON unit.id = candidate.unit_id
                  LEFT JOIN moved_unit ON moved_unit.id = unit.id
                ON CONFLICT DO NOTHING
                RETURNING id
            )
            SELECT candidate.unit_id, inserted.id
              FROM candidate
              LEFT JOIN inserted ON TRUE
            """.formatted(role, role, eligibility);
        UUID id = UUID.randomUUID();
        return database.sql(sql)
            .bind("projectId", command.projectId())
            .bind("batchId", command.batchId())
            .bind("actorId", command.actorId())
            .bind("assignmentId", id)
            .bind("leaseTokenHash", command.leaseTokenHash())
            .bind("now", at(command.now()))
            .bind("leaseExpiresAt", at(command.now().plus(command.leaseDuration())))
            .map((row, ignored) -> Optional.ofNullable(
                row.get("id", UUID.class)
            ))
            .one()
            .flatMap(inserted -> inserted
                .map(this::findAssignment)
                .orElseGet(() -> conflictRetries >= CLAIM_CONFLICT_RETRY_LIMIT
                    ? Mono.empty()
                    : Mono.defer(() -> insertAssignment(
                        command, conflictRetries + 1
                    ))));
    }

    private DatabaseClient.GenericExecuteSpec assignmentSelect(String suffix) {
        return database.sql("""
                SELECT assignment.id AS assignment_id, assignment.unit_id,
                       assignment.batch_id, assignment.project_id,
                       assignment.evaluator_code, assignment.assignment_role,
                       assignment.aggregate_revision, assignment.actor_id,
                       unit.source_run_id, unit.source_row_id,
                       unit.golden_program_id, unit.golden_source_item_id,
                       unit.ordinal,
                       content.encrypted_artifact_locator,
                       assignment.lease_expires_at,
                       (
                           SELECT count(*)::INTEGER
                             FROM push_quality_annotation_assignments own_done
                            WHERE own_done.batch_id = assignment.batch_id
                              AND own_done.actor_id = assignment.actor_id
                              AND own_done.status = 'SUBMITTED'
                       ) AS completed_by_actor,
                       (
                           SELECT count(*)::INTEGER
                             FROM push_quality_annotation_units total_unit
                            WHERE total_unit.batch_id = assignment.batch_id
                       ) AS total_in_batch
                  FROM push_quality_annotation_assignments assignment
                  JOIN push_quality_annotation_units unit
                    ON unit.id = assignment.unit_id
                   AND unit.batch_id = assignment.batch_id
                   AND unit.project_id = assignment.project_id
                  JOIN LATERAL (
                      (
                          SELECT revision.encrypted_artifact_locator
                            FROM push_evaluation_rows source_row
                            JOIN push_content_revisions revision
                              ON revision.project_id = source_row.project_id
                             AND revision.origin_row_id = source_row.origin_row_id
                             AND revision.content_hash = source_row.content_hash
                           WHERE unit.golden_source_item_id IS NULL
                             AND source_row.id = unit.source_row_id
                             AND source_row.run_id = unit.source_run_id
                             AND source_row.project_id = unit.project_id
                             AND revision.content_visibility = 'AVAILABLE'
                           ORDER BY revision.created_at DESC, revision.id DESC
                           LIMIT 1
                      )
                      UNION ALL
                      SELECT source.encrypted_artifact_locator
                        FROM push_quality_golden_source_items source
                       WHERE unit.source_run_id IS NULL
                         AND source.id = unit.golden_source_item_id
                         AND source.program_id = unit.golden_program_id
                         AND source.project_id = unit.project_id
                         AND source.eligibility_status = 'ELIGIBLE'
                  ) content ON TRUE
                """ + suffix);
    }

    private Mono<Assignment> findAssignment(UUID assignmentId) {
        return assignmentSelect(" WHERE assignment.id = :assignmentId")
            .bind("assignmentId", assignmentId)
            .map((row, ignored) -> assignment(row)).one();
    }

    private Assignment assignment(Row row) {
        return new Assignment(
            required(row, "assignment_id", UUID.class),
            required(row, "unit_id", UUID.class),
            required(row, "batch_id", UUID.class),
            required(row, "project_id", UUID.class),
            required(row, "evaluator_code", String.class),
            AnnotationRole.valueOf(required(row, "assignment_role", String.class)),
            required(row, "aggregate_revision", Long.class),
            required(row, "actor_id", String.class),
            row.get("source_run_id", UUID.class),
            row.get("source_row_id", UUID.class),
            row.get("golden_program_id", UUID.class),
            row.get("golden_source_item_id", UUID.class),
            required(row, "ordinal", Integer.class),
            required(row, "encrypted_artifact_locator", String.class),
            instant(row, "lease_expires_at"),
            required(row, "completed_by_actor", Integer.class),
            required(row, "total_in_batch", Integer.class)
        );
    }

    @Override
    public Mono<VoteResult> submit(SubmitVote command) {
        return transactions.transactional(Mono.defer(() ->
            lockCommand(command.projectId(), command.actorId(),
                command.idempotencyKeyHash(), 741)
                .then(findReceipt(
                    command.projectId(), command.actorId(),
                    command.adjudication()
                        ? "ANNOTATION_ADJUDICATE" : "ANNOTATION_VOTE",
                    command.idempotencyKeyHash()
                ))
                .map(Optional::of).defaultIfEmpty(Optional.empty())
                .flatMap(receipt -> {
                    if (receipt.isPresent()) {
                        return receipt.get().requestHash().equals(command.requestHash())
                            ? findVoteResult(receipt.get().resourceId())
                            : Mono.empty();
                    }
                    return lockAssignment(command)
                        .flatMap(assignment -> {
                            UUID voteId = UUID.randomUUID();
                            return insertVote(command, assignment, voteId)
                                .then(completeAssignment(command, assignment))
                                .then(advanceUnit(command, assignment))
                                .then(reconcileBatch(
                                    assignment.batchId(), command.projectId(),
                                    command.now()
                                ))
                                .then(findVoteResult(voteId))
                                .flatMap(result -> insertReceipt(
                                        command.projectId(), command.actorId(),
                                        command.adjudication()
                                            ? "ANNOTATION_ADJUDICATE"
                                            : "ANNOTATION_VOTE",
                                        command.idempotencyKeyHash(),
                                        command.requestHash(), voteId,
                                        command.correlationId(), command.now(),
                                        java.util.Map.of(
                                            "voteId", voteId,
                                            "unitId", command.unitId()
                                        )
                                    ).thenReturn(result));
                        });
                })
        ));
    }

    private record LockedAssignment(
        UUID id,
        UUID unitId,
        UUID batchId,
        UUID projectId,
        String evaluatorCode,
        String actorId,
        AnnotationRole role,
        long aggregateRevision
    ) {
    }

    private Mono<LockedAssignment> lockAssignment(SubmitVote command) {
        return database.sql("""
                SELECT assignment.id, assignment.unit_id, assignment.batch_id,
                       assignment.project_id, assignment.evaluator_code,
                       assignment.actor_id, assignment.assignment_role,
                       assignment.aggregate_revision
                  FROM push_quality_annotation_assignments assignment
                 WHERE assignment.project_id = :projectId
                   AND assignment.unit_id = :unitId
                   AND assignment.actor_id = :actorId
                   AND assignment.status = 'CLAIMED'
                   AND assignment.aggregate_revision = :expectedRevision
                    AND assignment.lease_token_hash = :leaseTokenHash
                    AND assignment.lease_expires_at > :now
                    AND (
                        EXISTS (
                            SELECT 1
                              FROM push_quality_annotation_batches batch
                             WHERE batch.id = assignment.batch_id
                               AND batch.project_id = assignment.project_id
                               AND batch.source_type <> 'GOLDEN_HELD_OUT'
                        )
                        OR EXISTS (
                            SELECT 1
                              FROM push_quality_annotation_batches batch
                              JOIN push_quality_golden_programs program
                                ON program.id = batch.golden_program_id
                               AND program.project_id = batch.project_id
                               AND program.status = 'LABELING'
                              JOIN push_quality_golden_program_participants
                                   participant
                                ON participant.program_id = program.id
                               AND participant.project_id = program.project_id
                               AND participant.participant_user_id::TEXT =
                                   assignment.actor_id
                               AND participant.participant_role =
                                   assignment.assignment_role
                               AND participant.revoked_at IS NULL
                              JOIN project_memberships membership
                                ON membership.id = participant.membership_id
                               AND membership.project_id = participant.project_id
                               AND membership.user_id =
                                   participant.participant_user_id
                               AND membership.revoked_at IS NULL
                             WHERE batch.id = assignment.batch_id
                               AND batch.project_id = assignment.project_id
                               AND batch.source_type = 'GOLDEN_HELD_OUT'
                               AND push_quality_golden_role_allowed_v758(
                                   participant.participant_user_id,
                                   participant.participant_role
                               )
                        )
                    )
                    AND (:adjudication = FALSE
                        AND assignment.assignment_role IN ('REVIEWER_A','REVIEWER_B')
                        OR :adjudication = TRUE
                        AND assignment.assignment_role = 'ADJUDICATOR'
                        AND EXISTS (
                            SELECT 1
                              FROM push_quality_annotation_units unit
                             WHERE unit.id = assignment.unit_id
                               AND unit.project_id = assignment.project_id
                               AND unit.assignment_state = 'DISAGREEMENT'
                        )
                        AND 2 = (
                            SELECT count(*)
                              FROM push_quality_annotation_votes primary_vote
                              JOIN push_quality_annotation_assignments reviewer
                                ON reviewer.id = primary_vote.assignment_id
                               AND reviewer.status = 'SUBMITTED'
                               AND reviewer.assignment_role
                                   = primary_vote.reviewer_role
                             WHERE primary_vote.unit_id = assignment.unit_id
                               AND primary_vote.project_id = assignment.project_id
                               AND primary_vote.reviewer_role IN (
                                   'REVIEWER_A', 'REVIEWER_B'
                               )
                               AND primary_vote.vote_revision = 1
                               AND primary_vote.correction_of IS NULL
                               AND primary_vote.rationale IS NOT NULL
                               AND btrim(primary_vote.rationale) <> ''
                        )
                        AND 2 = (
                            SELECT count(DISTINCT primary_vote.reviewer_role)
                              FROM push_quality_annotation_votes primary_vote
                             WHERE primary_vote.unit_id = assignment.unit_id
                               AND primary_vote.project_id = assignment.project_id
                               AND primary_vote.reviewer_role IN (
                                   'REVIEWER_A', 'REVIEWER_B'
                               )
                               AND primary_vote.vote_revision = 1
                               AND primary_vote.correction_of IS NULL
                        )
                        AND 2 = (
                            SELECT count(DISTINCT primary_vote.label)
                              FROM push_quality_annotation_votes primary_vote
                             WHERE primary_vote.unit_id = assignment.unit_id
                               AND primary_vote.project_id = assignment.project_id
                               AND primary_vote.reviewer_role IN (
                                   'REVIEWER_A', 'REVIEWER_B'
                               )
                               AND primary_vote.vote_revision = 1
                               AND primary_vote.correction_of IS NULL
                        ))
                 FOR UPDATE
                """)
            .bind("projectId", command.projectId())
            .bind("unitId", command.unitId())
            .bind("actorId", command.actorId())
            .bind("expectedRevision", command.expectedAssignmentRevision())
            .bind("leaseTokenHash", command.leaseTokenHash())
            .bind("now", at(command.now()))
            .bind("adjudication", command.adjudication())
            .map((row, ignored) -> new LockedAssignment(
                required(row, "id", UUID.class),
                required(row, "unit_id", UUID.class),
                required(row, "batch_id", UUID.class),
                required(row, "project_id", UUID.class),
                required(row, "evaluator_code", String.class),
                required(row, "actor_id", String.class),
                AnnotationRole.valueOf(required(
                    row, "assignment_role", String.class
                )),
                required(row, "aggregate_revision", Long.class)
            )).one();
    }

    private Mono<Void> insertVote(
        SubmitVote command,
        LockedAssignment assignment,
        UUID voteId
    ) {
        return database.sql("""
                INSERT INTO push_quality_annotation_votes (
                    id, assignment_id, unit_id, batch_id, project_id,
                    evaluator_code, reviewer_id, reviewer_role,
                    vote_revision, label, rationale, submitted_at
                ) VALUES (
                    :id, :assignmentId, :unitId, :batchId, :projectId,
                    :evaluatorCode, :reviewerId, :reviewerRole,
                    1, :label, :rationale, :submittedAt
                )
                """)
            .bind("id", voteId).bind("assignmentId", assignment.id())
            .bind("unitId", assignment.unitId())
            .bind("batchId", assignment.batchId())
            .bind("projectId", assignment.projectId())
            .bind("evaluatorCode", assignment.evaluatorCode())
            .bind("reviewerId", assignment.actorId())
            .bind("reviewerRole", assignment.role().name())
            .bind("label", command.label()).bind("rationale", command.rationale())
            .bind("submittedAt", at(command.now()))
            .fetch().rowsUpdated().then();
    }

    private Mono<Void> completeAssignment(
        SubmitVote command,
        LockedAssignment assignment
    ) {
        return database.sql("""
                UPDATE push_quality_annotation_assignments
                   SET status = 'SUBMITTED', submitted_at = :now,
                       aggregate_revision = aggregate_revision + 1,
                       updated_at = :now
                 WHERE id = :id
                   AND status = 'CLAIMED'
                   AND aggregate_revision = :expectedRevision
                """)
            .bind("now", at(command.now())).bind("id", assignment.id())
            .bind("expectedRevision", assignment.aggregateRevision())
            .fetch().rowsUpdated().filter(count -> count == 1).then();
    }

    private record ReviewerVotes(int count, int distinctLabels) {
    }

    private Mono<Void> advanceUnit(
        SubmitVote command,
        LockedAssignment assignment
    ) {
        if (assignment.role() == AnnotationRole.ADJUDICATOR) {
            return moveUnit(assignment.unitId(), "DISAGREEMENT", "ADJUDICATED");
        }
        return reviewerVotes(assignment.unitId())
            .flatMap(votes -> {
                if (votes.count() < 2) return Mono.empty();
                String target = votes.distinctLabels() == 1
                    ? "ADJUDICATED" : "DISAGREEMENT";
                return moveUnit(assignment.unitId(), "CLAIMED", "DOUBLE_SUBMITTED")
                    .then(moveUnit(
                        assignment.unitId(), "DOUBLE_SUBMITTED", target
                    ))
                    .then(target.equals("DISAGREEMENT")
                        ? moveBatchToAdjudicating(
                            assignment.batchId(), assignment.projectId(),
                            command.now()
                        ) : Mono.empty());
            });
    }

    private Mono<ReviewerVotes> reviewerVotes(UUID unitId) {
        return database.sql("""
                SELECT count(*)::INTEGER AS vote_count,
                       count(DISTINCT latest.label)::INTEGER AS distinct_labels
                  FROM (
                      SELECT DISTINCT ON (reviewer_role)
                             reviewer_role, label
                        FROM push_quality_annotation_votes
                       WHERE unit_id = :unitId
                         AND reviewer_role IN ('REVIEWER_A','REVIEWER_B')
                       ORDER BY reviewer_role, vote_revision DESC
                  ) latest
                """)
            .bind("unitId", unitId)
            .map((row, ignored) -> new ReviewerVotes(
                required(row, "vote_count", Integer.class),
                required(row, "distinct_labels", Integer.class)
            )).one();
    }

    private Mono<Void> moveUnit(UUID unitId, String from, String to) {
        return database.sql("""
                UPDATE push_quality_annotation_units
                   SET assignment_state = :to
                 WHERE id = :unitId
                   AND assignment_state = :from
                """)
            .bind("to", to).bind("unitId", unitId).bind("from", from)
            .fetch().rowsUpdated().filter(count -> count == 1).then();
    }

    private Mono<Void> moveBatchToAdjudicating(
        UUID batchId,
        UUID projectId,
        Instant now
    ) {
        return database.sql("""
                UPDATE push_quality_annotation_batches
                   SET status = 'ADJUDICATING',
                       aggregate_revision = aggregate_revision + 1,
                       updated_at = :now
                 WHERE id = :batchId
                   AND project_id = :projectId
                   AND status = 'LABELING'
                """)
            .bind("now", at(now)).bind("batchId", batchId)
            .bind("projectId", projectId)
            .fetch().rowsUpdated().then();
    }

    private Mono<Void> reconcileBatch(UUID batchId, UUID projectId, Instant now) {
        return database.sql("""
                WITH counts AS (
                    SELECT count(*)::INTEGER AS selected,
                           count(*) FILTER (
                               WHERE assignment_state = 'ADJUDICATED'
                           )::INTEGER AS adjudicated
                      FROM push_quality_annotation_units
                     WHERE batch_id = :batchId
                )
                UPDATE push_quality_annotation_batches batch
                   SET status = 'READY_TO_PUBLISH',
                       selected_size = counts.selected,
                       adjudicated_size = counts.adjudicated,
                       remaining_labels = 0,
                       aggregate_revision = batch.aggregate_revision + 1,
                       updated_at = :now
                  FROM counts
                 WHERE batch.id = :batchId
                   AND batch.project_id = :projectId
                   AND batch.status IN ('LABELING', 'ADJUDICATING')
                   AND counts.selected > 0
                   AND counts.selected = counts.adjudicated
                """)
            .bind("batchId", batchId).bind("projectId", projectId)
            .bind("now", at(now)).fetch().rowsUpdated().then();
    }

    private Mono<VoteResult> findVoteResult(UUID voteId) {
        return database.sql("""
                SELECT vote.id, vote.unit_id, vote.batch_id,
                       vote.reviewer_role, vote.label, vote.submitted_at,
                       unit.assignment_state, batch.status,
                       batch.aggregate_revision
                  FROM push_quality_annotation_votes vote
                  JOIN push_quality_annotation_units unit
                    ON unit.id = vote.unit_id
                  JOIN push_quality_annotation_batches batch
                    ON batch.id = vote.batch_id
                 WHERE vote.id = :voteId
                """)
            .bind("voteId", voteId)
            .map((row, ignored) -> new VoteResult(
                required(row, "id", UUID.class),
                required(row, "unit_id", UUID.class),
                required(row, "batch_id", UUID.class),
                AnnotationRole.valueOf(required(
                    row, "reviewer_role", String.class
                )),
                required(row, "label", String.class),
                required(row, "assignment_state", String.class),
                AnnotationBatchStatus.valueOf(required(row, "status", String.class)),
                required(row, "aggregate_revision", Long.class),
                instant(row, "submitted_at")
            )).one();
    }

    @Override
    public Flux<PublishableUnit> publishableUnits(
        UUID projectId,
        UUID batchId
    ) {
        return database.sql("""
                SELECT unit.id AS unit_id, unit.source_run_id,
                       unit.source_row_id, unit.ordinal,
                       content.encrypted_artifact_locator,
                       COALESCE(adjudicator.label, reviewer_a.label) AS label
                  FROM push_quality_annotation_units unit
                  JOIN push_quality_annotation_batches batch
                    ON batch.id = unit.batch_id
                   AND batch.project_id = unit.project_id
                  LEFT JOIN LATERAL (
                      SELECT vote.label
                        FROM push_quality_annotation_votes vote
                       WHERE vote.unit_id = unit.id
                         AND vote.reviewer_role = 'ADJUDICATOR'
                       ORDER BY vote.vote_revision DESC
                       LIMIT 1
                  ) adjudicator ON TRUE
                  LEFT JOIN LATERAL (
                      SELECT vote.label
                        FROM push_quality_annotation_votes vote
                       WHERE vote.unit_id = unit.id
                         AND vote.reviewer_role = 'REVIEWER_A'
                       ORDER BY vote.vote_revision DESC
                       LIMIT 1
                  ) reviewer_a ON TRUE
                  LEFT JOIN LATERAL (
                      SELECT vote.label
                        FROM push_quality_annotation_votes vote
                       WHERE vote.unit_id = unit.id
                         AND vote.reviewer_role = 'REVIEWER_B'
                       ORDER BY vote.vote_revision DESC
                       LIMIT 1
                  ) reviewer_b ON TRUE
                  JOIN LATERAL (
                      SELECT revision.encrypted_artifact_locator
                        FROM push_evaluation_rows source_row
                        JOIN push_content_revisions revision
                          ON revision.project_id = source_row.project_id
                         AND revision.origin_row_id = source_row.origin_row_id
                         AND revision.content_hash = source_row.content_hash
                       WHERE source_row.id = unit.source_row_id
                         AND source_row.run_id = unit.source_run_id
                         AND source_row.project_id = unit.project_id
                         AND revision.content_visibility = 'AVAILABLE'
                       ORDER BY revision.created_at DESC, revision.id DESC
                       LIMIT 1
                  ) content ON TRUE
                 WHERE unit.project_id = :projectId
                   AND unit.batch_id = :batchId
                   AND batch.status = 'READY_TO_PUBLISH'
                   AND unit.assignment_state = 'ADJUDICATED'
                   AND (
                       adjudicator.label IS NOT NULL
                       OR reviewer_a.label IS NOT NULL
                          AND reviewer_a.label = reviewer_b.label
                   )
                 ORDER BY unit.ordinal, unit.id
                """)
            .bind("projectId", projectId).bind("batchId", batchId)
            .map((row, ignored) -> new PublishableUnit(
                required(row, "unit_id", UUID.class),
                required(row, "source_run_id", UUID.class),
                required(row, "source_row_id", UUID.class),
                required(row, "ordinal", Integer.class),
                required(row, "encrypted_artifact_locator", String.class),
                required(row, "label", String.class)
            )).all();
    }

    @Override
    public Mono<Batch> publish(PublishRevision command) {
        return transactions.transactional(Mono.defer(() ->
            lockCommand(command.projectId(), command.actorId(),
                command.idempotencyKeyHash(), 742)
                .then(findReceipt(
                    command.projectId(), command.actorId(),
                    "ANNOTATION_BATCH_PUBLISH", command.idempotencyKeyHash()
                ))
                .map(Optional::of).defaultIfEmpty(Optional.empty())
                .flatMap(receipt -> {
                    if (receipt.isPresent()) {
                        return receipt.get().requestHash().equals(command.requestHash())
                            ? find(command.projectId(), receipt.get().resourceId())
                            : Mono.empty();
                    }
                    return findBatch(command.projectId(), command.batchId(), true)
                        .filter(batch -> batch.status()
                            == AnnotationBatchStatus.READY_TO_PUBLISH)
                        .filter(batch -> batch.selectedSize() == command.items().size())
                        .flatMap(batch -> prepareDataset(command, batch)
                            .thenMany(Flux.fromIterable(command.items())
                                .concatMap(item -> insertDatasetItem(
                                    command, batch, item
                                )))
                            .then(insertDatasetRevision(command, batch))
                            .thenMany(Flux.fromIterable(command.items())
                                .concatMap(item -> insertRevisionItem(
                                    command, batch, item
                                )))
                            .then(markPublished(command))
                            .then(find(command.projectId(), command.batchId()))
                            .flatMap(result -> insertReceipt(
                                    command.projectId(), command.actorId(),
                                    "ANNOTATION_BATCH_PUBLISH",
                                    command.idempotencyKeyHash(),
                                    command.requestHash(), result.id(),
                                    command.correlationId(), command.now(),
                                    java.util.Map.of(
                                        "batchId", result.id(),
                                        "datasetId", command.datasetId(),
                                        "revisionId", command.revisionId()
                                    )
                                ).thenReturn(result)));
                })
        ));
    }

    private Mono<Void> prepareDataset(PublishRevision command, Batch batch) {
        if (batch.correctionOfBatchId() == null) {
            return insertDataset(command, batch);
        }
        if (!command.datasetId().equals(batch.correctionOfDatasetId())) {
            return Mono.error(new IllegalArgumentException(
                "Correction must create a revision of the original dataset"
            ));
        }
        return database.sql("""
                UPDATE push_quality_datasets
                   SET revision = revision + 1,
                       updated_by = :actorId, updated_at = :now
                 WHERE id = :datasetId
                   AND project_id = :projectId
                   AND purpose = 'PRODUCTION_MONITORING'
                   AND status = 'ACTIVE'
                """)
            .bind("actorId", command.actorId()).bind("now", at(command.now()))
            .bind("datasetId", command.datasetId())
            .bind("projectId", command.projectId())
            .fetch().rowsUpdated()
            .filter(count -> count == 1)
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "Correction dataset revision CAS failed"
            ))).then();
    }

    private Mono<Void> insertDataset(PublishRevision command, Batch batch) {
        return database.sql("""
                INSERT INTO push_quality_datasets (
                    id, project_id, name, description, purpose,
                    status, revision, created_by, created_at,
                    updated_by, updated_at
                ) VALUES (
                    :id, :projectId, :name, :description,
                    'PRODUCTION_MONITORING', 'ACTIVE', 1,
                    :actorId, :now, :actorId, :now
                )
                """)
            .bind("id", command.datasetId()).bind("projectId", command.projectId())
            .bind("name", "Production monitoring " + batch.evaluatorCode()
                + " " + batch.id())
            .bind("description", "Blind double annotation batch " + batch.id())
            .bind("actorId", command.actorId()).bind("now", at(command.now()))
            .fetch().rowsUpdated().then();
    }

    private Mono<Void> insertDatasetItem(
        PublishRevision command,
        Batch batch,
        MaterializedItem item
    ) {
        String verdict = switch (item.label()) {
            case "PASS" -> "PASS";
            case "FAIL" -> "BLOCK";
            default -> "REVIEW";
        };
        String decision = switch (item.label()) {
            case "PASS" -> "PASS";
            case "FAIL" -> "BLOCK";
            default -> "ABSTAIN";
        };
        java.util.Map<String, Object> expectations = java.util.Map.of(
            batch.evaluatorCode(), java.util.Map.of(
                "decision", decision,
                "findingCodes", java.util.List.of()
            )
        );
        return database.sql("""
                INSERT INTO push_quality_dataset_items (
                    id, project_id, dataset_id, item_name,
                    push_title, push_body, locale, platform,
                    campaign_type, overall_verdict, evaluator_expectations,
                    label_status, lifecycle, revision,
                    created_by, created_at, updated_by, updated_at
                ) VALUES (
                    :id, :projectId, :datasetId, :itemName,
                    :title, :body, 'und', 'PUSH', 'PRODUCTION_MONITORING',
                    :verdict, :expectations, 'ADJUDICATED', 'ACTIVE', 1,
                    :actorId, :now, :actorId, :now
                )
                """)
            .bind("id", item.unitId()).bind("projectId", command.projectId())
            .bind("datasetId", command.datasetId()).bind("itemName", item.itemName())
            .bind("title", item.title()).bind("body", item.body())
            .bind("verdict", verdict)
            .bind("expectations", Json.of(write(expectations)))
            .bind("actorId", command.actorId()).bind("now", at(command.now()))
            .fetch().rowsUpdated().then();
    }

    private Mono<Void> insertDatasetRevision(
        PublishRevision command,
        Batch batch
    ) {
        return database.sql("""
                INSERT INTO push_quality_dataset_revisions (
                    id, project_id, dataset_id, revision_number,
                    dataset_revision, purpose, item_count,
                    content_sha256, created_by, created_at
                )
                SELECT :id, dataset.project_id, dataset.id,
                       dataset.revision, dataset.revision,
                       'PRODUCTION_MONITORING', :itemCount,
                       :contentHash, :actorId, :now
                  FROM push_quality_datasets dataset
                 WHERE dataset.id = :datasetId
                   AND dataset.project_id = :projectId
                """)
            .bind("id", command.revisionId()).bind("projectId", command.projectId())
            .bind("datasetId", command.datasetId()).bind("itemCount", command.items().size())
            .bind("contentHash", command.contentHash())
            .bind("actorId", command.actorId()).bind("now", at(command.now()))
            .fetch().rowsUpdated().then();
    }

    private Mono<Void> insertRevisionItem(
        PublishRevision command,
        Batch batch,
        MaterializedItem item
    ) {
        int ordinal = command.items().indexOf(item) + 1;
        java.util.Map<String, Object> input = java.util.Map.of(
            "title", item.title(),
            "body", item.body(),
            "locale", "und",
            "platform", "PUSH",
            "campaignType", "PRODUCTION_MONITORING"
        );
        String decision = switch (item.label()) {
            case "PASS" -> "PASS";
            case "FAIL" -> "BLOCK";
            default -> "ABSTAIN";
        };
        java.util.Map<String, Object> oracle = java.util.Map.of(
            "overallVerdict", decision,
            "evaluatorExpectations", java.util.Map.of(
                batch.evaluatorCode(), java.util.Map.of(
                    "decision", decision,
                    "findingCodes", java.util.List.of()
                )
            )
        );
        return database.sql("""
                INSERT INTO push_quality_dataset_revision_items (
                    revision_id, item_id, ordinal, item_revision,
                    item_name, input_snapshot, oracle_snapshot,
                    label_status, project_id, dataset_id
                ) VALUES (
                    :revisionId, :itemId, :ordinal, 1,
                    :itemName, :input, :oracle, 'ADJUDICATED',
                    :projectId, :datasetId
                )
                """)
            .bind("revisionId", command.revisionId()).bind("itemId", item.unitId())
            .bind("ordinal", ordinal).bind("itemName", item.itemName())
            .bind("input", Json.of(write(input))).bind("oracle", Json.of(write(oracle)))
            .bind("projectId", command.projectId()).bind("datasetId", command.datasetId())
            .fetch().rowsUpdated().then();
    }

    private Mono<Void> markPublished(PublishRevision command) {
        return database.sql("""
                UPDATE push_quality_annotation_batches
                   SET status = 'PUBLISHED',
                       published_dataset_id = :datasetId,
                       published_revision_id = :revisionId,
                       aggregate_revision = aggregate_revision + 1,
                       updated_at = :now
                 WHERE id = :batchId
                   AND project_id = :projectId
                   AND status = 'READY_TO_PUBLISH'
                """)
            .bind("datasetId", command.datasetId())
            .bind("revisionId", command.revisionId())
            .bind("now", at(command.now())).bind("batchId", command.batchId())
            .bind("projectId", command.projectId())
            .fetch().rowsUpdated().filter(count -> count == 1).then();
    }
}
