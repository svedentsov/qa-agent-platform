package com.svedentsov.qa.pushquality.evaluatorquality.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetPort;
import com.svedentsov.qa.pushquality.dataset.application.PushDatasetTestRunPort;
import com.svedentsov.qa.pushquality.dataset.domain.PushDatasetContracts.*;
import com.svedentsov.qa.pushquality.dataset.infrastructure.PostgresPushDatasetRepository;
import com.svedentsov.qa.pushquality.dataset.infrastructure.PostgresPushDatasetTestRunRepository;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenAiExecution;
import com.svedentsov.qa.pushquality.evaluatorquality.application
    .PushGoldenDatasetAnnotationPort;
import com.svedentsov.qa.pushquality.infrastructure.r2dbc.PushR2dbcJsonCodec;
import io.r2dbc.spi.Row;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.application.PushQualityFailure
    .FailureKind.CONFLICT;

@Repository
public class PostgresPushGoldenDatasetAnnotationRepository
    implements PushGoldenDatasetAnnotationPort {

    private final PushDatasetPort regressionDatasets;
    private final PushDatasetTestRunPort regressionRevisions;
    private final PostgresPushGoldenExecutionCandidateRepository regressionCandidates;

    private static final String WAVE_SELECT = """
        SELECT wave.id, wave.golden_dataset_id, wave.project_id,
               wave.evaluator_code, wave.wave_number, wave.status,
               wave.target_size, wave.selected_size,
               (SELECT count(*)::INTEGER
                  FROM push_quality_golden_dataset_annotation_units unit
                 WHERE unit.wave_id = wave.id
                   AND unit.golden_dataset_id = wave.golden_dataset_id
                   AND unit.assignment_state = 'ADJUDICATED'
               ) AS adjudicated_size,
               wave.selection_hash, wave.source_purpose,
               wave.request_fingerprint,
               wave.aggregate_revision, dataset.aggregate_revision
                   AS dataset_revision,
               wave.created_at, wave.updated_at
          FROM push_quality_golden_dataset_waves wave
          JOIN push_quality_golden_datasets dataset
            ON dataset.id = wave.golden_dataset_id
           AND dataset.project_id = wave.project_id
           AND dataset.evaluator_code = wave.evaluator_code
        """;

    private static final String ASSIGNMENT_SELECT = """
        SELECT assignment.id, assignment.unit_id, assignment.wave_id,
               assignment.golden_dataset_id, assignment.project_id,
               assignment.evaluator_code, assignment.assignment_role,
               assignment.aggregate_revision,
               assignment.participant_user_id, unit.source_item_id,
               unit.ordinal, COALESCE(source.artifact_locator,candidate.artifact_locator) AS artifact_locator,
               unit.execution_candidate_id, candidate.artifact_hash AS execution_artifact_hash,
               candidate.expires_at AS execution_expires_at,
               assignment.lease_expires_at,
               (SELECT count(*)::INTEGER
                  FROM push_quality_golden_dataset_assignments completed
                  JOIN push_quality_golden_dataset_waves completed_wave
                    ON completed_wave.id=completed.wave_id
                   AND completed_wave.golden_dataset_id=completed.golden_dataset_id
                   AND completed_wave.project_id=completed.project_id
                 WHERE completed.golden_dataset_id =
                       assignment.golden_dataset_id
                   AND completed.project_id=assignment.project_id
                   AND completed_wave.source_purpose=assignment_wave.source_purpose
                   AND completed.participant_user_id =
                       assignment.participant_user_id
                   AND completed.status = 'SUBMITTED'
               ) AS completed_by_actor,
               (SELECT count(*)::INTEGER
                  FROM push_quality_golden_dataset_annotation_units total
                  JOIN push_quality_golden_dataset_waves total_wave
                    ON total_wave.id=total.wave_id
                   AND total_wave.golden_dataset_id=total.golden_dataset_id
                   AND total_wave.project_id=total.project_id
                 WHERE total.golden_dataset_id =
                       assignment.golden_dataset_id
                   AND total.project_id=assignment.project_id
                   AND total_wave.source_purpose=assignment_wave.source_purpose
               ) AS total_in_dataset
          FROM push_quality_golden_dataset_assignments assignment
          JOIN push_quality_golden_dataset_waves assignment_wave
            ON assignment_wave.id=assignment.wave_id
           AND assignment_wave.golden_dataset_id=assignment.golden_dataset_id
           AND assignment_wave.project_id=assignment.project_id
           AND assignment_wave.evaluator_code=assignment.evaluator_code
          JOIN push_quality_golden_dataset_annotation_units unit
            ON unit.id = assignment.unit_id
           AND unit.wave_id = assignment.wave_id
           AND unit.golden_dataset_id = assignment.golden_dataset_id
           AND unit.project_id = assignment.project_id
           AND unit.evaluator_code = assignment.evaluator_code
          LEFT JOIN push_quality_golden_dataset_source_items source
            ON source.id = unit.source_item_id
           AND source.golden_dataset_id = unit.golden_dataset_id
           AND source.project_id = unit.project_id
           AND source.evaluator_code = unit.evaluator_code
          LEFT JOIN push_quality_golden_execution_candidates candidate
            ON candidate.id=unit.execution_candidate_id
           AND candidate.golden_dataset_id=unit.golden_dataset_id
           AND candidate.project_id=unit.project_id
           AND candidate.evaluator_code=unit.evaluator_code
        """;

    private final DatabaseClient database;
    private final PushR2dbcJsonCodec json;
    private final TransactionalOperator transactions;

    public PostgresPushGoldenDatasetAnnotationRepository(
        DatabaseClient database,
        ObjectMapper mapper,
        ReactiveTransactionManager transactionManager
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.json = new PushR2dbcJsonCodec(
            Objects.requireNonNull(mapper, "mapper")
        );
        this.transactions = TransactionalOperator.create(
            Objects.requireNonNull(transactionManager, "transactionManager")
        );
        this.regressionDatasets = new PostgresPushDatasetRepository(database, mapper, transactionManager);
        this.regressionRevisions = new PostgresPushDatasetTestRunRepository(database, mapper, transactionManager);
        this.regressionCandidates = new PostgresPushGoldenExecutionCandidateRepository(database, transactionManager);
    }

    @Override
    public Mono<RegressionRevision> findRegressionRevision(UUID projectId, UUID goldenDatasetId, UUID waveId) {
        return database.sql("""
            SELECT dataset_id,revision_id,content_hash FROM push_quality_golden_regression_revisions
            WHERE project_id=:project AND golden_dataset_id=:golden AND wave_id=:wave
            """).bind("project",projectId).bind("golden",goldenDatasetId).bind("wave",waveId)
            .map((row,ignored)->new RegressionRevision(waveId,row.get("dataset_id",UUID.class),
                row.get("revision_id",UUID.class),row.get("content_hash",String.class),true)).one();
    }

    @Override
    public Mono<RegressionRevision> finalizeRegression(FinalizeRegression command) {
        if (command.items().size() > 100 || command.expectedWaveRevision() < 1) {
            return Mono.error(new PushQualityFailure(CONFLICT, "GOLDEN_REGRESSION_FINALIZATION_INVALID"));
        }
        return transactions.transactional(Mono.defer(() -> lock(command.projectId(), command.goldenDatasetId(), 76931)
            .then(resolveActor(command.projectId(), command.goldenDatasetId(), command.actorUserId(),
                command.aiExecution() == null ? null : command.aiExecution().principalGrantId(), false, true))
            .flatMap(actor -> database.sql("""
                    SELECT dataset_id,revision_id,content_hash,request_fingerprint,idempotency_key_hash
                    FROM push_quality_golden_regression_revisions
                    WHERE wave_id=:wave AND project_id=:project AND golden_dataset_id=:golden
                    """).bind("wave",command.waveId()).bind("project",command.projectId()).bind("golden",command.goldenDatasetId())
                .map((row, ignored) -> {
                    if (!command.requestFingerprint().equals(row.get("request_fingerprint",String.class))
                        || !command.idempotencyKeyHash().equals(row.get("idempotency_key_hash",String.class))) {
                        throw new PushQualityFailure(CONFLICT,"GOLDEN_REGRESSION_FINALIZATION_IDEMPOTENCY_CONFLICT");
                    }
                    return new RegressionRevision(command.waveId(),row.get("dataset_id",UUID.class),
                        row.get("revision_id",UUID.class),row.get("content_hash",String.class),true);
                }).one()
                .switchIfEmpty(Mono.defer(() -> finalizeRegressionOnce(command, actor.userId()))))));
    }

    private Mono<RegressionRevision> finalizeRegressionOnce(FinalizeRegression command, UUID actor) {
        if (command.items().isEmpty()) return Mono.error(new PushQualityFailure(CONFLICT,"GOLDEN_REGRESSION_FINALIZATION_INVALID"));
        return database.sql("""
                SELECT wave.id FROM push_quality_golden_dataset_waves wave
                JOIN push_quality_golden_datasets dataset ON dataset.id=wave.golden_dataset_id AND dataset.project_id=wave.project_id
                WHERE wave.id=:wave AND wave.project_id=:project AND wave.golden_dataset_id=:golden
                  AND wave.source_purpose='EXECUTION_REGRESSION' AND wave.status IN ('LABELING','ADJUDICATING')
                  AND wave.aggregate_revision=:revision AND wave.selected_size=:size
                  AND dataset.status NOT IN ('BLOCKED','CANCELLED','SUPERSEDED')
                  AND EXISTS (SELECT 1 FROM push_quality_golden_dataset_participants participant
                      JOIN iam_users principal ON principal.id=participant.participant_user_id AND principal.status='ACTIVE'
                      WHERE participant.golden_dataset_id=dataset.id AND participant.project_id=dataset.project_id
                        AND participant.evaluator_code=dataset.evaluator_code AND participant.participant_user_id=:actor
                        AND participant.participant_role='CURATOR' AND participant.revoked_at IS NULL)
                FOR UPDATE OF wave,dataset
                """).bind("wave",command.waveId()).bind("project",command.projectId()).bind("golden",command.goldenDatasetId())
            .bind("revision",command.expectedWaveRevision()).bind("size",command.items().size()).bind("actor",actor)
            .map((row, ignored)->row.get("id",UUID.class)).one()
            .switchIfEmpty(Mono.error(new PushQualityFailure(CONFLICT,"GOLDEN_REGRESSION_FINALIZATION_STALE")))
            .then(database.sql("""
                SELECT candidate.id FROM push_quality_golden_execution_candidates candidate
                JOIN push_quality_golden_dataset_annotation_units unit ON unit.execution_candidate_id=candidate.id
                  AND unit.project_id=candidate.project_id AND unit.golden_dataset_id=candidate.golden_dataset_id
                WHERE unit.wave_id=:wave AND unit.project_id=:project AND unit.golden_dataset_id=:golden
                ORDER BY candidate.id FOR UPDATE OF candidate
                """).bind("wave",command.waveId()).bind("project",command.projectId()).bind("golden",command.goldenDatasetId())
                .map((row,ignored)->row.get("id",UUID.class)).all().then())
            .then(regressionCandidates.adjudicatedSources(command.projectId(),command.goldenDatasetId(),command.waveId()).collectList())
            .flatMap(sources -> {
                if (!sources.equals(command.items().stream().map(RegressionItem::source).toList())) {
                    return Mono.error(new PushQualityFailure(CONFLICT,"GOLDEN_REGRESSION_FINALIZATION_SOURCE_CHANGED"));
                }
                return command.aiExecution() == null ? Mono.just(actor) : recordAiExecution(command.projectId(),command.goldenDatasetId(),
                    "FINALIZE_REGRESSION",command.waveId(),command.contentHash(),command.requestFingerprint(),command.idempotencyKeyHash(),
                    command.actorUserId(),command.occurredAt(),command.aiExecution(),"CURATOR").map(EffectiveActor::userId);
            })
            .flatMap(verified -> regressionDatasets.createDataset(new PushDatasetPort.CreateDatasetCommand(command.datasetId(),command.projectId(),
                "Golden regression " + command.waveId(),"Execution-derived adjudicated regression; not independent control",
                DatasetPurpose.REGRESSION,verified.toString(),command.occurredAt()))
                .thenMany(Flux.fromIterable(command.items()).concatMap(item -> {
                    Decision decision = switch (item.source().finalLabel()) {
                        case "PASS" -> Decision.PASS;
                        case "FAIL" -> Decision.BLOCK;
                        case "NOT_APPLICABLE" -> Decision.ABSTAIN;
                        default -> throw new PushQualityFailure(CONFLICT,"GOLDEN_REGRESSION_ORACLE_INVALID");
                    };
                    var oracle = new Oracle(decision,Map.of(item.source().evaluatorCode(),new EvaluatorExpectation(decision,null,null,java.util.List.of())));
                    return regressionDatasets.createItem(new PushDatasetPort.CreateItemCommand(item.source().unitId(),command.projectId(),command.datasetId(),
                        "Regression " + item.source().ordinal(),item.input(),oracle,LabelStatus.ADJUDICATED,verified.toString(),command.occurredAt()));
                })).then(regressionRevisions.createRevision(new PushDatasetTestRunPort.CreateRevisionCommand(command.revisionId(),command.projectId(),
                    command.datasetId(),1L+command.items().size(),command.contentHash(),verified.toString(),command.occurredAt()))))
            .switchIfEmpty(Mono.error(new PushQualityFailure(CONFLICT,"GOLDEN_REGRESSION_REVISION_NOT_CREATED")))
            .flatMap(revision -> approveRegressionCandidates(command).then(database.sql("""
                INSERT INTO push_quality_golden_regression_revisions(wave_id,project_id,golden_dataset_id,dataset_id,revision_id,
                    content_hash,request_fingerprint,idempotency_key_hash,source_manifest,created_at)
                VALUES(:wave,:project,:golden,:dataset,:revision,:hash,:fingerprint,:key,CAST(:manifest AS JSONB),:now)
                """).bind("wave",command.waveId()).bind("project",command.projectId()).bind("golden",command.goldenDatasetId())
                .bind("dataset",command.datasetId()).bind("revision",revision.id()).bind("hash",command.contentHash())
                .bind("fingerprint",command.requestFingerprint()).bind("key",command.idempotencyKeyHash())
                .bind("manifest",json.write(command.items().stream().map(RegressionItem::source).toList(),"regressionSources"))
                .bind("now",at(command.occurredAt())).fetch().rowsUpdated()
                .then(database.sql("""
                    UPDATE push_quality_golden_dataset_waves SET status='READY',adjudicated_size=selected_size,
                        aggregate_revision=aggregate_revision+1,updated_at=:now,updated_by=:actor
                    WHERE id=:wave AND aggregate_revision=:revision
                    """).bind("now",at(command.occurredAt())).bind("actor",actor.toString()).bind("wave",command.waveId())
                    .bind("revision",command.expectedWaveRevision()).fetch().rowsUpdated())
                .flatMap(count -> count == 1 ? Mono.just(new RegressionRevision(command.waveId(),command.datasetId(),revision.id(),command.contentHash(),false))
                    : Mono.error(new PushQualityFailure(CONFLICT,"GOLDEN_REGRESSION_FINALIZATION_STALE")))));
    }

    private Mono<Void> approveRegressionCandidates(FinalizeRegression command) {
        // APPROVED means reviewed for regression reuse, never PASS or independent control eligibility.
        return database.sql("""
            UPDATE push_quality_golden_execution_candidates candidate
            SET status='APPROVED',revision=revision+1
            FROM push_quality_golden_dataset_annotation_units unit
            WHERE unit.execution_candidate_id=candidate.id AND unit.project_id=candidate.project_id
              AND unit.golden_dataset_id=candidate.golden_dataset_id AND unit.evaluator_code=candidate.evaluator_code
              AND unit.wave_id=:wave AND unit.project_id=:project AND unit.golden_dataset_id=:golden
              AND unit.assignment_state='ADJUDICATED' AND candidate.status IN ('PENDING_REVIEW','IN_REVIEW')
              AND candidate.expires_at>clock_timestamp() AND NOT candidate.control_eligible
              AND candidate.source_classification='EXECUTION_DERIVED'
            """).bind("wave",command.waveId()).bind("project",command.projectId()).bind("golden",command.goldenDatasetId())
            .fetch().rowsUpdated().flatMap(count -> count==command.items().size() ? Mono.<Void>empty()
                : Mono.error(new PushQualityFailure(CONFLICT,"GOLDEN_REGRESSION_CANDIDATE_FINALIZATION_INCOMPLETE")));
    }

    @Override
    public Mono<DatasetContext> findContext(
        UUID projectId,
        UUID goldenDatasetId
    ) {
        return database.sql("""
                SELECT id, project_id, evaluator_code, status,
                       required_target, maximum_target, labeled_count,
                       current_wave_number, aggregate_revision
                  FROM push_quality_golden_datasets
                 WHERE id = :goldenDatasetId
                   AND project_id = :projectId
                """)
            .bind("goldenDatasetId", goldenDatasetId)
            .bind("projectId", projectId)
            .map((row, ignored) -> new DatasetContext(
                required(row, "id", UUID.class),
                required(row, "project_id", UUID.class),
                required(row, "evaluator_code", String.class),
                required(row, "status", String.class),
                number(row, "required_target"),
                number(row, "maximum_target"),
                number(row, "labeled_count"),
                number(row, "current_wave_number"),
                required(row, "aggregate_revision", Long.class)
            )).one();
    }

    @Override
    public Mono<Integer> nextRegressionWaveNumber(UUID projectId, UUID goldenDatasetId) {
        return database.sql("""
                SELECT COALESCE(max(wave_number), 0) + 1 AS next_number
                FROM push_quality_golden_dataset_waves
                WHERE project_id=:project AND golden_dataset_id=:dataset
                  AND source_purpose='EXECUTION_REGRESSION'
                """).bind("project", projectId).bind("dataset", goldenDatasetId)
            .map((row, ignored) -> number(row, "next_number")).one();
    }

    @Override
    public Flux<EligibleSource> listEligibleSources(
        UUID projectId,
        UUID goldenDatasetId
    ) {
        return database.sql("""
                SELECT source.id, source.ordinal, source.source_created_at,
                       source.content_sha256, source.slice_codes,
                       source.artifact_locator
                  FROM push_quality_golden_dataset_source_items source
                 WHERE source.project_id = :projectId
                   AND source.golden_dataset_id = :goldenDatasetId
                   AND source.eligibility_status = 'ELIGIBLE'
                   AND NOT EXISTS (
                       SELECT 1
                         FROM push_quality_golden_dataset_annotation_units unit
                        WHERE unit.golden_dataset_id = source.golden_dataset_id
                          AND unit.source_item_id = source.id
                   )
                 ORDER BY source.source_created_at, source.import_id,
                          source.ordinal, source.id
                """)
            .bind("projectId", projectId)
            .bind("goldenDatasetId", goldenDatasetId)
            .map((row, ignored) -> new EligibleSource(
                required(row, "id", UUID.class),
                number(row, "ordinal"),
                instant(row, "source_created_at"),
                required(row, "content_sha256", String.class),
                json.read(row.get("slice_codes"), "slice_codes"),
                required(row, "artifact_locator", String.class)
            )).all();
    }

    @Override
    public Mono<Wave> findWave(
        UUID projectId,
        UUID goldenDatasetId,
        UUID waveId
    ) {
        return database.sql(WAVE_SELECT + """
                 WHERE wave.id = :waveId
                   AND wave.golden_dataset_id = :goldenDatasetId
                   AND wave.project_id = :projectId
                """)
            .bind("waveId", waveId)
            .bind("goldenDatasetId", goldenDatasetId)
            .bind("projectId", projectId)
            .map((row, ignored) -> wave(row, false))
            .one();
    }

    @Override
    public Mono<Wave> findCurrentWave(
        UUID projectId,
        UUID goldenDatasetId
    ) {
        return database.sql(WAVE_SELECT + """
                 WHERE wave.golden_dataset_id = :goldenDatasetId
                   AND wave.project_id = :projectId
                   AND wave.source_purpose = 'INDEPENDENT_SOURCE'
                 ORDER BY wave.wave_number DESC
                 LIMIT 1
                """)
            .bind("goldenDatasetId", goldenDatasetId)
            .bind("projectId", projectId)
            .map((row, ignored) -> wave(row, false))
            .one();
    }

    @Override
    public Mono<Wave> startWave(StartWave command) {
        return transactions.transactional(Mono.defer(() ->
            effectiveStartWave(command)
                .flatMap(effective -> lock(
                    effective.projectId(), effective.goldenDatasetId(), 76931
                )
                .then(findWaveCommand(effective))
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty())
                .flatMap(existing -> {
                    if (existing.isPresent()) {
                        return existing.get().requestFingerprint().equals(
                            effective.requestFingerprint()
                        ) && existing.get().sourcePurpose() == effective.sourcePurpose() ? findWave(
                            effective.projectId(),
                            effective.goldenDatasetId(),
                            existing.get().waveId()
                        ).map(Wave::replayed) : Mono.empty();
                    }
                    return lockDatasetForWave(effective)
                        .flatMap(context -> validateWaveCommand(
                            effective, context
                        ) ? insertWave(effective)
                            .thenMany(Flux.fromIterable(effective.units())
                                .concatMap(unit -> insertUnit(
                                    effective, unit
                                )))
                            .then(insertAssignments(effective))
                            .then(activateWave(effective))
                            .then(waveSelectionHash(effective.id()))
                            .flatMap(selectionHash -> effective.sourcePurpose() == SourcePurpose.EXECUTION_REGRESSION
                                // The wave/selection and AI execution journal own this operation.
                                // Regression review cannot advance independent dataset state/evidence.
                                ? Mono.<Void>empty() : activateDataset(
                                    effective, context.status()
                                )
                                .flatMap(datasetRevision -> insertWaveEvent(
                                    effective, context.status(),
                                    datasetRevision, selectionHash
                                )))
                            .then(findWave(
                                effective.projectId(),
                                effective.goldenDatasetId(), effective.id()
                            ))
                            : Mono.empty());
                }))
        )).onErrorMap(
            DataIntegrityViolationException.class,
            ignored -> new PushQualityFailure(
                CONFLICT, "GOLDEN_DATASET_WAVE_CONSTRAINT_CONFLICT"
            )
        );
    }

    private record WaveCommand(UUID waveId, String requestFingerprint, SourcePurpose sourcePurpose) {
    }

    private Mono<WaveCommand> findWaveCommand(StartWave command) {
        return database.sql("""
                SELECT id, request_fingerprint, source_purpose
                  FROM push_quality_golden_dataset_waves
                 WHERE golden_dataset_id = :goldenDatasetId
                   AND created_by = :actorId
                   AND idempotency_key_hash = :idempotencyKeyHash
                """)
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("actorId", command.actorId())
            .bind("idempotencyKeyHash", command.idempotencyKeyHash())
            .map((row, ignored) -> new WaveCommand(
                required(row, "id", UUID.class),
                required(row, "request_fingerprint", String.class),
                SourcePurpose.valueOf(required(row, "source_purpose", String.class))
            )).one();
    }

    private Mono<DatasetContext> lockDatasetForWave(StartWave command) {
        return database.sql("""
                SELECT dataset.id, dataset.project_id,
                       dataset.evaluator_code, dataset.status,
                       dataset.required_target, dataset.maximum_target,
                       dataset.labeled_count,
                       CASE WHEN :regression THEN (
                           SELECT coalesce(max(regression_wave.wave_number),0)
                           FROM push_quality_golden_dataset_waves regression_wave
                           WHERE regression_wave.golden_dataset_id=dataset.id
                             AND regression_wave.project_id=dataset.project_id
                             AND regression_wave.source_purpose='EXECUTION_REGRESSION'
                       ) ELSE dataset.current_wave_number END AS current_wave_number,
                       dataset.aggregate_revision
                  FROM push_quality_golden_datasets dataset
                  JOIN push_quality_golden_dataset_participants curator
                    ON curator.golden_dataset_id = dataset.id
                   AND curator.project_id = dataset.project_id
                   AND curator.evaluator_code = dataset.evaluator_code
                   AND curator.participant_role = 'CURATOR'
                   AND curator.participant_user_id = :actorUserId
                   AND curator.revoked_at IS NULL
                 WHERE dataset.id = :goldenDatasetId
                   AND dataset.project_id = :projectId
                   AND dataset.evaluator_code = :evaluatorCode
                   AND ((:regression AND dataset.status NOT IN ('BLOCKED','CANCELLED','SUPERSEDED'))
                     OR (NOT :regression AND dataset.status IN ('CORPUS_FROZEN','INSUFFICIENT_EVIDENCE')))
                   AND dataset.aggregate_revision = :expectedRevision
                 FOR UPDATE OF dataset
                """)
            .bind("actorUserId", command.actorUserId())
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("projectId", command.projectId())
            .bind("evaluatorCode", command.evaluatorCode())
            .bind("expectedRevision", command.expectedDatasetRevision())
            .bind("regression", command.sourcePurpose() == SourcePurpose.EXECUTION_REGRESSION)
            .map((row, ignored) -> new DatasetContext(
                required(row, "id", UUID.class),
                required(row, "project_id", UUID.class),
                required(row, "evaluator_code", String.class),
                required(row, "status", String.class),
                number(row, "required_target"),
                number(row, "maximum_target"),
                number(row, "labeled_count"),
                number(row, "current_wave_number"),
                required(row, "aggregate_revision", Long.class)
            )).one();
    }

    private static boolean validateWaveCommand(
        StartWave command,
        DatasetContext context
    ) {
        if (command.sourcePurpose() == SourcePurpose.EXECUTION_REGRESSION) {
            return command.waveNumber() == context.currentWaveNumber() + 1
                && command.targetSize() >= 1 && command.targetSize() <= 100
                && command.units().size() == command.targetSize()
                && command.units().stream().allMatch(unit -> unit.sourceItemId() == null && unit.executionCandidateId() != null)
                && command.units().stream().map(WaveUnit::id).distinct().count() == command.targetSize()
                && command.units().stream().map(WaveUnit::executionCandidateId).distinct().count() == command.targetSize();
        }
        int requiredWaveSize = context.currentWaveNumber() == 0
            ? context.requiredTarget()
            : PushGoldenDatasetAnnotationPort.TARGET_INCREMENT;
        return command.sourcePurpose() == SourcePurpose.INDEPENDENT_SOURCE
            && command.waveNumber() == context.currentWaveNumber() + 1
            && command.targetSize() == requiredWaveSize
            && context.labeledCount() + command.targetSize()
                <= context.maximumTarget()
            && command.units().size() == command.targetSize()
            && command.units().stream().allMatch(unit -> unit.executionCandidateId() == null)
            && command.units().stream().map(WaveUnit::id).distinct().count()
                == command.targetSize()
            && command.units().stream().map(WaveUnit::sourceItemId)
                .distinct().count() == command.targetSize();
    }

    private Mono<Void> insertWave(StartWave command) {
        return database.sql("""
                INSERT INTO push_quality_golden_dataset_waves (
                    id, golden_dataset_id, project_id, evaluator_code,
                    wave_number, status, target_size, selected_size,
                    adjudicated_size, aggregate_revision,
                    request_fingerprint, idempotency_key_hash,
                    created_by, created_at, updated_by, updated_at, source_purpose
                ) VALUES (
                    :id, :goldenDatasetId, :projectId, :evaluatorCode,
                    :waveNumber, 'DRAFT', :targetSize, 0, 0, 1,
                    :requestFingerprint, :idempotencyKeyHash,
                    :actorId, :occurredAt, :actorId, :occurredAt, :sourcePurpose
                )
                """)
            .bind("id", command.id())
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("projectId", command.projectId())
            .bind("evaluatorCode", command.evaluatorCode())
            .bind("waveNumber", command.waveNumber())
            .bind("sourcePurpose", command.sourcePurpose().name())
            .bind("targetSize", command.targetSize())
            .bind("requestFingerprint", command.requestFingerprint())
            .bind("idempotencyKeyHash", command.idempotencyKeyHash())
            .bind("actorId", command.actorId())
            .bind("occurredAt", at(command.occurredAt()))
            .fetch().rowsUpdated().filter(count -> count == 1).then();
    }

    private Mono<Void> insertUnit(StartWave command, WaveUnit unit) {
        var query = database.sql("""
                INSERT INTO push_quality_golden_dataset_annotation_units (
                    id, wave_id, golden_dataset_id, project_id,
                    evaluator_code, source_item_id, execution_candidate_id, ordinal,
                    frozen_input_hash, slice_codes, assignment_state,
                    created_at
                ) VALUES (
                    :id, :waveId, :goldenDatasetId, :projectId,
                    :evaluatorCode, :sourceItemId, :executionCandidateId, :ordinal,
                    :frozenInputHash, CAST(:sliceCodes AS JSONB),
                    'AVAILABLE', :createdAt
                )
                """)
            .bind("id", unit.id()).bind("waveId", command.id())
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("projectId", command.projectId())
            .bind("evaluatorCode", command.evaluatorCode())
            .bind("ordinal", unit.ordinal())
            .bind("frozenInputHash", unit.frozenInputHash())
            .bind("sliceCodes", json.write(unit.sliceCodes(), "sliceCodes"))
            .bind("createdAt", at(command.occurredAt()));
        query = unit.sourceItemId() == null ? query.bindNull("sourceItemId", UUID.class)
            : query.bind("sourceItemId", unit.sourceItemId());
        query = unit.executionCandidateId() == null ? query.bindNull("executionCandidateId", UUID.class)
            : query.bind("executionCandidateId", unit.executionCandidateId());
        return query.fetch().rowsUpdated().flatMap(count -> count == 1 ? Mono.<Void>empty()
            : Mono.error(new PushQualityFailure(CONFLICT, "GOLDEN_DATASET_UNIT_NOT_INSERTED")));
    }

    private Mono<Void> insertAssignments(StartWave command) {
        return database.sql("""
                INSERT INTO push_quality_golden_dataset_assignments (
                    id, unit_id, wave_id, golden_dataset_id, project_id,
                    evaluator_code, participant_id, participant_user_id,
                    assignment_role, status, aggregate_revision,
                    created_at, updated_at
                )
                SELECT md5(unit.id::TEXT || ':' ||
                           participant.participant_role)::UUID,
                       unit.id, unit.wave_id, unit.golden_dataset_id,
                       unit.project_id, unit.evaluator_code,
                       participant.id, participant.participant_user_id,
                       participant.participant_role, 'AVAILABLE', 1,
                       :createdAt, :createdAt
                  FROM push_quality_golden_dataset_annotation_units unit
                  JOIN push_quality_golden_dataset_participants participant
                    ON participant.golden_dataset_id = unit.golden_dataset_id
                   AND participant.project_id = unit.project_id
                   AND participant.evaluator_code = unit.evaluator_code
                   AND participant.participant_role IN (
                       'REVIEWER_A', 'REVIEWER_B', 'ADJUDICATOR'
                   )
                   AND participant.revoked_at IS NULL
                 WHERE unit.wave_id = :waveId
                   AND unit.golden_dataset_id = :goldenDatasetId
                """)
            .bind("createdAt", at(command.occurredAt()))
            .bind("waveId", command.id())
            .bind("goldenDatasetId", command.goldenDatasetId())
            .fetch().rowsUpdated()
            .flatMap(count -> count == (long) command.targetSize() * 3L
                ? Mono.<Void>empty()
                : Mono.error(new PushQualityFailure(CONFLICT,
                    "GOLDEN_DATASET_REVIEWER_ASSIGNMENTS_INCOMPLETE")));
    }

    private Mono<Void> activateWave(StartWave command) {
        return database.sql("""
                UPDATE push_quality_golden_dataset_waves
                   SET status = 'LABELING', selected_size = :targetSize,
                       selection_manifest = CAST(:selectionManifest AS JSONB),
                       selection_hash = encode(digest(convert_to(
                           CAST(:selectionManifest AS JSONB)::TEXT, 'UTF8'
                       ), 'sha256'), 'hex'),
                       aggregate_revision = aggregate_revision + 1,
                       updated_by = :actorId, updated_at = :updatedAt
                 WHERE id = :waveId
                   AND golden_dataset_id = :goldenDatasetId
                   AND status = 'DRAFT'
                   AND aggregate_revision = 1
                """)
            .bind("targetSize", command.targetSize())
            .bind("selectionManifest", json.write(
                command.selectionManifest(), "selectionManifest"
            ))
            .bind("actorId", command.actorId())
            .bind("updatedAt", at(command.occurredAt()))
            .bind("waveId", command.id())
            .bind("goldenDatasetId", command.goldenDatasetId())
            .fetch().rowsUpdated().filter(count -> count == 1).then();
    }

    private Mono<Long> activateDataset(StartWave command, String fromStatus) {
        return database.sql("""
                UPDATE push_quality_golden_datasets
                   SET status = 'LABELING',
                       current_wave_number = :waveNumber,
                       aggregate_revision = aggregate_revision + 1,
                       updated_by = :actorId, updated_at = :updatedAt
                 WHERE id = :goldenDatasetId
                   AND project_id = :projectId
                   AND evaluator_code = :evaluatorCode
                   AND status = :fromStatus
                   AND aggregate_revision = :expectedRevision
             RETURNING aggregate_revision
                """)
            .bind("waveNumber", command.waveNumber())
            .bind("actorId", command.actorId())
            .bind("updatedAt", at(command.occurredAt()))
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("projectId", command.projectId())
            .bind("evaluatorCode", command.evaluatorCode())
            .bind("fromStatus", fromStatus)
            .bind("expectedRevision", command.expectedDatasetRevision())
            .map((row, ignored) -> required(
                row, "aggregate_revision", Long.class
            )).one();
    }

    private Mono<Void> insertWaveEvent(
        StartWave command,
        String fromStatus,
        long datasetRevision,
        String selectionHash
    ) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("schemaVersion",
            "push-quality-golden-dataset-event-v1");
        snapshot.put("eventType", "GOLDEN_DATASET_LABELING_STARTED");
        snapshot.put("goldenDatasetId", command.goldenDatasetId());
        snapshot.put("evaluatorCode", command.evaluatorCode());
        snapshot.put("waveId", command.id());
        snapshot.put("waveNumber", command.waveNumber());
        snapshot.put("sourcePurpose", command.sourcePurpose().name());
        snapshot.put("targetSize", command.targetSize());
        snapshot.put("selectionHash", selectionHash);
        snapshot.put("requestFingerprint", command.requestFingerprint());
        return insertDatasetEvent(
            command.eventId(), command.goldenDatasetId(),
            command.projectId(), command.evaluatorCode(), datasetRevision,
            "GOLDEN_DATASET_LABELING_STARTED", fromStatus, "LABELING",
            snapshot, command.actorId(), command.correlationId(),
            command.occurredAt()
        );
    }

    private Mono<String> waveSelectionHash(UUID waveId) {
        return database.sql("""
                SELECT selection_hash
                  FROM push_quality_golden_dataset_waves
                 WHERE id = :waveId
                """)
            .bind("waveId", waveId)
            .map((row, ignored) -> required(
                row, "selection_hash", String.class
            )).one();
    }

    @Override
    public Mono<Assignment> claim(ClaimAssignment command) {
        return transactions.transactional(Mono.defer(() ->
            effectiveClaim(command)
                .flatMap(effective -> expireStale(effective)
                .then(claimExisting(effective, null))
                .switchIfEmpty(Mono.defer(() -> claimAvailable(effective, null)))
                .flatMap(id -> findAssignment(id))
                )
        ));
    }

    @Override
    public Mono<List<Assignment>> claimExactPacket(
        com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenInferencePort.Lease lease,
        ClaimAssignment command, List<UUID> assignmentIds
    ) {
        List<UUID> ids = List.copyOf(assignmentIds);
        if (ids.isEmpty() || ids.size() > 100 || ids.stream().distinct().count() != ids.size()
            || command.aiPrincipalGrantId() == null || !lease.projectId().equals(command.projectId())) {
            return Mono.error(new PushQualityFailure(CONFLICT, "GOLDEN_NATIVE_PACKET_CLAIM_INVALID"));
        }
        return transactions.transactional(database.sql("""
                SELECT run.id FROM push_quality_golden_pipeline_runs run
                JOIN push_quality_golden_datasets dataset
                  ON dataset.program_id=run.program_id AND dataset.project_id=run.project_id
                WHERE run.id=:runId AND run.program_id=:programId AND run.project_id=:projectId
                  AND run.worker_id=:workerId AND run.fencing_token=:token AND run.fence_generation=:generation
                  AND run.status='RUNNING' AND run.lease_until>clock_timestamp()
                  AND dataset.id=:datasetId AND dataset.authority_model='AI_OPERATED'
                FOR UPDATE OF run
                """).bind("runId",lease.runId()).bind("programId",lease.programId()).bind("projectId",lease.projectId())
            .bind("workerId",lease.workerId()).bind("token",lease.fencingToken()).bind("generation",lease.fenceGeneration())
            .bind("datasetId",command.goldenDatasetId()).map((row, ignored) -> row.get("id",UUID.class)).one()
            .switchIfEmpty(Mono.error(new PushQualityFailure(CONFLICT,"GOLDEN_NATIVE_PACKET_OWNER_LOST")))
            .then(effectiveClaim(command)).flatMap(effective -> expireStale(effective)
                .thenMany(Flux.fromIterable(ids).concatMap(id -> claimExisting(effective,id)
                    .switchIfEmpty(Mono.defer(() -> claimAvailable(effective,id)))
                    .flatMap(this::findAssignment)
                    .switchIfEmpty(Mono.error(new PushQualityFailure(CONFLICT,"GOLDEN_NATIVE_PACKET_ASSIGNMENT_UNAVAILABLE")))))
                .collectList()));
    }

    private Mono<Void> expireStale(ClaimAssignment command) {
        return database.sql("""
                UPDATE push_quality_golden_dataset_assignments
                   SET status = 'EXPIRED',
                       aggregate_revision = aggregate_revision + 1,
                       updated_at = :now
                 WHERE project_id = :projectId
                   AND golden_dataset_id = :goldenDatasetId
                   AND participant_user_id = :actorUserId
                   AND status = 'CLAIMED'
                   AND lease_expires_at <= :now
                """)
            .bind("now", at(command.now()))
            .bind("projectId", command.projectId())
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("actorUserId", command.actorUserId())
            .fetch().rowsUpdated().then();
    }

    private Mono<UUID> claimExisting(ClaimAssignment command, UUID exactAssignmentId) {
        var statement = database.sql("""
                WITH candidate AS MATERIALIZED (
                    SELECT assignment.id
                      FROM push_quality_golden_dataset_assignments assignment
                      JOIN push_quality_golden_dataset_annotation_units unit
                        ON unit.id = assignment.unit_id
                       AND unit.golden_dataset_id =
                           assignment.golden_dataset_id
                      JOIN push_quality_golden_dataset_waves wave
                        ON wave.id = assignment.wave_id
                       AND wave.golden_dataset_id =
                           assignment.golden_dataset_id
                     WHERE assignment.project_id = :projectId
                       AND assignment.golden_dataset_id = :goldenDatasetId
                       AND assignment.participant_user_id = :actorUserId
                       AND assignment.status IN ('CLAIMED', 'EXPIRED')
                       AND (CAST(:exactAssignmentId AS UUID) IS NULL OR assignment.id=:exactAssignmentId)
                       AND (unit.execution_candidate_id IS NULL OR EXISTS (
                           SELECT 1 FROM push_quality_golden_execution_candidates source_candidate
                           WHERE source_candidate.id=unit.execution_candidate_id
                             AND source_candidate.project_id=assignment.project_id
                             AND source_candidate.golden_dataset_id=assignment.golden_dataset_id
                             AND source_candidate.evaluator_code=assignment.evaluator_code
                             AND source_candidate.expires_at>clock_timestamp()
                             AND source_candidate.status IN ('PENDING_REVIEW','IN_REVIEW')
                       ))
                       AND (:adjudicator = FALSE
                            AND assignment.assignment_role IN (
                                'REVIEWER_A', 'REVIEWER_B'
                            )
                            AND wave.status IN ('LABELING','ADJUDICATING')
                            AND unit.assignment_state IN (
                                'AVAILABLE', 'CLAIMED'
                            )
                            OR :adjudicator = TRUE
                            AND assignment.assignment_role = 'ADJUDICATOR'
                            AND wave.status = 'ADJUDICATING'
                            AND unit.assignment_state = 'DISAGREEMENT')
                     ORDER BY unit.ordinal, assignment.id
                     FOR UPDATE OF assignment SKIP LOCKED
                     LIMIT 1
                )
                UPDATE push_quality_golden_dataset_assignments assignment
                   SET status = 'CLAIMED',
                       lease_token_hash = :leaseTokenHash,
                       aggregate_revision = assignment.aggregate_revision + 1,
                       claimed_at = :now, lease_expires_at = :leaseExpiresAt,
                       submitted_at = NULL, updated_at = :now
                  FROM candidate
                 WHERE assignment.id = candidate.id
             RETURNING assignment.id
                """)
            .bind("projectId", command.projectId())
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("actorUserId", command.actorUserId())
            .bind("adjudicator", command.adjudicator())
            .bind("leaseTokenHash", command.leaseTokenHash())
            .bind("now", at(command.now()))
            .bind("leaseExpiresAt", at(command.now().plus(command.leaseDuration())));
        statement = exactAssignmentId == null ? statement.bindNull("exactAssignmentId",UUID.class)
            : statement.bind("exactAssignmentId",exactAssignmentId);
        return statement
            .map((row, ignored) -> required(row, "id", UUID.class))
            .one();
    }

    private Mono<UUID> claimAvailable(ClaimAssignment command, UUID exactAssignmentId) {
        var statement = database.sql("""
                WITH candidate AS MATERIALIZED (
                    SELECT assignment.id, unit.id AS unit_id,
                           unit.assignment_state
                      FROM push_quality_golden_dataset_assignments assignment
                      JOIN push_quality_golden_dataset_annotation_units unit
                        ON unit.id = assignment.unit_id
                       AND unit.wave_id = assignment.wave_id
                       AND unit.golden_dataset_id =
                           assignment.golden_dataset_id
                       AND unit.project_id = assignment.project_id
                      JOIN push_quality_golden_dataset_waves wave
                        ON wave.id = assignment.wave_id
                       AND wave.golden_dataset_id =
                           assignment.golden_dataset_id
                       AND wave.project_id = assignment.project_id
                     WHERE assignment.project_id = :projectId
                       AND assignment.golden_dataset_id = :goldenDatasetId
                       AND assignment.participant_user_id = :actorUserId
                       AND assignment.status = 'AVAILABLE'
                       AND (CAST(:exactAssignmentId AS UUID) IS NULL OR assignment.id=:exactAssignmentId)
                       AND (unit.execution_candidate_id IS NULL OR EXISTS (
                           SELECT 1 FROM push_quality_golden_execution_candidates source_candidate
                           WHERE source_candidate.id=unit.execution_candidate_id
                             AND source_candidate.project_id=assignment.project_id
                             AND source_candidate.golden_dataset_id=assignment.golden_dataset_id
                             AND source_candidate.evaluator_code=assignment.evaluator_code
                             AND source_candidate.expires_at>clock_timestamp()
                             AND source_candidate.status IN ('PENDING_REVIEW','IN_REVIEW')
                       ))
                       AND (:adjudicator = FALSE
                            AND assignment.assignment_role IN (
                                'REVIEWER_A', 'REVIEWER_B'
                            )
                            AND wave.status IN ('LABELING','ADJUDICATING')
                            AND unit.assignment_state IN (
                                'AVAILABLE', 'CLAIMED'
                            )
                            OR :adjudicator = TRUE
                            AND assignment.assignment_role = 'ADJUDICATOR'
                            AND wave.status = 'ADJUDICATING'
                            AND unit.assignment_state = 'DISAGREEMENT')
                     ORDER BY unit.ordinal, assignment.id
                     FOR UPDATE OF assignment, unit SKIP LOCKED
                     LIMIT 1
                ), moved_unit AS (
                    UPDATE push_quality_golden_dataset_annotation_units unit
                       SET assignment_state = 'CLAIMED'
                      FROM candidate
                     WHERE unit.id = candidate.unit_id
                       AND candidate.assignment_state = 'AVAILABLE'
                       AND unit.assignment_state = 'AVAILABLE'
                    RETURNING unit.id
                )
                UPDATE push_quality_golden_dataset_assignments assignment
                   SET status = 'CLAIMED',
                       lease_token_hash = :leaseTokenHash,
                       aggregate_revision = assignment.aggregate_revision + 1,
                       claimed_at = :now, lease_expires_at = :leaseExpiresAt,
                       updated_at = :now
                  FROM candidate
                  LEFT JOIN moved_unit ON moved_unit.id = candidate.unit_id
                 WHERE assignment.id = candidate.id
             RETURNING assignment.id
                """)
            .bind("projectId", command.projectId())
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("actorUserId", command.actorUserId())
            .bind("adjudicator", command.adjudicator())
            .bind("leaseTokenHash", command.leaseTokenHash())
            .bind("now", at(command.now()))
            .bind("leaseExpiresAt", at(command.now().plus(command.leaseDuration())));
        statement = exactAssignmentId == null ? statement.bindNull("exactAssignmentId",UUID.class)
            : statement.bind("exactAssignmentId",exactAssignmentId);
        return statement
            .map((row, ignored) -> required(row, "id", UUID.class))
            .one();
    }

    private Mono<Assignment> findAssignment(UUID assignmentId) {
        return database.sql(ASSIGNMENT_SELECT + """
                 WHERE assignment.id = :assignmentId
                """)
            .bind("assignmentId", assignmentId)
            .map((row, ignored) -> assignment(row))
            .one();
    }

    @Override
    public Flux<PrimaryVote> primaryVotesForAdjudication(
        UUID projectId,
        UUID goldenDatasetId,
        UUID unitId,
        UUID assignmentId,
        UUID actorUserId,
        Instant now
    ) {
        return database.sql("""
                WITH eligible AS MATERIALIZED (
                    SELECT 1
                      FROM push_quality_golden_dataset_assignments assignment
                      JOIN push_quality_golden_dataset_annotation_units unit
                        ON unit.id = assignment.unit_id
                       AND unit.golden_dataset_id =
                           assignment.golden_dataset_id
                     WHERE assignment.id = :assignmentId
                       AND assignment.project_id = :projectId
                       AND assignment.golden_dataset_id = :goldenDatasetId
                       AND assignment.unit_id = :unitId
                       AND assignment.participant_user_id = :actorUserId
                       AND assignment.assignment_role = 'ADJUDICATOR'
                       AND assignment.status = 'CLAIMED'
                       AND assignment.lease_expires_at > :now
                       AND unit.assignment_state = 'DISAGREEMENT'
                )
                SELECT vote.reviewer_role, vote.label, vote.rationale,
                       vote.submitted_at
                  FROM push_quality_golden_dataset_votes vote
                  CROSS JOIN eligible
                 WHERE vote.project_id = :projectId
                   AND vote.golden_dataset_id = :goldenDatasetId
                   AND vote.unit_id = :unitId
                   AND vote.reviewer_role IN ('REVIEWER_A','REVIEWER_B')
                   AND vote.vote_revision = 1
                   AND vote.correction_of IS NULL
                 ORDER BY vote.reviewer_role
                """)
            .bind("assignmentId", assignmentId)
            .bind("projectId", projectId)
            .bind("goldenDatasetId", goldenDatasetId)
            .bind("unitId", unitId)
            .bind("actorUserId", actorUserId)
            .bind("now", at(now))
            .map((row, ignored) -> new PrimaryVote(
                required(row, "reviewer_role", String.class),
                required(row, "label", String.class),
                required(row, "rationale", String.class),
                instant(row, "submitted_at")
            )).all();
    }

    @Override
    public Mono<VoteResult> submit(SubmitVote command) {
        return transactions.transactional(Mono.defer(() ->
            effectiveVote(command)
                .flatMap(effective -> lock(
                    effective.projectId(), effective.goldenDatasetId(), 76932
                )
                .then(findMatchingVote(effective))
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty())
                .flatMap(existing -> existing.isPresent()
                    ? Mono.just(existing.get().replayed())
                    : lockAssignment(effective)
                        .flatMap(assignment -> recordVoteExecution(
                                command, effective, assignment
                            )
                            .then(completeAssignment(
                                assignment, effective
                            ))
                            .then(insertVote(assignment, effective))
                            .then(advanceUnit(assignment, effective))
                            .then(findVoteResult(effective.voteId())))
                )
                )
        )).onErrorMap(
            DataIntegrityViolationException.class,
            ignored -> new PushQualityFailure(
                CONFLICT, "GOLDEN_DATASET_VOTE_CONSTRAINT_CONFLICT"
            )
        );
    }

    private record LockedAssignment(
        UUID id,
        UUID unitId,
        UUID waveId,
        UUID goldenDatasetId,
        UUID projectId,
        String evaluatorCode,
        UUID actorUserId,
        String role,
        long aggregateRevision
    ) {
    }

    private Mono<LockedAssignment> lockAssignment(SubmitVote command) {
        return database.sql("""
                SELECT assignment.id, assignment.unit_id,
                       assignment.wave_id, assignment.golden_dataset_id,
                       assignment.project_id, assignment.evaluator_code,
                       assignment.participant_user_id,
                       assignment.assignment_role,
                       assignment.aggregate_revision
                  FROM push_quality_golden_dataset_assignments assignment
                  JOIN push_quality_golden_dataset_annotation_units unit
                    ON unit.id = assignment.unit_id
                   AND unit.golden_dataset_id =
                       assignment.golden_dataset_id
                  JOIN push_quality_golden_dataset_waves wave
                    ON wave.id = assignment.wave_id
                   AND wave.golden_dataset_id =
                       assignment.golden_dataset_id
                 WHERE assignment.project_id = :projectId
                   AND assignment.golden_dataset_id = :goldenDatasetId
                   AND assignment.unit_id = :unitId
                   AND assignment.participant_user_id = :actorUserId
                   AND assignment.status = 'CLAIMED'
                   AND assignment.aggregate_revision = :expectedRevision
                   AND assignment.lease_token_hash = :leaseTokenHash
                   AND assignment.lease_expires_at > :submittedAt
                   AND (:adjudication = FALSE
                        AND assignment.assignment_role IN (
                            'REVIEWER_A','REVIEWER_B'
                        )
                        AND unit.assignment_state = 'CLAIMED'
                        AND wave.status IN ('LABELING','ADJUDICATING')
                        OR :adjudication = TRUE
                        AND assignment.assignment_role = 'ADJUDICATOR'
                        AND unit.assignment_state = 'DISAGREEMENT'
                        AND wave.status = 'ADJUDICATING')
                 FOR UPDATE OF assignment
                """)
            .bind("projectId", command.projectId())
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("unitId", command.unitId())
            .bind("actorUserId", command.actorUserId())
            .bind("expectedRevision", command.expectedAssignmentRevision())
            .bind("leaseTokenHash", command.leaseTokenHash())
            .bind("submittedAt", at(command.submittedAt()))
            .bind("adjudication", command.adjudication())
            .map((row, ignored) -> new LockedAssignment(
                required(row, "id", UUID.class),
                required(row, "unit_id", UUID.class),
                required(row, "wave_id", UUID.class),
                required(row, "golden_dataset_id", UUID.class),
                required(row, "project_id", UUID.class),
                required(row, "evaluator_code", String.class),
                required(row, "participant_user_id", UUID.class),
                required(row, "assignment_role", String.class),
                required(row, "aggregate_revision", Long.class)
            )).one();
    }

    private Mono<Void> completeAssignment(
        LockedAssignment assignment,
        SubmitVote command
    ) {
        return database.sql("""
                UPDATE push_quality_golden_dataset_assignments
                   SET status = 'SUBMITTED', submitted_at = :submittedAt,
                       aggregate_revision = aggregate_revision + 1,
                       updated_at = :submittedAt
                 WHERE id = :id
                   AND status = 'CLAIMED'
                   AND aggregate_revision = :expectedRevision
                """)
            .bind("submittedAt", at(command.submittedAt()))
            .bind("id", assignment.id())
            .bind("expectedRevision", assignment.aggregateRevision())
            .fetch().rowsUpdated().filter(count -> count == 1).then();
    }

    private Mono<Void> insertVote(
        LockedAssignment assignment,
        SubmitVote command
    ) {
        return database.sql("""
                INSERT INTO push_quality_golden_dataset_votes (
                    id, assignment_id, unit_id, wave_id,
                    golden_dataset_id, project_id, evaluator_code,
                    reviewer_id, reviewer_role, vote_revision,
                    label, rationale, submitted_at
                ) VALUES (
                    :id, :assignmentId, :unitId, :waveId,
                    :goldenDatasetId, :projectId, :evaluatorCode,
                    :reviewerId, :reviewerRole, 1,
                    :label, :rationale, :submittedAt
                )
                """)
            .bind("id", command.voteId())
            .bind("assignmentId", assignment.id())
            .bind("unitId", assignment.unitId())
            .bind("waveId", assignment.waveId())
            .bind("goldenDatasetId", assignment.goldenDatasetId())
            .bind("projectId", assignment.projectId())
            .bind("evaluatorCode", assignment.evaluatorCode())
            .bind("reviewerId", assignment.actorUserId())
            .bind("reviewerRole", assignment.role())
            .bind("label", command.label())
            .bind("rationale", command.rationale())
            .bind("submittedAt", at(command.submittedAt()))
            .fetch().rowsUpdated().filter(count -> count == 1).then();
    }

    private Mono<Void> advanceUnit(
        LockedAssignment assignment,
        SubmitVote command
    ) {
        if ("ADJUDICATOR".equals(assignment.role())) {
            return insertOracle(assignment, command.submittedAt())
                .then(moveUnit(
                    assignment.unitId(), "DISAGREEMENT", "ADJUDICATED"
                ));
        }
        return reviewerVoteCounts(assignment.unitId())
            .flatMap(counts -> {
                if (counts.votes() < 2) return Mono.empty();
                if (counts.labels() == 1) {
                    return moveUnit(
                            assignment.unitId(), "CLAIMED",
                            "DOUBLE_SUBMITTED"
                        )
                        .then(insertOracle(
                            assignment, command.submittedAt()
                        ))
                        .then(moveUnit(
                            assignment.unitId(), "DOUBLE_SUBMITTED",
                            "ADJUDICATED"
                        ));
                }
                return moveUnit(
                        assignment.unitId(), "CLAIMED", "DOUBLE_SUBMITTED"
                    )
                    .then(moveUnit(
                        assignment.unitId(), "DOUBLE_SUBMITTED",
                        "DISAGREEMENT"
                    ))
                    .then(moveWaveToAdjudicating(
                        assignment.waveId(), assignment.goldenDatasetId(),
                        command.submittedAt()
                    ));
            });
    }

    private record VoteCounts(int votes, int labels) {
    }

    private Mono<VoteCounts> reviewerVoteCounts(UUID unitId) {
        return database.sql("""
                SELECT count(*)::INTEGER AS votes,
                       count(DISTINCT label)::INTEGER AS labels
                  FROM push_quality_golden_dataset_votes
                 WHERE unit_id = :unitId
                   AND reviewer_role IN ('REVIEWER_A','REVIEWER_B')
                   AND vote_revision = 1
                """)
            .bind("unitId", unitId)
            .map((row, ignored) -> new VoteCounts(
                number(row, "votes"), number(row, "labels")
            )).one();
    }

    private Mono<Void> moveUnit(UUID unitId, String from, String to) {
        return database.sql("""
                UPDATE push_quality_golden_dataset_annotation_units
                   SET assignment_state = :to
                 WHERE id = :unitId
                   AND assignment_state = :from
                """)
            .bind("to", to).bind("unitId", unitId).bind("from", from)
            .fetch().rowsUpdated().filter(count -> count == 1).then();
    }

    private Mono<Void> moveWaveToAdjudicating(
        UUID waveId,
        UUID goldenDatasetId,
        Instant now
    ) {
        return database.sql("""
                UPDATE push_quality_golden_dataset_waves
                   SET status = 'ADJUDICATING',
                       aggregate_revision = aggregate_revision + 1,
                       updated_at = :now
                 WHERE id = :waveId
                   AND golden_dataset_id = :goldenDatasetId
                   AND status = 'LABELING'
                """)
            .bind("now", at(now)).bind("waveId", waveId)
            .bind("goldenDatasetId", goldenDatasetId)
            .fetch().rowsUpdated().then();
    }

    private Mono<Void> insertOracle(
        LockedAssignment assignment,
        Instant finalizedAt
    ) {
        UUID oracleId = UUID.randomUUID();
        return database.sql("""
                WITH votes AS MATERIALIZED (
                    SELECT (array_agg(id) FILTER (
                               WHERE reviewer_role = 'REVIEWER_A'
                           ))[1] AS reviewer_a_vote_id,
                           (array_agg(id) FILTER (
                               WHERE reviewer_role = 'REVIEWER_B'
                           ))[1] AS reviewer_b_vote_id,
                           (array_agg(id) FILTER (
                               WHERE reviewer_role = 'ADJUDICATOR'
                           ))[1] AS adjudicator_vote_id,
                           max(label) FILTER (
                               WHERE reviewer_role = 'REVIEWER_A'
                           ) AS reviewer_a_label,
                           max(label) FILTER (
                               WHERE reviewer_role = 'REVIEWER_B'
                           ) AS reviewer_b_label,
                           max(label) FILTER (
                               WHERE reviewer_role = 'ADJUDICATOR'
                           ) AS adjudicator_label
                      FROM push_quality_golden_dataset_votes
                     WHERE unit_id = :unitId
                       AND golden_dataset_id = :goldenDatasetId
                       AND vote_revision = 1
                ), prepared AS (
                    SELECT unit.id AS unit_id, unit.wave_id,
                           unit.golden_dataset_id, unit.project_id,
                           unit.evaluator_code,
                           votes.reviewer_a_vote_id,
                           votes.reviewer_b_vote_id,
                           votes.adjudicator_vote_id,
                           COALESCE(votes.adjudicator_label,
                                    votes.reviewer_a_label) AS final_label,
                           jsonb_build_object(
                               'schemaVersion',
                               'push-quality-golden-dataset-oracle-v1',
                               'goldenDatasetId',
                               unit.golden_dataset_id::TEXT,
                               'evaluatorCode', unit.evaluator_code,
                               'unitId', unit.id::TEXT,
                               'reviewerAVoteId',
                               votes.reviewer_a_vote_id::TEXT,
                               'reviewerBVoteId',
                               votes.reviewer_b_vote_id::TEXT,
                               'adjudicatorVoteId',
                               CASE WHEN votes.adjudicator_vote_id IS NULL
                                   THEN NULL
                                   ELSE votes.adjudicator_vote_id::TEXT END,
                               'finalLabel', COALESCE(
                                   votes.adjudicator_label,
                                   votes.reviewer_a_label
                               )
                           ) AS snapshot
                      FROM push_quality_golden_dataset_annotation_units unit
                      CROSS JOIN votes
                     WHERE unit.id = :unitId
                       AND unit.golden_dataset_id = :goldenDatasetId
                       AND votes.reviewer_a_vote_id IS NOT NULL
                       AND votes.reviewer_b_vote_id IS NOT NULL
                       AND (votes.reviewer_a_label = votes.reviewer_b_label
                            AND votes.adjudicator_vote_id IS NULL
                            OR votes.reviewer_a_label <>
                               votes.reviewer_b_label
                            AND votes.adjudicator_vote_id IS NOT NULL)
                )
                INSERT INTO push_quality_golden_dataset_oracles (
                    id, unit_id, wave_id, golden_dataset_id, project_id,
                    evaluator_code, final_label, reviewer_a_vote_id,
                    reviewer_b_vote_id, adjudicator_vote_id,
                    oracle_snapshot, oracle_hash, finalized_at
                )
                SELECT :id, unit_id, wave_id, golden_dataset_id, project_id,
                       evaluator_code, final_label, reviewer_a_vote_id,
                       reviewer_b_vote_id, adjudicator_vote_id, snapshot,
                       encode(digest(convert_to(snapshot::TEXT, 'UTF8'),
                                     'sha256'), 'hex'),
                       :finalizedAt
                  FROM prepared
                """)
            .bind("id", oracleId)
            .bind("unitId", assignment.unitId())
            .bind("goldenDatasetId", assignment.goldenDatasetId())
            .bind("finalizedAt", at(finalizedAt))
            .fetch().rowsUpdated().filter(count -> count == 1).then();
    }

    private Mono<VoteResult> findMatchingVote(SubmitVote command) {
        return database.sql("""
                SELECT vote.id, vote.unit_id, vote.wave_id,
                       vote.golden_dataset_id, vote.evaluator_code,
                       vote.reviewer_role, vote.label, vote.submitted_at,
                       unit.assignment_state, wave.status AS wave_status,
                       wave.aggregate_revision AS wave_revision
                  FROM push_quality_golden_dataset_votes vote
                  JOIN push_quality_golden_dataset_annotation_units unit
                    ON unit.id = vote.unit_id
                   AND unit.golden_dataset_id = vote.golden_dataset_id
                  JOIN push_quality_golden_dataset_waves wave
                    ON wave.id = vote.wave_id
                   AND wave.golden_dataset_id = vote.golden_dataset_id
                 WHERE vote.id = :voteId
                   AND vote.project_id = :projectId
                   AND vote.golden_dataset_id = :goldenDatasetId
                   AND vote.unit_id = :unitId
                   AND vote.reviewer_id = :actorUserId
                   AND vote.label = :label
                   AND vote.rationale = :rationale
                """)
            .bind("voteId", command.voteId())
            .bind("projectId", command.projectId())
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("unitId", command.unitId())
            .bind("actorUserId", command.actorUserId())
            .bind("label", command.label())
            .bind("rationale", command.rationale())
            .map((row, ignored) -> voteResult(row, false))
            .one();
    }

    private Mono<VoteResult> findVoteResult(UUID voteId) {
        return database.sql("""
                SELECT vote.id, vote.unit_id, vote.wave_id,
                       vote.golden_dataset_id, vote.evaluator_code,
                       vote.reviewer_role, vote.label, vote.submitted_at,
                       unit.assignment_state, wave.status AS wave_status,
                       wave.aggregate_revision AS wave_revision
                  FROM push_quality_golden_dataset_votes vote
                  JOIN push_quality_golden_dataset_annotation_units unit
                    ON unit.id = vote.unit_id
                   AND unit.golden_dataset_id = vote.golden_dataset_id
                  JOIN push_quality_golden_dataset_waves wave
                    ON wave.id = vote.wave_id
                   AND wave.golden_dataset_id = vote.golden_dataset_id
                 WHERE vote.id = :voteId
                """)
            .bind("voteId", voteId)
            .map((row, ignored) -> voteResult(row, false))
            .one();
    }

    @Override
    public Flux<Observation> listObservations(
        UUID projectId,
        UUID goldenDatasetId
    ) {
        return database.sql("""
                SELECT unit.id, unit.wave_id, unit.ordinal,
                       unit.slice_codes, unit.assignment_state,
                       reviewer_a.label AS reviewer_a_label,
                       reviewer_b.label AS reviewer_b_label,
                       oracle.final_label
                  FROM push_quality_golden_dataset_annotation_units unit
                  JOIN push_quality_golden_dataset_waves source_wave
                    ON source_wave.id=unit.wave_id
                   AND source_wave.golden_dataset_id=unit.golden_dataset_id
                   AND source_wave.project_id=unit.project_id
                   AND source_wave.source_purpose='INDEPENDENT_SOURCE'
                  LEFT JOIN push_quality_golden_dataset_votes reviewer_a
                    ON reviewer_a.unit_id = unit.id
                   AND reviewer_a.golden_dataset_id =
                       unit.golden_dataset_id
                   AND reviewer_a.reviewer_role = 'REVIEWER_A'
                   AND reviewer_a.vote_revision = 1
                  LEFT JOIN push_quality_golden_dataset_votes reviewer_b
                    ON reviewer_b.unit_id = unit.id
                   AND reviewer_b.golden_dataset_id =
                       unit.golden_dataset_id
                   AND reviewer_b.reviewer_role = 'REVIEWER_B'
                   AND reviewer_b.vote_revision = 1
                  LEFT JOIN push_quality_golden_dataset_oracles oracle
                    ON oracle.unit_id = unit.id
                   AND oracle.golden_dataset_id = unit.golden_dataset_id
                 WHERE unit.project_id = :projectId
                   AND unit.golden_dataset_id = :goldenDatasetId
                   AND unit.source_item_id IS NOT NULL
                   AND unit.execution_candidate_id IS NULL
                 ORDER BY unit.wave_id, unit.ordinal, unit.id
                """)
            .bind("projectId", projectId)
            .bind("goldenDatasetId", goldenDatasetId)
            .map((row, ignored) -> new Observation(
                required(row, "id", UUID.class),
                required(row, "wave_id", UUID.class),
                number(row, "ordinal"),
                json.read(row.get("slice_codes"), "slice_codes"),
                required(row, "assignment_state", String.class),
                row.get("reviewer_a_label", String.class),
                row.get("reviewer_b_label", String.class),
                row.get("final_label", String.class)
            )).all();
    }

    @Override
    public Mono<ReadinessResult> assessReadiness(
        AssessReadiness command
    ) {
        return transactions.transactional(Mono.defer(() ->
            effectiveReadiness(command)
                .flatMap(effective -> lock(
                    effective.projectId(), effective.goldenDatasetId(), 76933
                )
                .then(findReadinessCommand(effective))
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty())
                .flatMap(existing -> existing.isPresent()
                    ? existing.get().requestFingerprint().equals(
                        effective.requestFingerprint()
                    ) ? findReadinessResult(existing.get().assessmentId())
                        .map(ReadinessResult::replayed)
                        : Mono.empty()
                    : lockDatasetForReadiness(effective)
                        .then(lockWaveForReadiness(effective))
                        .flatMap(adjudicated -> closeWave(
                                effective, adjudicated
                            )
                            .then(insertReadiness(effective))
                            .then(readinessHash(effective.id()))
                            .flatMap(readinessHash ->
                                updateDatasetReadiness(effective)
                                    .flatMap(datasetRevision ->
                                        insertReadinessEvent(
                                            effective, datasetRevision,
                                            readinessHash
                                        )))
                            .then(findReadinessResult(effective.id())))
                ))
        )).onErrorMap(
            DataIntegrityViolationException.class,
            ignored -> new PushQualityFailure(
                CONFLICT, "GOLDEN_DATASET_READINESS_CONSTRAINT_CONFLICT"
            )
        );
    }

    private record ReadinessCommand(
        UUID assessmentId,
        String requestFingerprint
    ) {
    }

    private Mono<ReadinessCommand> findReadinessCommand(
        AssessReadiness command
    ) {
        return database.sql("""
                SELECT id, request_fingerprint
                  FROM push_quality_golden_dataset_readiness_assessments
                 WHERE golden_dataset_id = :goldenDatasetId
                   AND assessed_by = :actorId
                   AND idempotency_key_hash = :idempotencyKeyHash
                """)
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("actorId", command.actorId())
            .bind("idempotencyKeyHash", command.idempotencyKeyHash())
            .map((row, ignored) -> new ReadinessCommand(
                required(row, "id", UUID.class),
                required(row, "request_fingerprint", String.class)
            )).one();
    }

    private Mono<Void> lockDatasetForReadiness(AssessReadiness command) {
        return database.sql("""
                SELECT dataset.id
                  FROM push_quality_golden_datasets dataset
                  JOIN push_quality_golden_dataset_participants curator
                    ON curator.golden_dataset_id = dataset.id
                   AND curator.project_id = dataset.project_id
                   AND curator.evaluator_code = dataset.evaluator_code
                   AND curator.participant_role = 'CURATOR'
                   AND curator.participant_user_id = :actorUserId
                   AND curator.revoked_at IS NULL
                 WHERE dataset.id = :goldenDatasetId
                   AND dataset.project_id = :projectId
                   AND dataset.evaluator_code = :evaluatorCode
                   AND dataset.status = 'LABELING'
                   AND dataset.aggregate_revision = :expectedRevision
                   AND dataset.required_target = :requiredTarget
                 FOR UPDATE OF dataset
                """)
            .bind("actorUserId", command.actorUserId())
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("projectId", command.projectId())
            .bind("evaluatorCode", command.evaluatorCode())
            .bind("expectedRevision", command.expectedDatasetRevision())
            .bind("requiredTarget", command.requiredTarget())
            .map((row, ignored) -> required(row, "id", UUID.class))
            .one()
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                CONFLICT, "GOLDEN_DATASET_READINESS_CONFLICT_OR_STALE"
            )))
            .then();
    }

    private Mono<Integer> lockWaveForReadiness(AssessReadiness command) {
        return database.sql("""
                SELECT (SELECT count(*)::INTEGER
                          FROM push_quality_golden_dataset_annotation_units unit
                         WHERE unit.wave_id = wave.id
                           AND unit.golden_dataset_id =
                               wave.golden_dataset_id
                           AND unit.assignment_state = 'ADJUDICATED'
                       ) AS adjudicated
                  FROM push_quality_golden_dataset_waves wave
                 WHERE wave.id = :waveId
                   AND wave.golden_dataset_id = :goldenDatasetId
                   AND wave.project_id = :projectId
                   AND wave.evaluator_code = :evaluatorCode
                   AND wave.status IN ('LABELING','ADJUDICATING')
                   AND wave.source_purpose = 'INDEPENDENT_SOURCE'
                   AND wave.aggregate_revision = :expectedWaveRevision
                 FOR UPDATE OF wave
                """)
            .bind("waveId", command.waveId())
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("projectId", command.projectId())
            .bind("evaluatorCode", command.evaluatorCode())
            .bind("expectedWaveRevision", command.expectedWaveRevision())
            .map((row, ignored) -> number(row, "adjudicated"))
            .one()
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                CONFLICT, "GOLDEN_DATASET_READINESS_CONFLICT_OR_STALE"
            )));
    }

    private Mono<Void> closeWave(
        AssessReadiness command,
        int adjudicated
    ) {
        String status = "READY".equals(command.status())
            ? "READY" : "INSUFFICIENT_EVIDENCE";
        return database.sql("""
                UPDATE push_quality_golden_dataset_waves
                   SET status = :status, adjudicated_size = :adjudicated,
                       aggregate_revision = aggregate_revision + 1,
                       updated_by = :actorId, updated_at = :assessedAt
                 WHERE id = :waveId
                   AND golden_dataset_id = :goldenDatasetId
                   AND status IN ('LABELING','ADJUDICATING')
                   AND aggregate_revision = :expectedWaveRevision
                """)
            .bind("status", status).bind("adjudicated", adjudicated)
            .bind("actorId", command.actorId())
            .bind("assessedAt", at(command.assessedAt()))
            .bind("waveId", command.waveId())
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("expectedWaveRevision", command.expectedWaveRevision())
            .fetch().rowsUpdated().filter(count -> count == 1).then();
    }

    private Mono<Void> insertReadiness(AssessReadiness command) {
        DatabaseClient.GenericExecuteSpec spec = database.sql("""
                INSERT INTO push_quality_golden_dataset_readiness_assessments (
                    id, golden_dataset_id, project_id, evaluator_code,
                    wave_id, assessment_sequence, status, required_target,
                    labeled_count, oracle_positive_count,
                    oracle_negative_count, minimum_slice_count,
                    agreement_alpha, agreement_alpha_lower,
                    agreement_ci_half_width, reason_codes,
                    assessment_snapshot, assessment_hash,
                    request_fingerprint, idempotency_key_hash,
                    assessed_by, correlation_id, assessed_at
                ) SELECT
                    :id, :goldenDatasetId, :projectId, :evaluatorCode,
                    :waveId, COALESCE(max(assessment_sequence), 0) + 1,
                    :status, :requiredTarget, :labeledCount,
                    :oraclePositiveCount, :oracleNegativeCount,
                    :minimumSliceCount, :agreementAlpha,
                    :agreementAlphaLower, :agreementCiHalfWidth,
                    CAST(:reasonCodes AS JSONB),
                    CAST(:assessmentSnapshot AS JSONB),
                    encode(digest(convert_to(
                        CAST(:assessmentSnapshot AS JSONB)::TEXT, 'UTF8'
                    ), 'sha256'), 'hex'),
                    :requestFingerprint, :idempotencyKeyHash,
                    :actorId, :correlationId, :assessedAt
                  FROM push_quality_golden_dataset_readiness_assessments
                 WHERE golden_dataset_id = :goldenDatasetId
                """)
            .bind("id", command.id())
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("projectId", command.projectId())
            .bind("evaluatorCode", command.evaluatorCode())
            .bind("waveId", command.waveId())
            .bind("status", command.status())
            .bind("requiredTarget", command.requiredTarget())
            .bind("labeledCount", command.labeledCount())
            .bind("oraclePositiveCount", command.oraclePositiveCount())
            .bind("oracleNegativeCount", command.oracleNegativeCount())
            .bind("minimumSliceCount", command.minimumSliceCount())
            .bind("reasonCodes", json.write(
                command.reasonCodes(), "reasonCodes"
            ))
            .bind("assessmentSnapshot", json.write(
                command.assessmentSnapshot(), "assessmentSnapshot"
            ))
            .bind("requestFingerprint", command.requestFingerprint())
            .bind("idempotencyKeyHash", command.idempotencyKeyHash())
            .bind("actorId", command.actorId())
            .bind("correlationId", command.correlationId())
            .bind("assessedAt", at(command.assessedAt()));
        spec = bindNullable(
            spec, "agreementAlpha", command.agreementAlpha(), Double.class
        );
        spec = bindNullable(
            spec, "agreementAlphaLower", command.agreementAlphaLower(),
            Double.class
        );
        spec = bindNullable(
            spec, "agreementCiHalfWidth",
            command.agreementCiHalfWidth(), Double.class
        );
        return spec.fetch().rowsUpdated().filter(count -> count == 1).then();
    }

    private Mono<Long> updateDatasetReadiness(AssessReadiness command) {
        String status = "READY".equals(command.status())
            ? "READY_TO_PUBLISH" : "INSUFFICIENT_EVIDENCE";
        DatabaseClient.GenericExecuteSpec spec = database.sql("""
                UPDATE push_quality_golden_datasets
                   SET status = :status,
                       labeled_count = :labeledCount,
                       oracle_positive_count = :oraclePositiveCount,
                       oracle_negative_count = :oracleNegativeCount,
                       minimum_slice_count = :minimumSliceCount,
                       agreement_alpha_lower = :agreementAlphaLower,
                       agreement_ci_half_width = :agreementCiHalfWidth,
                       readiness_snapshot = (
                           SELECT assessment_snapshot
                             FROM push_quality_golden_dataset_readiness_assessments
                            WHERE id = :assessmentId
                       ),
                       readiness_hash = (
                           SELECT assessment_hash
                             FROM push_quality_golden_dataset_readiness_assessments
                            WHERE id = :assessmentId
                       ),
                       aggregate_revision = aggregate_revision + 1,
                       updated_by = :actorId, updated_at = :assessedAt
                 WHERE id = :goldenDatasetId
                   AND project_id = :projectId
                   AND evaluator_code = :evaluatorCode
                   AND status = 'LABELING'
                   AND aggregate_revision = :expectedRevision
             RETURNING aggregate_revision
                """)
            .bind("status", status)
            .bind("labeledCount", command.labeledCount())
            .bind("oraclePositiveCount", command.oraclePositiveCount())
            .bind("oracleNegativeCount", command.oracleNegativeCount())
            .bind("minimumSliceCount", command.minimumSliceCount())
            .bind("assessmentId", command.id())
            .bind("actorId", command.actorId())
            .bind("assessedAt", at(command.assessedAt()))
            .bind("goldenDatasetId", command.goldenDatasetId())
            .bind("projectId", command.projectId())
            .bind("evaluatorCode", command.evaluatorCode())
            .bind("expectedRevision", command.expectedDatasetRevision());
        spec = bindNullable(
            spec, "agreementAlphaLower", command.agreementAlphaLower(),
            Double.class
        );
        spec = bindNullable(
            spec, "agreementCiHalfWidth",
            command.agreementCiHalfWidth(), Double.class
        );
        return spec
            .map((row, ignored) -> required(
                row, "aggregate_revision", Long.class
            )).one()
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                CONFLICT, "GOLDEN_DATASET_READINESS_CONFLICT_OR_STALE"
            )));
    }

    private Mono<Void> insertReadinessEvent(
        AssessReadiness command,
        long datasetRevision,
        String readinessHash
    ) {
        String toStatus = "READY".equals(command.status())
            ? "READY_TO_PUBLISH" : "INSUFFICIENT_EVIDENCE";
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("schemaVersion",
            "push-quality-golden-dataset-event-v1");
        snapshot.put("eventType", "GOLDEN_DATASET_READINESS_ASSESSED");
        snapshot.put("goldenDatasetId", command.goldenDatasetId());
        snapshot.put("evaluatorCode", command.evaluatorCode());
        snapshot.put("waveId", command.waveId());
        snapshot.put("assessmentId", command.id());
        snapshot.put("readinessHash", readinessHash);
        snapshot.put("status", command.status());
        return insertDatasetEvent(
            command.eventId(), command.goldenDatasetId(),
            command.projectId(), command.evaluatorCode(), datasetRevision,
            "GOLDEN_DATASET_READINESS_ASSESSED", "LABELING", toStatus,
            snapshot, command.actorId(), command.correlationId(),
            command.assessedAt()
        );
    }

    private Mono<String> readinessHash(UUID assessmentId) {
        return database.sql("""
                SELECT assessment_hash
                  FROM push_quality_golden_dataset_readiness_assessments
                 WHERE id = :assessmentId
                """)
            .bind("assessmentId", assessmentId)
            .map((row, ignored) -> required(
                row, "assessment_hash", String.class
            )).one();
    }

    private Mono<ReadinessResult> findReadinessResult(UUID assessmentId) {
        return database.sql("""
                SELECT assessment.id, assessment.golden_dataset_id,
                       assessment.wave_id, assessment.evaluator_code,
                       assessment.assessment_sequence, assessment.status,
                       assessment.labeled_count,
                       assessment.oracle_positive_count,
                       assessment.oracle_negative_count,
                       assessment.minimum_slice_count,
                       assessment.agreement_alpha,
                       assessment.agreement_alpha_lower,
                       assessment.agreement_ci_half_width,
                       assessment.reason_codes,
                       assessment.assessment_hash,
                       dataset.status AS dataset_status,
                       dataset.aggregate_revision AS dataset_revision,
                       wave.aggregate_revision AS wave_revision,
                       assessment.assessed_at
                  FROM push_quality_golden_dataset_readiness_assessments
                       assessment
                  JOIN push_quality_golden_datasets dataset
                    ON dataset.id = assessment.golden_dataset_id
                   AND dataset.project_id = assessment.project_id
                  JOIN push_quality_golden_dataset_waves wave
                    ON wave.id = assessment.wave_id
                   AND wave.golden_dataset_id =
                       assessment.golden_dataset_id
                 WHERE assessment.id = :assessmentId
                """)
            .bind("assessmentId", assessmentId)
            .map((row, ignored) -> readinessResult(row, false))
            .one();
    }

    private Mono<Void> insertDatasetEvent(
        UUID id,
        UUID goldenDatasetId,
        UUID projectId,
        String evaluatorCode,
        long revision,
        String eventType,
        String fromStatus,
        String toStatus,
        Map<String, Object> snapshot,
        String actorId,
        UUID correlationId,
        Instant occurredAt
    ) {
        return database.sql("""
                INSERT INTO push_quality_golden_dataset_events (
                    id, golden_dataset_id, project_id, evaluator_code,
                    aggregate_revision, event_type, from_status,
                    to_status, event_snapshot, event_hash, actor_id,
                    correlation_id, occurred_at
                ) VALUES (
                    :id, :goldenDatasetId, :projectId, :evaluatorCode,
                    :revision, :eventType, :fromStatus, :toStatus,
                    CAST(:snapshot AS JSONB),
                    encode(digest(convert_to(
                        CAST(:snapshot AS JSONB)::TEXT, 'UTF8'
                    ), 'sha256'), 'hex'),
                    :actorId, :correlationId, :occurredAt
                )
                """)
            .bind("id", id).bind("goldenDatasetId", goldenDatasetId)
            .bind("projectId", projectId)
            .bind("evaluatorCode", evaluatorCode)
            .bind("revision", revision).bind("eventType", eventType)
            .bind("fromStatus", fromStatus).bind("toStatus", toStatus)
            .bind("snapshot", json.write(snapshot, "eventSnapshot"))
            .bind("actorId", actorId).bind("correlationId", correlationId)
            .bind("occurredAt", at(occurredAt))
            .fetch().rowsUpdated().filter(count -> count == 1).then();
    }

    private record AuthorityContext(
        String authorityModel,
        String evaluatorCode
    ) {
    }

    private record EffectiveActor(UUID userId) {
        String actorId() {
            return userId.toString();
        }
    }

    private Mono<AuthorityContext> authority(
        UUID projectId,
        UUID goldenDatasetId
    ) {
        return database.sql("""
                SELECT authority_model, evaluator_code
                  FROM push_quality_golden_datasets
                 WHERE id = :goldenDatasetId
                   AND project_id = :projectId
                """)
            .bind("goldenDatasetId", goldenDatasetId)
            .bind("projectId", projectId)
            .map((row, ignored) -> new AuthorityContext(
                required(row, "authority_model", String.class),
                required(row, "evaluator_code", String.class)
            ))
            .one()
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                CONFLICT, "GOLDEN_DATASET_NOT_FOUND"
            )));
    }

    private Mono<EffectiveActor> resolveActor(
        UUID projectId,
        UUID goldenDatasetId,
        UUID humanActorUserId,
        UUID principalGrantId,
        boolean adjudicator,
        boolean curator
    ) {
        return authority(projectId, goldenDatasetId).flatMap(context -> {
            if ("HUMAN_INDEPENDENT".equals(context.authorityModel())) {
                if (principalGrantId != null) {
                    return Mono.error(new PushQualityFailure(
                        CONFLICT,
                        "GOLDEN_DATASET_AI_EXECUTION_NOT_ALLOWED"
                    ));
                }
                return Mono.just(new EffectiveActor(humanActorUserId));
            }
            if (!"AI_OPERATED".equals(context.authorityModel())) {
                return Mono.error(new PushQualityFailure(
                    CONFLICT, "GOLDEN_DATASET_AUTHORITY_INVALID"
                ));
            }
            if (principalGrantId == null) {
                return Mono.error(new PushQualityFailure(
                    CONFLICT, "GOLDEN_DATASET_AI_EXECUTION_REQUIRED"
                ));
            }
            return database.sql("""
                    SELECT principal.id AS principal_user_id
                      FROM push_quality_golden_ai_principal_grants grant_row
                      JOIN push_quality_golden_dataset_participants participant
                        ON participant.golden_dataset_id = :goldenDatasetId
                       AND participant.project_id = grant_row.project_id
                       AND participant.evaluator_code = :evaluatorCode
                       AND participant.participant_user_id =
                           grant_row.principal_user_id
                       AND participant.participant_role =
                           grant_row.workflow_role
                       AND participant.principal_type = 'AI_AGENT'
                       AND participant.ai_principal_grant_id = grant_row.id
                       AND participant.revoked_at IS NULL
                      JOIN iam_users principal
                        ON principal.id = grant_row.principal_user_id
                       AND principal.account_type = 'SERVICE'
                       AND principal.identity_source = 'SERVICE'
                       AND principal.status = 'ACTIVE'
                       AND NOT principal.interactive_login_allowed
                     WHERE grant_row.id = :principalGrantId
                       AND grant_row.project_id = :projectId
                       AND grant_row.revoked_at IS NULL
                       AND (:curator = TRUE
                            AND grant_row.workflow_role = 'CURATOR'
                            OR :curator = FALSE
                            AND :adjudicator = TRUE
                            AND grant_row.workflow_role = 'ADJUDICATOR'
                            OR :curator = FALSE
                            AND :adjudicator = FALSE
                            AND grant_row.workflow_role IN (
                                'REVIEWER_A', 'REVIEWER_B'
                            ))
                    """)
                .bind("goldenDatasetId", goldenDatasetId)
                .bind("evaluatorCode", context.evaluatorCode())
                .bind("principalGrantId", principalGrantId)
                .bind("projectId", projectId)
                .bind("curator", curator)
                .bind("adjudicator", adjudicator)
                .map((row, ignored) -> new EffectiveActor(required(
                    row, "principal_user_id", UUID.class
                )))
                .one()
                .switchIfEmpty(Mono.error(new PushQualityFailure(
                    CONFLICT,
                    "GOLDEN_DATASET_AI_PRINCIPAL_GRANT_INVALID"
                )));
        });
    }

    private Mono<EffectiveActor> recordAiExecution(
        UUID projectId,
        UUID goldenDatasetId,
        String operation,
        UUID subjectId,
        String outputHash,
        String requestFingerprint,
        String idempotencyKeyHash,
        UUID initiatedByUserId,
        Instant occurredAt,
        PushGoldenAiExecution execution,
        String requiredRole
    ) {
        return database.sql("""
                SELECT principal.id AS principal_user_id
                  FROM push_quality_golden_datasets dataset
                  JOIN push_quality_golden_ai_principal_grants grant_row
                    ON grant_row.id = :principalGrantId
                   AND grant_row.project_id = dataset.project_id
                   AND grant_row.workflow_role = :requiredRole
                   AND grant_row.revoked_at IS NULL
                  JOIN push_quality_golden_dataset_participants participant
                    ON participant.golden_dataset_id = dataset.id
                   AND participant.project_id = dataset.project_id
                   AND participant.evaluator_code = dataset.evaluator_code
                   AND participant.participant_user_id =
                       grant_row.principal_user_id
                   AND participant.participant_role = grant_row.workflow_role
                   AND participant.principal_type = 'AI_AGENT'
                   AND participant.ai_principal_grant_id = grant_row.id
                   AND participant.revoked_at IS NULL
                  JOIN iam_users principal
                    ON principal.id = grant_row.principal_user_id
                   AND principal.account_type = 'SERVICE'
                   AND principal.identity_source = 'SERVICE'
                   AND principal.status = 'ACTIVE'
                   AND NOT principal.interactive_login_allowed
                 WHERE dataset.id = :goldenDatasetId
                   AND dataset.project_id = :projectId
                   AND dataset.authority_model = 'AI_OPERATED'
                   AND push_quality_golden_record_ai_execution_v771(
                       :receiptId, dataset.id, dataset.project_id,
                       dataset.evaluator_code, grant_row.id, :operation,
                       :subjectId, :inputHash, :outputHash, :traceId,
                       :attestationStrength, :initiatedByUserId,
                       :requestFingerprint, :idempotencyKeyHash,
                       :occurredAt
                   ) = :receiptId
                """)
            .bind("principalGrantId", execution.principalGrantId())
            .bind("requiredRole", requiredRole)
            .bind("goldenDatasetId", goldenDatasetId)
            .bind("projectId", projectId)
            .bind("receiptId", execution.receiptId())
            .bind("operation", operation)
            .bind("subjectId", subjectId)
            .bind("inputHash", execution.inputHash())
            .bind("outputHash", outputHash)
            .bind("traceId", execution.traceId())
            .bind("attestationStrength", execution.attestationStrength())
            .bind("initiatedByUserId", initiatedByUserId)
            .bind("requestFingerprint", requestFingerprint)
            .bind("idempotencyKeyHash", idempotencyKeyHash)
            .bind("occurredAt", at(occurredAt))
            .map((row, ignored) -> new EffectiveActor(required(
                row, "principal_user_id", UUID.class
            )))
            .one()
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                CONFLICT, "GOLDEN_DATASET_AI_PRINCIPAL_GRANT_INVALID"
            )));
    }

    private Mono<StartWave> effectiveStartWave(StartWave command) {
        PushGoldenAiExecution execution = command.aiExecution();
        UUID grantId = execution == null
            ? null : execution.principalGrantId();
        return resolveActor(
            command.projectId(), command.goldenDatasetId(),
            command.actorUserId(), grantId, false, true
        ).flatMap(actor -> execution == null
            ? Mono.just(copy(command, actor))
            : startWaveOutputHash(command)
                .flatMap(outputHash -> recordAiExecution(
                    command.projectId(), command.goldenDatasetId(),
                    "START_WAVE", command.id(), outputHash,
                    command.requestFingerprint(),
                    command.idempotencyKeyHash(), command.actorUserId(),
                    command.occurredAt(), execution, "CURATOR"
                ))
                .map(verified -> copy(command, verified)));
    }

    private Mono<AssessReadiness> effectiveReadiness(
        AssessReadiness command
    ) {
        PushGoldenAiExecution execution = command.aiExecution();
        UUID grantId = execution == null
            ? null : execution.principalGrantId();
        return resolveActor(
            command.projectId(), command.goldenDatasetId(),
            command.actorUserId(), grantId, false, true
        ).flatMap(actor -> execution == null
            ? Mono.just(copy(command, actor))
            : readinessOutputHash(command)
                .flatMap(outputHash -> recordAiExecution(
                    command.projectId(), command.goldenDatasetId(),
                    "ASSESS_READINESS", command.id(), outputHash,
                    command.requestFingerprint(),
                    command.idempotencyKeyHash(), command.actorUserId(),
                    command.assessedAt(), execution, "CURATOR"
                ))
                .map(verified -> copy(command, verified)));
    }

    private Mono<String> startWaveOutputHash(StartWave command) {
        return storedOrJsonHash(
            "push_quality_golden_dataset_waves", "selection_hash",
            command.id(), command.selectionManifest(), "selectionManifest"
        );
    }

    private Mono<String> readinessOutputHash(AssessReadiness command) {
        return storedOrJsonHash(
            "push_quality_golden_dataset_readiness_assessments",
            "assessment_hash", command.id(), command.assessmentSnapshot(),
            "assessmentSnapshot"
        );
    }

    private Mono<String> storedOrJsonHash(
        String table,
        String hashColumn,
        UUID subjectId,
        JsonNode value,
        String field
    ) {
        String sql = """
                SELECT COALESCE(
                    (SELECT %s FROM %s WHERE id = :subjectId),
                    encode(digest(convert_to(
                        CAST(:value AS JSONB)::TEXT, 'UTF8'
                    ), 'sha256'), 'hex')
                ) AS value
                """.formatted(hashColumn, table);
        return database.sql(sql)
            .bind("subjectId", subjectId)
            .bind("value", json.write(value, field))
            .map((row, ignored) -> required(row, "value", String.class))
            .one();
    }

    private Mono<ClaimAssignment> effectiveClaim(ClaimAssignment command) {
        return resolveActor(
            command.projectId(), command.goldenDatasetId(),
            command.actorUserId(), command.aiPrincipalGrantId(),
            command.adjudicator(), false
        ).map(actor -> new ClaimAssignment(
            command.projectId(), command.goldenDatasetId(), actor.userId(),
            command.adjudicator(), command.leaseTokenHash(),
            command.leaseDuration(), command.now(),
            command.aiPrincipalGrantId()
        ));
    }

    private Mono<SubmitVote> effectiveVote(SubmitVote command) {
        PushGoldenAiExecution execution = command.aiExecution();
        UUID grantId = execution == null
            ? null : execution.principalGrantId();
        return resolveActor(
            command.projectId(), command.goldenDatasetId(),
            command.actorUserId(), grantId, command.adjudication(), false
        ).map(actor -> new SubmitVote(
            command.voteId(), command.projectId(),
            command.goldenDatasetId(), command.unitId(), actor.userId(),
            command.adjudication(), command.expectedAssignmentRevision(),
            command.leaseTokenHash(), command.label(), command.rationale(),
            command.requestFingerprint(), command.idempotencyKeyHash(),
            command.correlationId(), command.submittedAt(),
            command.aiExecution()
        ));
    }

    private Mono<Void> recordVoteExecution(
        SubmitVote original,
        SubmitVote effective,
        LockedAssignment assignment
    ) {
        PushGoldenAiExecution execution = original.aiExecution();
        if (execution == null) return Mono.empty();
        String operation = original.adjudication()
            ? "ADJUDICATE" : "SUBMIT_VOTE";
        return voteHash(effective, assignment)
            .flatMap(outputHash -> recordAiExecution(
                effective.projectId(), effective.goldenDatasetId(),
                operation, effective.voteId(), outputHash,
                effective.requestFingerprint(),
                effective.idempotencyKeyHash(), original.actorUserId(),
                effective.submittedAt(), execution, assignment.role()
            ))
            .filter(actor -> actor.userId().equals(assignment.actorUserId()))
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                CONFLICT, "GOLDEN_DATASET_AI_PRINCIPAL_GRANT_INVALID"
            )))
            .then();
    }

    private Mono<String> voteHash(
        SubmitVote command,
        LockedAssignment assignment
    ) {
        return database.sql("""
                SELECT push_quality_golden_ai_vote_hash_v771(
                    :voteId, :assignmentId, :unitId, :waveId,
                    :goldenDatasetId, :evaluatorCode, :reviewerUserId,
                    :reviewerRole, 1, :label, :rationale, NULL::UUID
                )::TEXT AS value
                """)
            .bind("voteId", command.voteId())
            .bind("assignmentId", assignment.id())
            .bind("unitId", assignment.unitId())
            .bind("waveId", assignment.waveId())
            .bind("goldenDatasetId", assignment.goldenDatasetId())
            .bind("evaluatorCode", assignment.evaluatorCode())
            .bind("reviewerUserId", assignment.actorUserId())
            .bind("reviewerRole", assignment.role())
            .bind("label", command.label())
            .bind("rationale", command.rationale())
            .map((row, ignored) -> required(row, "value", String.class))
            .one();
    }

    private static StartWave copy(
        StartWave command,
        EffectiveActor actor
    ) {
        return new StartWave(
            command.id(), command.eventId(), command.projectId(),
            command.goldenDatasetId(), command.evaluatorCode(),
            command.waveNumber(), command.targetSize(),
            command.expectedDatasetRevision(), command.selectionManifest(),
            command.selectionHash(), command.units(),
            command.requestFingerprint(), command.idempotencyKeyHash(),
            actor.actorId(), actor.userId(), command.correlationId(),
            command.occurredAt(), command.aiExecution(), command.sourcePurpose()
        );
    }

    private static AssessReadiness copy(
        AssessReadiness command,
        EffectiveActor actor
    ) {
        return new AssessReadiness(
            command.id(), command.eventId(), command.projectId(),
            command.goldenDatasetId(), command.evaluatorCode(),
            command.waveId(), command.expectedDatasetRevision(),
            command.expectedWaveRevision(), command.status(),
            command.requiredTarget(), command.labeledCount(),
            command.oraclePositiveCount(), command.oracleNegativeCount(),
            command.minimumSliceCount(), command.agreementAlpha(),
            command.agreementAlphaLower(),
            command.agreementCiHalfWidth(), command.reasonCodes(),
            command.assessmentSnapshot(), command.assessmentHash(),
            command.requestFingerprint(), command.idempotencyKeyHash(),
            actor.actorId(), actor.userId(), command.correlationId(),
            command.assessedAt(), command.aiExecution()
        );
    }

    private Mono<Void> lock(UUID projectId, UUID datasetId, int namespace) {
        return database.sql("""
                SELECT pg_advisory_xact_lock(hashtextextended(
                    :namespace || ':' || :projectId::TEXT || ':' ||
                    :datasetId::TEXT, 0
                ))
                """)
            .bind("namespace", Integer.toString(namespace))
            .bind("projectId", projectId).bind("datasetId", datasetId)
            .fetch().rowsUpdated().then();
    }

    private Wave wave(Row row, boolean replay) {
        return new Wave(
            required(row, "id", UUID.class),
            required(row, "golden_dataset_id", UUID.class),
            required(row, "project_id", UUID.class),
            required(row, "evaluator_code", String.class),
            number(row, "wave_number"),
            required(row, "status", String.class),
            number(row, "target_size"), number(row, "selected_size"),
            number(row, "adjudicated_size"),
            required(row, "selection_hash", String.class),
            required(row, "request_fingerprint", String.class),
            required(row, "aggregate_revision", Long.class),
            required(row, "dataset_revision", Long.class),
            instant(row, "created_at"), instant(row, "updated_at"), replay,
            SourcePurpose.valueOf(required(row, "source_purpose", String.class))
        );
    }

    private Assignment assignment(Row row) {
        return new Assignment(
            required(row, "id", UUID.class),
            required(row, "unit_id", UUID.class),
            required(row, "wave_id", UUID.class),
            required(row, "golden_dataset_id", UUID.class),
            required(row, "project_id", UUID.class),
            required(row, "evaluator_code", String.class),
            required(row, "assignment_role", String.class),
            required(row, "aggregate_revision", Long.class),
            required(row, "participant_user_id", UUID.class),
            row.get("source_item_id", UUID.class),
            number(row, "ordinal"),
            required(row, "artifact_locator", String.class),
            instant(row, "lease_expires_at"),
            number(row, "completed_by_actor"),
            number(row, "total_in_dataset"),
            row.get("execution_candidate_id", UUID.class) == null ? null : new ExecutionSource(
                required(row, "execution_candidate_id", UUID.class),
                required(row, "execution_artifact_hash", String.class), instant(row, "execution_expires_at"))
        );
    }

    private VoteResult voteResult(Row row, boolean replay) {
        return new VoteResult(
            required(row, "id", UUID.class),
            required(row, "unit_id", UUID.class),
            required(row, "wave_id", UUID.class),
            required(row, "golden_dataset_id", UUID.class),
            required(row, "evaluator_code", String.class),
            required(row, "reviewer_role", String.class),
            required(row, "label", String.class),
            required(row, "assignment_state", String.class),
            required(row, "wave_status", String.class),
            required(row, "wave_revision", Long.class),
            instant(row, "submitted_at"), replay
        );
    }

    private ReadinessResult readinessResult(Row row, boolean replay) {
        return new ReadinessResult(
            required(row, "id", UUID.class),
            required(row, "golden_dataset_id", UUID.class),
            required(row, "wave_id", UUID.class),
            required(row, "evaluator_code", String.class),
            number(row, "assessment_sequence"),
            required(row, "status", String.class),
            number(row, "labeled_count"),
            number(row, "oracle_positive_count"),
            number(row, "oracle_negative_count"),
            number(row, "minimum_slice_count"),
            decimal(row, "agreement_alpha"),
            decimal(row, "agreement_alpha_lower"),
            decimal(row, "agreement_ci_half_width"),
            json.readStringList(row.get("reason_codes"), "reason_codes"),
            required(row, "assessment_hash", String.class),
            required(row, "dataset_status", String.class),
            required(row, "dataset_revision", Long.class),
            required(row, "wave_revision", Long.class),
            instant(row, "assessed_at"), replay
        );
    }

    private static int number(Row row, String column) {
        Number value = row.get(column, Number.class);
        if (value == null) throw new IllegalStateException(
            column + " is required"
        );
        return value.intValue();
    }

    private static Double decimal(Row row, String column) {
        Number value = row.get(column, Number.class);
        return value == null ? null : value.doubleValue();
    }

    private static Instant instant(Row row, String column) {
        OffsetDateTime value = row.get(column, OffsetDateTime.class);
        if (value == null) throw new IllegalStateException(
            column + " is required"
        );
        return value.toInstant();
    }

    private static OffsetDateTime at(Instant value) {
        return OffsetDateTime.ofInstant(value, ZoneOffset.UTC);
    }

    private static <T> T required(Row row, String column, Class<T> type) {
        T value = row.get(column, type);
        if (value == null) throw new IllegalStateException(
            column + " is required"
        );
        return value;
    }

    private static <T> DatabaseClient.GenericExecuteSpec bindNullable(
        DatabaseClient.GenericExecuteSpec spec,
        String name,
        T value,
        Class<T> type
    ) {
        return value == null ? spec.bindNull(name, type)
            : spec.bind(name, value);
    }
}
