package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushEvaluatorQualityPilotPort;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.AnnotationPilotStatus;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.ComparisonSide;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.ComparisonType;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.EvaluatorVersionRef;
import com.svedentsov.qa.pushquality.evaluatorquality.domain
    .PushEvaluatorQualityContracts.RunSlotStatus;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** PostgreSQL authority for immutable annotation-pilot replay and snapshots. */
@Repository
public class PostgresPushEvaluatorQualityPilotRepository
    implements PushEvaluatorQualityPilotPort {

    private static final String PILOT_COLUMNS = """
        pilot.id, pilot.project_id, pilot.evaluator_code, pilot.mode,
        pilot.policy_version_id, pilot.policy_content_hash,
        policy.policy_json::TEXT AS policy_json,
        pilot.dataset_id, pilot.dataset_revision_id,
        pilot.dataset_content_hash, pilot.item_lineage_digest,
        revision.item_count, pilot.profile_publication_id,
        pilot.baseline_version_id, pilot.baseline_version_number,
        pilot.baseline_artifact_digest, pilot.candidate_version_id,
        pilot.candidate_version_number, pilot.candidate_artifact_digest,
        pilot.design_effect, pilot.expected_usable_fraction,
        pilot.simulation_replications, pilot.deterministic_seed,
        pilot.status, pilot.ready_snapshot::TEXT AS ready_snapshot,
        pilot.snapshot_hash, pilot.sample_size_method, pilot.target_size,
        pilot.observed_size, pilot.remaining_size, pilot.request_fingerprint,
        pilot.aggregate_revision, pilot.failure_code, pilot.created_by,
        pilot.correlation_id, pilot.created_at, pilot.updated_at, pilot.ready_at
        """;

    private final DatabaseClient database;
    private final ObjectMapper mapper;
    private final TransactionalOperator transactions;

    public PostgresPushEvaluatorQualityPilotRepository(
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
    public Mono<CalibrationRevision> findCalibrationRevision(
        UUID projectId,
        UUID datasetId,
        UUID revisionId
    ) {
        return database.sql("""
                SELECT revision.dataset_id, revision.id AS revision_id,
                       revision.content_sha256, revision.item_count,
                       encode(digest(string_agg(
                           item.item_id::TEXT || ':' || item.ordinal::TEXT || ':'
                           || item.label_status || ':' || encode(digest(
                               item.oracle_snapshot::TEXT, 'sha256'
                           ), 'hex'),
                           '|' ORDER BY item.ordinal, item.item_id
                       ), 'sha256'), 'hex') AS item_lineage_digest
                  FROM push_quality_dataset_revisions revision
                  JOIN push_quality_datasets dataset
                    ON dataset.id = revision.dataset_id
                   AND dataset.project_id = revision.project_id
                  JOIN push_quality_dataset_revision_items item
                    ON item.revision_id = revision.id
                 WHERE revision.project_id = :projectId
                   AND revision.dataset_id = :datasetId
                   AND revision.id = :revisionId
                   AND revision.purpose = 'CALIBRATION'
                   AND dataset.purpose = 'CALIBRATION'
                 GROUP BY revision.dataset_id, revision.id,
                          revision.content_sha256, revision.item_count
                HAVING count(*) = revision.item_count
                """)
            .bind("projectId", projectId)
            .bind("datasetId", datasetId)
            .bind("revisionId", revisionId)
            .map((row, ignored) -> new CalibrationRevision(
                required(row, "dataset_id", UUID.class),
                required(row, "revision_id", UUID.class),
                required(row, "content_sha256", String.class),
                required(row, "item_lineage_digest", String.class),
                required(row, "item_count", Integer.class)
            )).one();
    }

    @Override
    public Flux<Pilot> list(UUID projectId, String evaluatorCode) {
        var query = database.sql(("""
                SELECT %s
                  FROM push_evaluator_quality_annotation_pilots pilot
                  JOIN push_evaluator_quality_policy_versions policy
                    ON policy.id = pilot.policy_version_id
                   AND policy.project_id = pilot.project_id
                   AND policy.evaluator_code = pilot.evaluator_code
                  JOIN push_quality_dataset_revisions revision
                    ON revision.id = pilot.dataset_revision_id
                   AND revision.project_id = pilot.project_id
                   AND revision.dataset_id = pilot.dataset_id
                 WHERE pilot.project_id = :projectId
                   %s
                 ORDER BY pilot.created_at DESC, pilot.id
                """).formatted(
                PILOT_COLUMNS,
                evaluatorCode == null ? "" : "AND pilot.evaluator_code = :evaluatorCode"
            ))
            .bind("projectId", projectId);
        if (evaluatorCode != null) query = query.bind("evaluatorCode", evaluatorCode);
        return query.map((row, ignored) -> pilot(row)).all();
    }

    @Override
    public Mono<Pilot> find(UUID projectId, UUID pilotId) {
        return database.sql("""
                SELECT %s
                  FROM push_evaluator_quality_annotation_pilots pilot
                  JOIN push_evaluator_quality_policy_versions policy
                    ON policy.id = pilot.policy_version_id
                   AND policy.project_id = pilot.project_id
                   AND policy.evaluator_code = pilot.evaluator_code
                  JOIN push_quality_dataset_revisions revision
                    ON revision.id = pilot.dataset_revision_id
                   AND revision.project_id = pilot.project_id
                   AND revision.dataset_id = pilot.dataset_id
                 WHERE pilot.project_id = :projectId
                   AND pilot.id = :pilotId
                """.formatted(PILOT_COLUMNS))
            .bind("projectId", projectId)
            .bind("pilotId", pilotId)
            .map((row, ignored) -> pilot(row)).one();
    }

    @Override
    public Mono<Pilot> create(CreatePilot command) {
        return Mono.defer(() -> lockCommand(command)
                .then(findReceipt(command))
                .map(Optional::of).defaultIfEmpty(Optional.empty())
                .flatMap(receipt -> {
                    if (receipt.isPresent()) {
                        return receipt.get().requestHash().equals(
                            command.requestFingerprint()
                        ) ? find(command.projectId(), receipt.get().resourceId())
                            : Mono.empty();
                    }
                    return insertPilot(command)
                        .thenMany(Flux.fromIterable(command.slots())
                            .concatMap(slot -> insertSlot(command, slot)))
                        .then(activate(command))
                        .flatMap(created -> insertReceipt(command)
                            .then(auditCreated(command, created))
                            .thenReturn(created));
                }))
            .as(transactions::transactional);
    }

    @Override
    public Mono<PilotSlot> claimNextReserved(
        String workerId,
        Instant now,
        Duration lease
    ) {
        return database.sql("""
                WITH candidate AS MATERIALIZED (
                    SELECT slot.id
                      FROM push_evaluator_quality_annotation_pilot_slots slot
                      JOIN push_evaluator_quality_annotation_pilots pilot
                        ON pilot.id = slot.pilot_id
                     WHERE slot.status = 'RESERVED'
                       AND pilot.status IN ('RUN_SLOTS_RESERVED', 'RUNNING')
                       AND (slot.lease_expires_at IS NULL
                           OR slot.lease_expires_at <= :now)
                     ORDER BY slot.updated_at, slot.id
                     FOR UPDATE OF slot SKIP LOCKED
                     LIMIT 1
                ), updated AS (
                    UPDATE push_evaluator_quality_annotation_pilot_slots slot
                       SET lease_owner = :workerId,
                           lease_expires_at = :expiresAt,
                           fencing_token = slot.fencing_token + 1,
                           aggregate_revision = slot.aggregate_revision + 1,
                           updated_at = :now
                      FROM candidate
                     WHERE slot.id = candidate.id
                    RETURNING slot.*
                )
                SELECT * FROM updated
                """)
            .bind("workerId", worker(workerId))
            .bind("expiresAt", at(now.plus(lease)))
            .bind("now", at(now))
            .map((row, ignored) -> slot(row)).one();
    }

    @Override
    public Mono<PilotSlot> bindRun(
        UUID slotId,
        long fencingToken,
        String workerId,
        UUID runId,
        Instant now
    ) {
        return Mono.defer(() -> database.sql("""
                UPDATE push_evaluator_quality_annotation_pilot_slots slot
                   SET status = 'QUEUED', test_run_id = :runId,
                       run_profile_publication_id = run.profile_publication_id,
                       lease_owner = NULL, lease_expires_at = NULL,
                       aggregate_revision = slot.aggregate_revision + 1,
                       updated_at = :now
                  FROM push_quality_dataset_test_runs run
                 WHERE run.id = :runId
                   AND run.project_id = slot.project_id
                   AND run.dataset_id = slot.dataset_id
                   AND run.dataset_revision_id = slot.dataset_revision_id
                   AND slot.id = :slotId
                   AND slot.status = 'RESERVED'
                   AND slot.fencing_token = :fencingToken
                   AND slot.lease_owner = :workerId
                   AND slot.lease_expires_at > :now
                RETURNING slot.*
                """)
            .bind("runId", runId).bind("now", at(now))
            .bind("slotId", slotId).bind("fencingToken", fencingToken)
            .bind("workerId", worker(workerId))
            .map((row, ignored) -> slot(row)).one()
            .flatMap(bound -> database.sql("""
                    UPDATE push_evaluator_quality_annotation_pilots
                       SET status = 'RUNNING',
                           aggregate_revision = aggregate_revision + 1,
                           updated_at = :now
                     WHERE id = :pilotId
                       AND status = 'RUN_SLOTS_RESERVED'
                    """)
                .bind("now", at(now)).bind("pilotId", bound.pilotId())
                .fetch().rowsUpdated().thenReturn(bound)))
            .as(transactions::transactional);
    }

    @Override
    public Mono<PilotSlot> failLaunch(
        UUID slotId,
        long fencingToken,
        String workerId,
        String failureCode,
        Instant now
    ) {
        String code = failure(failureCode, "PILOT_RUN_LAUNCH_FAILED");
        return Mono.defer(() -> database.sql("""
                UPDATE push_evaluator_quality_annotation_pilot_slots slot
                   SET status = 'FAILED', failure_code = :failureCode,
                       lease_owner = NULL, lease_expires_at = NULL,
                       aggregate_revision = slot.aggregate_revision + 1,
                       updated_at = :now
                 WHERE slot.id = :slotId
                   AND slot.status = 'RESERVED'
                   AND slot.fencing_token = :fencingToken
                   AND slot.lease_owner = :workerId
                RETURNING slot.*
                """)
            .bind("failureCode", code).bind("now", at(now))
            .bind("slotId", slotId).bind("fencingToken", fencingToken)
            .bind("workerId", worker(workerId))
            .map((row, ignored) -> slot(row)).one()
            .flatMap(failed -> failPilot(
                failed.pilotId(), code, workerId, now
            ).thenReturn(failed)))
            .as(transactions::transactional);
    }

    @Override
    public Mono<PilotSlot> refreshNextActiveSlot(Instant now) {
        return Mono.defer(() -> database.sql("""
                WITH candidate AS MATERIALIZED (
                    SELECT slot.id, slot.pilot_id,
                           slot.status AS slot_status,
                           run.status AS run_status,
                           run.failure_code AS run_failure_code
                      FROM push_evaluator_quality_annotation_pilot_slots slot
                      JOIN push_evaluator_quality_annotation_pilots pilot
                        ON pilot.id = slot.pilot_id
                      JOIN push_quality_dataset_test_runs run
                        ON run.id = slot.test_run_id
                       AND run.project_id = slot.project_id
                       AND run.dataset_id = slot.dataset_id
                       AND run.dataset_revision_id = slot.dataset_revision_id
                     WHERE pilot.status = 'RUNNING'
                       AND (slot.status = 'QUEUED'
                           AND run.status IN (
                               'RUNNING', 'COMPLETED', 'PARTIAL', 'FAILED'
                           )
                           OR slot.status = 'RUNNING'
                           AND run.status IN ('COMPLETED', 'PARTIAL', 'FAILED'))
                     ORDER BY slot.updated_at, slot.id
                     FOR UPDATE OF slot SKIP LOCKED
                     LIMIT 1
                ), updated AS (
                    UPDATE push_evaluator_quality_annotation_pilot_slots slot
                       SET status = CASE
                               WHEN candidate.run_status IN ('PARTIAL', 'FAILED')
                                   THEN 'FAILED'
                               WHEN candidate.slot_status = 'QUEUED'
                                   THEN 'RUNNING'
                               ELSE 'COMPLETED'
                           END,
                           failure_code = CASE
                               WHEN candidate.run_status IN ('PARTIAL', 'FAILED')
                                   THEN COALESCE(candidate.run_failure_code,
                                       'PILOT_DATASET_RUN_' || candidate.run_status)
                               ELSE NULL
                           END,
                           aggregate_revision = slot.aggregate_revision + 1,
                           updated_at = :now
                      FROM candidate
                     WHERE slot.id = candidate.id
                    RETURNING slot.*
                )
                SELECT * FROM updated
                """)
            .bind("now", at(now))
            .map((row, ignored) -> slot(row)).one()
            .flatMap(updated -> reconcilePilot(updated, now).thenReturn(updated)))
            .as(transactions::transactional);
    }

    @Override
    public Flux<PilotSlot> slots(UUID pilotId) {
        return database.sql("""
                SELECT *
                  FROM push_evaluator_quality_annotation_pilot_slots
                 WHERE pilot_id = :pilotId
                 ORDER BY side, id
                """)
            .bind("pilotId", pilotId)
            .map((row, ignored) -> slot(row)).all();
    }

    @Override
    public Mono<Pilot> findNextAggregating() {
        return database.sql("""
                SELECT %s
                  FROM push_evaluator_quality_annotation_pilots pilot
                  JOIN push_evaluator_quality_policy_versions policy
                    ON policy.id = pilot.policy_version_id
                   AND policy.project_id = pilot.project_id
                   AND policy.evaluator_code = pilot.evaluator_code
                  JOIN push_quality_dataset_revisions revision
                    ON revision.id = pilot.dataset_revision_id
                   AND revision.project_id = pilot.project_id
                   AND revision.dataset_id = pilot.dataset_id
                 WHERE pilot.status = 'AGGREGATING'
                 ORDER BY pilot.updated_at, pilot.id
                 LIMIT 1
                """.formatted(PILOT_COLUMNS))
            .map((row, ignored) -> pilot(row)).one();
    }

    @Override
    public Flux<EvidenceRow> loadEvidence(
        UUID pilotId,
        ComparisonType mode
    ) {
        String baselineJoin = mode == ComparisonType.PAIR ? """
                  JOIN push_evaluator_quality_annotation_pilot_slots baseline_slot
                    ON baseline_slot.pilot_id = pilot.id
                   AND baseline_slot.side = 'BASELINE'
                   AND baseline_slot.status = 'COMPLETED'
             LEFT JOIN push_quality_dataset_test_run_items baseline_item
                    ON baseline_item.run_id = baseline_slot.test_run_id
                   AND baseline_item.revision_item_id = item.item_id
                """ : """
             LEFT JOIN push_evaluator_quality_annotation_pilot_slots baseline_slot
                    ON FALSE
             LEFT JOIN push_quality_dataset_test_run_items baseline_item
                    ON FALSE
                """;
        return database.sql("""
                SELECT item.item_id AS revision_item_id,
                       COALESCE(NULLIF(item.input_snapshot ->> 'stratum', ''),
                           'ALL') AS stratum,
                       item.oracle_snapshot::TEXT AS oracle_snapshot,
                       %s AS baseline_status,
                       baseline_item.prediction::TEXT AS baseline_prediction,
                       baseline_item.error_code AS baseline_error_code,
                       COALESCE(candidate_item.status, 'MISSING')
                           AS candidate_status,
                       candidate_item.prediction::TEXT AS candidate_prediction,
                       candidate_item.error_code AS candidate_error_code
                  FROM push_evaluator_quality_annotation_pilots pilot
                  JOIN push_evaluator_quality_annotation_pilot_slots candidate_slot
                    ON candidate_slot.pilot_id = pilot.id
                   AND candidate_slot.side = 'CANDIDATE'
                   AND candidate_slot.status = 'COMPLETED'
                  JOIN push_quality_dataset_revision_items item
                    ON item.revision_id = pilot.dataset_revision_id
                  %s
             LEFT JOIN push_quality_dataset_test_run_items candidate_item
                    ON candidate_item.run_id = candidate_slot.test_run_id
                   AND candidate_item.revision_item_id = item.item_id
                 WHERE pilot.id = :pilotId
                   AND pilot.status = 'AGGREGATING'
                 ORDER BY item.ordinal, item.item_id
                """.formatted(
                mode == ComparisonType.PAIR
                    ? "COALESCE(baseline_item.status, 'MISSING')"
                    : "NULL::VARCHAR",
                baselineJoin
            ))
            .bind("pilotId", pilotId)
            .map((row, ignored) -> new EvidenceRow(
                required(row, "revision_item_id", UUID.class),
                required(row, "stratum", String.class),
                tree(required(row, "oracle_snapshot", String.class)),
                row.get("baseline_status", String.class),
                nullableTree(row.get("baseline_prediction", String.class)),
                row.get("baseline_error_code", String.class),
                required(row, "candidate_status", String.class),
                nullableTree(row.get("candidate_prediction", String.class)),
                row.get("candidate_error_code", String.class)
            )).all();
    }

    @Override
    public Mono<Pilot> markReady(ReadyPilot ready) {
        return Mono.defer(() -> database.sql("""
                UPDATE push_evaluator_quality_annotation_pilots pilot
                   SET status = 'READY', ready_snapshot = :snapshot,
                       snapshot_hash = :snapshotHash,
                       sample_size_method = :sampleSizeMethod,
                       target_size = :targetSize,
                       observed_size = :observedSize,
                       remaining_size = :remainingSize,
                       aggregate_revision = pilot.aggregate_revision + 1,
                       failure_code = NULL, updated_at = :now, ready_at = :now
                 WHERE pilot.id = :pilotId
                   AND pilot.status = 'AGGREGATING'
                   AND pilot.aggregate_revision = :expectedRevision
                RETURNING pilot.project_id
                """)
            .bind("snapshot", Json.of(ready.snapshot().toString()))
            .bind("snapshotHash", ready.snapshotHash())
            .bind("sampleSizeMethod", ready.sampleSizeMethod())
            .bind("targetSize", ready.targetSize())
            .bind("observedSize", ready.observedSize())
            .bind("remainingSize", ready.remainingSize())
            .bind("now", at(ready.now()))
            .bind("pilotId", ready.pilotId())
            .bind("expectedRevision", ready.expectedRevision())
            .map((row, ignored) -> required(row, "project_id", UUID.class)).one()
            .flatMap(projectId -> auditReady(ready, projectId)
                .then(find(projectId, ready.pilotId()))))
            .as(transactions::transactional);
    }

    @Override
    public Mono<Pilot> failAggregation(
        UUID pilotId,
        long expectedRevision,
        String failureCode,
        String workerId,
        Instant now
    ) {
        String code = failure(failureCode, "PILOT_AGGREGATION_FAILED");
        return Mono.defer(() -> database.sql("""
                UPDATE push_evaluator_quality_annotation_pilots pilot
                   SET status = 'FAILED', failure_code = :failureCode,
                       aggregate_revision = pilot.aggregate_revision + 1,
                       updated_at = :now
                 WHERE pilot.id = :pilotId
                   AND pilot.status = 'AGGREGATING'
                   AND pilot.aggregate_revision = :expectedRevision
                RETURNING pilot.project_id
                """)
            .bind("failureCode", code).bind("now", at(now))
            .bind("pilotId", pilotId)
            .bind("expectedRevision", expectedRevision)
            .map((row, ignored) -> required(row, "project_id", UUID.class)).one()
            .flatMap(projectId -> auditFailure(
                    projectId, pilotId, code, workerId, now
                ).then(find(projectId, pilotId))))
            .as(transactions::transactional);
    }

    private Mono<Void> insertPilot(CreatePilot command) {
        var sql = database.sql("""
                INSERT INTO push_evaluator_quality_annotation_pilots (
                    id, project_id, evaluator_code, mode,
                    policy_version_id, policy_content_hash,
                    dataset_id, dataset_revision_id, dataset_content_hash,
                    item_lineage_digest, profile_publication_id,
                    baseline_version_id, baseline_version_number,
                    baseline_artifact_digest, candidate_version_id,
                    candidate_version_number, candidate_artifact_digest,
                    design_effect, expected_usable_fraction,
                    simulation_replications, deterministic_seed,
                    status, request_fingerprint, idempotency_key_hash,
                    aggregate_revision, created_by, correlation_id,
                    created_at, updated_at
                ) VALUES (
                    :id, :projectId, :evaluatorCode, :mode,
                    :policyVersionId, :policyContentHash,
                    :datasetId, :datasetRevisionId, :datasetContentHash,
                    :itemLineageDigest, :profilePublicationId,
                    :baselineVersionId, :baselineVersionNumber,
                    :baselineArtifactDigest, :candidateVersionId,
                    :candidateVersionNumber, :candidateArtifactDigest,
                    :designEffect, :expectedUsableFraction,
                    :simulationReplications, :deterministicSeed,
                    'REQUESTED', :requestFingerprint, :idempotencyKeyHash,
                    1, :actorId, :correlationId, :now, :now
                )
                """)
            .bind("id", command.id())
            .bind("projectId", command.projectId())
            .bind("evaluatorCode", command.evaluatorCode())
            .bind("mode", command.mode().name())
            .bind("policyVersionId", command.policyVersionId())
            .bind("policyContentHash", command.policyContentHash())
            .bind("datasetId", command.revision().datasetId())
            .bind("datasetRevisionId", command.revision().revisionId())
            .bind("datasetContentHash", command.revision().contentHash())
            .bind("itemLineageDigest", command.revision().itemLineageDigest())
            .bind("profilePublicationId", command.profilePublicationId())
            .bind("candidateVersionId", command.candidate().versionId())
            .bind("candidateVersionNumber", command.candidate().versionNumber())
            .bind("candidateArtifactDigest", command.candidate().artifactDigest())
            .bind("designEffect", BigDecimal.valueOf(command.designEffect()))
            .bind("expectedUsableFraction", BigDecimal.valueOf(
                command.expectedUsableFraction()
            ))
            .bind("simulationReplications", command.simulationReplications())
            .bind("deterministicSeed", command.deterministicSeed())
            .bind("requestFingerprint", command.requestFingerprint())
            .bind("idempotencyKeyHash", command.idempotencyKeyHash())
            .bind("actorId", command.actorId())
            .bind("correlationId", command.correlationId())
            .bind("now", at(command.now()));
        if (command.baseline() == null) {
            sql = sql.bindNull("baselineVersionId", UUID.class)
                .bindNull("baselineVersionNumber", Integer.class)
                .bindNull("baselineArtifactDigest", String.class);
        } else {
            sql = sql.bind("baselineVersionId", command.baseline().versionId())
                .bind("baselineVersionNumber", command.baseline().versionNumber())
                .bind("baselineArtifactDigest", command.baseline().artifactDigest());
        }
        return sql.fetch().rowsUpdated().filter(count -> count == 1).then();
    }

    private Mono<Void> insertSlot(CreatePilot command, SlotSeed seed) {
        return database.sql("""
                INSERT INTO push_evaluator_quality_annotation_pilot_slots (
                    id, pilot_id, project_id, evaluator_code, policy_version_id,
                    side, dataset_id, dataset_revision_id,
                    profile_publication_id, evaluator_version_id,
                    evaluator_version_number, artifact_digest,
                    request_fingerprint, idempotency_key_hash, status,
                    fencing_token, aggregate_revision, attempt,
                    created_at, updated_at
                ) VALUES (
                    :id, :pilotId, :projectId, :evaluatorCode, :policyVersionId,
                    :side, :datasetId, :datasetRevisionId,
                    :profilePublicationId, :evaluatorVersionId,
                    :evaluatorVersionNumber, :artifactDigest,
                    :requestFingerprint, :idempotencyKeyHash, 'RESERVED',
                    0, 1, 1, :now, :now
                )
                """)
            .bind("id", seed.id()).bind("pilotId", command.id())
            .bind("projectId", command.projectId())
            .bind("evaluatorCode", command.evaluatorCode())
            .bind("policyVersionId", command.policyVersionId())
            .bind("side", seed.side().name())
            .bind("datasetId", command.revision().datasetId())
            .bind("datasetRevisionId", command.revision().revisionId())
            .bind("profilePublicationId", command.profilePublicationId())
            .bind("evaluatorVersionId", seed.version().versionId())
            .bind("evaluatorVersionNumber", seed.version().versionNumber())
            .bind("artifactDigest", seed.version().artifactDigest())
            .bind("requestFingerprint", seed.requestFingerprint())
            .bind("idempotencyKeyHash", seed.idempotencyKeyHash())
            .bind("now", at(command.now()))
            .fetch().rowsUpdated().then();
    }

    private Mono<Pilot> activate(CreatePilot command) {
        return database.sql("""
                UPDATE push_evaluator_quality_annotation_pilots
                   SET status = 'RUN_SLOTS_RESERVED', aggregate_revision = 2,
                       updated_at = :now
                 WHERE id = :pilotId AND project_id = :projectId
                   AND status = 'REQUESTED' AND aggregate_revision = 1
                """)
            .bind("now", at(command.now())).bind("pilotId", command.id())
            .bind("projectId", command.projectId())
            .fetch().rowsUpdated().filter(count -> count == 1)
            .then(find(command.projectId(), command.id()));
    }

    private Mono<Void> reconcilePilot(PilotSlot slot, Instant now) {
        if (slot.status() == RunSlotStatus.FAILED) {
            return failPilot(
                slot.pilotId(), Objects.toString(
                    slot.failureCode(), "PILOT_DATASET_RUN_FAILED"
                ), "evaluator-quality-pilot-worker", now
            );
        }
        if (slot.status() != RunSlotStatus.COMPLETED) return Mono.empty();
        return database.sql("""
                UPDATE push_evaluator_quality_annotation_pilots pilot
                   SET status = 'AGGREGATING',
                       aggregate_revision = pilot.aggregate_revision + 1,
                       updated_at = :now
                 WHERE pilot.id = :pilotId
                   AND pilot.status = 'RUNNING'
                   AND NOT EXISTS (
                       SELECT 1
                         FROM push_evaluator_quality_annotation_pilot_slots other
                        WHERE other.pilot_id = pilot.id
                          AND other.status <> 'COMPLETED'
                   )
                """)
            .bind("now", at(now)).bind("pilotId", slot.pilotId())
            .fetch().rowsUpdated().then();
    }

    private Mono<Void> failPilot(
        UUID pilotId,
        String code,
        String actor,
        Instant now
    ) {
        String safe = failure(code, "PILOT_RUN_FAILED");
        return database.sql("""
                UPDATE push_evaluator_quality_annotation_pilot_slots slot
                   SET status = 'CANCELLED', lease_owner = NULL,
                       lease_expires_at = NULL,
                       aggregate_revision = slot.aggregate_revision + 1,
                       updated_at = :now
                 WHERE slot.pilot_id = :pilotId
                   AND slot.status IN ('RESERVED', 'QUEUED', 'RUNNING')
                """)
            .bind("now", at(now)).bind("pilotId", pilotId)
            .fetch().rowsUpdated().then(database.sql("""
                UPDATE push_evaluator_quality_annotation_pilots pilot
                   SET status = 'FAILED', failure_code = :failureCode,
                       aggregate_revision = pilot.aggregate_revision + 1,
                       updated_at = :now
                 WHERE pilot.id = :pilotId
                   AND pilot.status IN ('RUN_SLOTS_RESERVED', 'RUNNING')
                RETURNING pilot.project_id
                """)
            .bind("failureCode", safe).bind("now", at(now))
            .bind("pilotId", pilotId)
            .map((row, ignored) -> required(row, "project_id", UUID.class)).one()
            .flatMap(projectId -> auditFailure(
                projectId, pilotId, safe, actor, now
            )));
    }

    private Mono<Void> lockCommand(CreatePilot command) {
        return database.sql("""
                SELECT pg_advisory_xact_lock(hashtextextended(
                    'push-quality-annotation-pilot:' || :projectId::TEXT || ':'
                    || :actorId || ':' || :key,
                    752
                ))
                """)
            .bind("projectId", command.projectId())
            .bind("actorId", command.actorId())
            .bind("key", command.idempotencyKeyHash())
            .fetch().rowsUpdated().then();
    }

    private Mono<Receipt> findReceipt(CreatePilot command) {
        return database.sql("""
                SELECT resource_id, request_hash
                  FROM push_evaluator_quality_command_receipts
                 WHERE project_id = :projectId AND actor_id = :actorId
                   AND command_type = 'ANNOTATION_PILOT_CREATE'
                   AND idempotency_key_hash = :idempotencyKeyHash
                """)
            .bind("projectId", command.projectId())
            .bind("actorId", command.actorId())
            .bind("idempotencyKeyHash", command.idempotencyKeyHash())
            .map((row, ignored) -> new Receipt(
                required(row, "resource_id", UUID.class),
                required(row, "request_hash", String.class)
            )).one();
    }

    private Mono<Void> insertReceipt(CreatePilot command) {
        return database.sql("""
                INSERT INTO push_evaluator_quality_command_receipts (
                    id, project_id, actor_id, command_type,
                    idempotency_key_hash, request_hash, resource_id,
                    response_json, correlation_id, created_at
                ) VALUES (
                    :id, :projectId, :actorId, 'ANNOTATION_PILOT_CREATE',
                    :idempotencyKeyHash, :requestHash, :resourceId,
                    :responseJson, :correlationId, :now
                )
                """)
            .bind("id", UUID.randomUUID())
            .bind("projectId", command.projectId())
            .bind("actorId", command.actorId())
            .bind("idempotencyKeyHash", command.idempotencyKeyHash())
            .bind("requestHash", command.requestFingerprint())
            .bind("resourceId", command.id())
            .bind("responseJson", Json.of(write(java.util.Map.of(
                "pilotSnapshotId", command.id(),
                "status", "RUN_SLOTS_RESERVED"
            ))))
            .bind("correlationId", command.correlationId())
            .bind("now", at(command.now()))
            .fetch().rowsUpdated().then();
    }

    private Mono<Void> auditCreated(CreatePilot command, Pilot pilot) {
        return audit(
            command.projectId(), command.evaluatorCode(), command.id(),
            "ANNOTATION_PILOT_CREATED", command.actorId(),
            command.correlationId(), java.util.Map.of(
                "mode", command.mode().name(),
                "policyVersionId", command.policyVersionId(),
                "datasetRevisionId", command.revision().revisionId(),
                "slotCount", command.slots().size(),
                "aggregateRevision", pilot.aggregateRevision()
            ), command.now()
        );
    }

    private Mono<Void> auditReady(ReadyPilot ready, UUID projectId) {
        return database.sql("""
                INSERT INTO push_evaluator_quality_audit_events (
                    id, project_id, evaluator_code, aggregate_type,
                    aggregate_id, action_code, actor_id, correlation_id,
                    safe_metadata, occurred_at
                )
                SELECT :id, pilot.project_id, pilot.evaluator_code,
                       'ANNOTATION_PILOT', pilot.id, 'ANNOTATION_PILOT_READY',
                       :actorId, pilot.correlation_id, :metadata, :now
                  FROM push_evaluator_quality_annotation_pilots pilot
                 WHERE pilot.id = :pilotId AND pilot.project_id = :projectId
                """)
            .bind("id", UUID.randomUUID()).bind("actorId", worker(ready.workerId()))
            .bind("metadata", Json.of(write(java.util.Map.of(
                "snapshotHash", ready.snapshotHash(),
                "targetSize", ready.targetSize(),
                "observedSize", ready.observedSize()
            ))))
            .bind("now", at(ready.now())).bind("pilotId", ready.pilotId())
            .bind("projectId", projectId).fetch().rowsUpdated().then();
    }

    private Mono<Void> auditFailure(
        UUID projectId,
        UUID pilotId,
        String code,
        String actor,
        Instant now
    ) {
        return database.sql("""
                INSERT INTO push_evaluator_quality_audit_events (
                    id, project_id, evaluator_code, aggregate_type,
                    aggregate_id, action_code, actor_id, correlation_id,
                    safe_metadata, occurred_at
                )
                SELECT :id, pilot.project_id, pilot.evaluator_code,
                       'ANNOTATION_PILOT', pilot.id, 'ANNOTATION_PILOT_FAILED',
                       :actorId, pilot.correlation_id, :metadata, :now
                  FROM push_evaluator_quality_annotation_pilots pilot
                 WHERE pilot.id = :pilotId AND pilot.project_id = :projectId
                """)
            .bind("id", UUID.randomUUID()).bind("actorId", worker(actor))
            .bind("metadata", Json.of(write(java.util.Map.of(
                "failureCode", code
            ))))
            .bind("now", at(now)).bind("pilotId", pilotId)
            .bind("projectId", projectId).fetch().rowsUpdated().then();
    }

    private Mono<Void> audit(
        UUID projectId,
        String evaluatorCode,
        UUID pilotId,
        String action,
        String actor,
        UUID correlationId,
        Object metadata,
        Instant now
    ) {
        return database.sql("""
                INSERT INTO push_evaluator_quality_audit_events (
                    id, project_id, evaluator_code, aggregate_type,
                    aggregate_id, action_code, actor_id, correlation_id,
                    safe_metadata, occurred_at
                ) VALUES (
                    :id, :projectId, :evaluatorCode, 'ANNOTATION_PILOT',
                    :pilotId, :action, :actorId, :correlationId,
                    :metadata, :now
                )
                """)
            .bind("id", UUID.randomUUID()).bind("projectId", projectId)
            .bind("evaluatorCode", evaluatorCode).bind("pilotId", pilotId)
            .bind("action", action).bind("actorId", actor)
            .bind("correlationId", correlationId)
            .bind("metadata", Json.of(write(metadata))).bind("now", at(now))
            .fetch().rowsUpdated().then();
    }

    private Pilot pilot(Row row) {
        UUID baselineId = row.get("baseline_version_id", UUID.class);
        EvaluatorVersionRef baseline = baselineId == null ? null
            : new EvaluatorVersionRef(
                baselineId,
                required(row, "baseline_version_number", Integer.class),
                required(row, "baseline_artifact_digest", String.class),
                "FROZEN_PILOT_LINEAGE"
            );
        return new Pilot(
            required(row, "id", UUID.class),
            required(row, "project_id", UUID.class),
            required(row, "evaluator_code", String.class),
            ComparisonType.valueOf(required(row, "mode", String.class)),
            required(row, "policy_version_id", UUID.class),
            required(row, "policy_content_hash", String.class),
            tree(required(row, "policy_json", String.class)),
            new CalibrationRevision(
                required(row, "dataset_id", UUID.class),
                required(row, "dataset_revision_id", UUID.class),
                required(row, "dataset_content_hash", String.class),
                required(row, "item_lineage_digest", String.class),
                required(row, "item_count", Integer.class)
            ),
            required(row, "profile_publication_id", UUID.class),
            baseline,
            new EvaluatorVersionRef(
                required(row, "candidate_version_id", UUID.class),
                required(row, "candidate_version_number", Integer.class),
                required(row, "candidate_artifact_digest", String.class),
                "FROZEN_PILOT_LINEAGE"
            ),
            decimal(row, "design_effect"),
            decimal(row, "expected_usable_fraction"),
            required(row, "simulation_replications", Integer.class),
            required(row, "deterministic_seed", Long.class),
            AnnotationPilotStatus.valueOf(required(row, "status", String.class)),
            nullableTree(row.get("ready_snapshot", String.class)),
            row.get("snapshot_hash", String.class),
            row.get("sample_size_method", String.class),
            row.get("target_size", Integer.class),
            row.get("observed_size", Integer.class),
            row.get("remaining_size", Integer.class),
            required(row, "request_fingerprint", String.class),
            required(row, "aggregate_revision", Long.class),
            row.get("failure_code", String.class),
            required(row, "created_by", String.class),
            required(row, "correlation_id", UUID.class),
            instant(row, "created_at"), instant(row, "updated_at"),
            instantNullable(row, "ready_at")
        );
    }

    private static PilotSlot slot(Row row) {
        OffsetDateTime lease = row.get("lease_expires_at", OffsetDateTime.class);
        return new PilotSlot(
            required(row, "id", UUID.class),
            required(row, "pilot_id", UUID.class),
            required(row, "project_id", UUID.class),
            required(row, "evaluator_code", String.class),
            ComparisonSide.valueOf(required(row, "side", String.class)),
            required(row, "dataset_id", UUID.class),
            required(row, "dataset_revision_id", UUID.class),
            required(row, "profile_publication_id", UUID.class),
            new EvaluatorVersionRef(
                required(row, "evaluator_version_id", UUID.class),
                required(row, "evaluator_version_number", Integer.class),
                required(row, "artifact_digest", String.class),
                "FROZEN_PILOT_SLOT"
            ),
            required(row, "request_fingerprint", String.class),
            required(row, "idempotency_key_hash", String.class),
            RunSlotStatus.valueOf(required(row, "status", String.class)),
            row.get("test_run_id", UUID.class),
            row.get("run_profile_publication_id", UUID.class),
            row.get("lease_owner", String.class),
            lease == null ? null : lease.toInstant(),
            required(row, "fencing_token", Long.class),
            required(row, "aggregate_revision", Long.class),
            required(row, "attempt", Integer.class),
            row.get("failure_code", String.class)
        );
    }

    private JsonNode tree(String value) {
        try {
            return mapper.readTree(value);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Invalid persisted pilot JSON", error);
        }
    }

    private JsonNode nullableTree(String value) {
        return value == null ? null : tree(value);
    }

    private String write(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (JsonProcessingException error) {
            throw new IllegalArgumentException("Cannot serialize pilot value", error);
        }
    }

    private static double decimal(Row row, String column) {
        return required(row, column, BigDecimal.class).doubleValue();
    }

    private static Instant instant(Row row, String column) {
        return required(row, column, OffsetDateTime.class).toInstant();
    }

    private static Instant instantNullable(Row row, String column) {
        OffsetDateTime value = row.get(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static OffsetDateTime at(Instant value) {
        return Objects.requireNonNull(value, "instant").atOffset(ZoneOffset.UTC);
    }

    private static String worker(String value) {
        String result = value == null ? "evaluator-quality-pilot-worker"
            : value.trim();
        if (result.isEmpty() || result.length() > 255) {
            throw new IllegalArgumentException("invalid pilot worker id");
        }
        return result;
    }

    private static String failure(String value, String fallback) {
        String result = value == null ? fallback : value.trim();
        return result.matches("[A-Z][A-Z0-9_]{1,119}") ? result : fallback;
    }

    private static <T> T required(Row row, String column, Class<T> type) {
        return Objects.requireNonNull(row.get(column, type), column);
    }

    private record Receipt(UUID resourceId, String requestHash) {
    }
}
