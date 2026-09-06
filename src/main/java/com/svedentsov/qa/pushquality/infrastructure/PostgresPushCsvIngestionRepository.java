package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.IngestionArtifactBatch;
import com.svedentsov.qa.pushquality.application.port.ingestion.PushIngestionRepositoryPort;
import com.svedentsov.qa.pushquality.domain.PushCorrectedRunContracts.SelectedCorrection;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.InputSchemaSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunType;
import com.svedentsov.qa.pushquality.domain.PushEvaluationWorkContracts.ClaimedJob;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.IngestedRow;
import com.svedentsov.qa.pushquality.domain.PushIngestionContracts.IngestionContext;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenIsolationEvidence;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenIsolationEvidenceBuilder;
import com.svedentsov.qa.pushquality.evaluatorquality.application.PushGoldenIsolationEvidencePort;
import com.svedentsov.qa.pushquality.evaluatorquality.infrastructure.PostgresPushGoldenIsolationEvidenceRepository;
import io.r2dbc.postgresql.codec.Json;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.beans.factory.annotation.Autowired;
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
import java.util.HashSet;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

@Repository
public class PostgresPushCsvIngestionRepository implements PushIngestionRepositoryPort {

    private final DatabaseClient database;
    private final TransactionalOperator transactions;
    private final ObjectMapper objectMapper;
    private final PushGoldenIsolationEvidencePort isolationEvidence;

    public PostgresPushCsvIngestionRepository(
        DatabaseClient database,
        ReactiveTransactionManager transactionManager,
        ObjectMapper objectMapper
    ) {
        this(database, transactionManager, objectMapper,
            new PostgresPushGoldenIsolationEvidenceRepository(database, objectMapper, transactionManager));
    }

    @Autowired
    public PostgresPushCsvIngestionRepository(
        DatabaseClient database,
        ReactiveTransactionManager transactionManager,
        ObjectMapper objectMapper,
        PushGoldenIsolationEvidencePort isolationEvidence
    ) {
        this.database = database;
        this.transactions = TransactionalOperator.create(transactionManager);
        this.objectMapper = objectMapper;
        this.isolationEvidence = Objects.requireNonNull(isolationEvidence);
    }

    @Override
    public Mono<Boolean> requiresIsolationEvidence(UUID projectId) {
        return database.sql("""
                SELECT EXISTS (SELECT 1 FROM push_quality_golden_programs
                    WHERE project_id = :projectId) AS required
                """)
            .bind("projectId", projectId)
            .map((row, metadata) -> Boolean.TRUE.equals(row.get("required", Boolean.class)))
            .one();
    }

    @Override
    public Mono<IngestionContext> loadContext(UUID projectId, UUID runId) {
        return database.sql("""
                SELECT run.id, run.project_id,
                       COALESCE(run.root_run_id, run.id)
                           AS root_run_id,
                       run.run_type, run.owner_id,
                        run.source_artifact_uri,
                        run.column_mapping_json, run.total_rows,
                        run.profile_version,
                        run.config_fingerprint, run.started_at,
                        run.input_snapshot_json,
                        correction.parent_run_id
                           AS correction_parent_run_id,
                       correction.source_row_id
                           AS correction_source_row_id,
                       correction.origin_row_id
                           AS correction_origin_row_id,
                       correction.selected_row_evaluation_id,
                       correction.content_revision_id
                           AS selected_content_revision_id,
                       source_row.row_number
                           AS correction_row_number,
                       source_row.user_id_hmac
                           AS correction_user_id_hmac,
                       correction.selected_content_hash
                           AS correction_content_hash,
                       correction.child_content_artifact_locator
                           AS correction_artifact_locator
                  FROM push_evaluation_runs run
                  LEFT JOIN push_corrected_run_inputs correction
                    ON correction.child_run_id = run.id
                  LEFT JOIN push_evaluation_rows source_row
                    ON source_row.id = correction.source_row_id
                   AND source_row.project_id = run.project_id
                   AND source_row.run_id =
                       correction.parent_run_id
                  LEFT JOIN push_content_revisions content
                    ON content.id =
                       correction.content_revision_id
                   AND content.project_id = run.project_id
                   AND content.origin_row_id =
                       correction.origin_row_id
                  WHERE run.id = :runId
                   AND run.project_id = :projectId
                   AND run.status = 'VALIDATING'
                   AND run.started_at IS NOT NULL
                """)
            .bind("runId", runId)
            .bind("projectId", projectId)
            .map((row, metadata) -> new StoredIngestionContext(
                row.get("id", UUID.class),
                row.get("project_id", UUID.class),
                row.get("root_run_id", UUID.class),
                RunType.valueOf(
                    row.get("run_type", String.class)
                ),
                row.get("owner_id", String.class),
                row.get("source_artifact_uri", String.class),
                inputSchema(row.get("column_mapping_json")),
                number(row.get("total_rows")),
                number(row.get("profile_version")),
                row.get("config_fingerprint", String.class),
                instant(row.get("started_at")),
                selectedCorrection(row),
                row.get("input_snapshot_json")
            ))
            .one()
            .flatMap(stored -> Mono.justOrEmpty(
                    evaluatorScope(
                        stored.inputSnapshot()
                    )
                )
                .switchIfEmpty(Mono.error(new IllegalStateException(
                    "Evaluator publication is required for ingestion"
                )))
                .map(stored::context));
    }

    /**
     * Reads the exact evaluator execution authority from the run snapshot.
     */
    private Optional<IngestionProfileScope> evaluatorScope(
        Object inputSnapshot
    ) {
        if (inputSnapshot == null) {
            return Optional.empty();
        }
        try {
            String source = inputSnapshot instanceof Json json
                ? json.asString()
                : String.valueOf(inputSnapshot);
            JsonNode runtime = objectMapper.readTree(source)
                .path("profileRuntime");
            JsonNode publication = runtime.path("evaluatorPublication");
            if (!publication.isObject()) {
                return Optional.empty();
            }
            JsonNode runtimeConfiguration = publication.path(
                "runtimeConfiguration"
            );
            if (runtimeConfiguration.isMissingNode()
                || runtimeConfiguration.isNull()) {
                throw new IllegalStateException(
                    "Evaluator runtime configuration is missing"
                );
            }
            if (!runtimeConfiguration.isObject()
                || !publication.path("bindings").isArray()) {
                throw new IllegalStateException(
                    "Evaluator ingestion profile runtime is invalid"
                );
            }
            String schema = runtime.path("profileSchemaVersion").asText(null);
            if (schema == null || schema.isBlank()) {
                throw new IllegalStateException(
                    "Evaluator ingestion profile schema is missing"
                );
            }
            com.svedentsov.qa.pushquality.domain
                .PushEvaluationProfileSchemaCatalog.require(schema);
            for (JsonNode binding : publication.path("bindings")) {
                String taskType = binding.path("taskType").asText(null);
                if (taskType == null || taskType.isBlank()) {
                    throw new IllegalStateException(
                        "Evaluator ingestion binding is invalid"
                    );
                }
            }
            return Optional.of(new IngestionProfileScope(schema));
        } catch (IllegalStateException error) {
            throw error;
        } catch (Exception error) {
            throw new IllegalStateException(
                "Stored evaluator ingestion profile runtime is invalid",
                error
            );
        }
    }

    @Override
    public Mono<Boolean> verifyPersistedCorrection(
        IngestionContext context
    ) {
        SelectedCorrection correction = context.selectedCorrection();
        if (correction == null) {
            return Mono.just(false);
        }
        UUID expectedRowId =
            com.svedentsov.qa.pushquality.domain.PushStableIds
                .forRunRow(
                    context.runId(),
                    correction.rowNumber(),
                    "row"
                );
        DatabaseClient.GenericExecuteSpec query = database.sql("""
                SELECT EXISTS (
                    SELECT 1
                      FROM push_corrected_run_inputs input
                      JOIN push_evaluation_rows child_row
                        ON child_row.id = :expectedRowId
                       AND child_row.project_id = input.project_id
                       AND child_row.run_id = input.child_run_id
                       AND child_row.row_number = :rowNumber
                       AND child_row.origin_row_id =
                           input.origin_row_id
                       AND child_row.user_id_hmac IS NOT DISTINCT FROM :userIdHmac
                       AND child_row.content_hash =
                           input.selected_content_hash
                       AND child_row.source_state = 'AVAILABLE'
                       AND child_row.content_visibility =
                           'AVAILABLE'
                      JOIN push_content_revisions content
                        ON content.id = input.content_revision_id
                       AND content.project_id = input.project_id
                       AND content.origin_row_id =
                           input.origin_row_id
                       AND content.content_hash =
                           input.selected_content_hash
                     WHERE input.child_run_id = :runId
                       AND input.project_id = :projectId
                       AND input.source_row_id = :sourceRowId
                       AND input.selected_row_evaluation_id =
                           :rowEvaluationId
                       AND input.content_revision_id =
                           :contentRevisionId
                       AND input.selected_content_hash =
                           :contentHash
                       AND input.child_content_artifact_locator =
                           :artifactLocator
                ) AS matches
                """)
            .bind("expectedRowId", expectedRowId)
            .bind("rowNumber", correction.rowNumber())
            .bind("runId", context.runId())
            .bind("projectId", context.projectId())
            .bind("sourceRowId", correction.sourceRowId())
            .bind(
                "rowEvaluationId",
                correction.rowEvaluationId()
            )
            .bind(
                "contentRevisionId",
                correction.contentRevisionId()
            )
            .bind("contentHash", correction.contentHash())
            .bind(
                "artifactLocator",
                correction.artifactLocator()
            );
        query = bindNullableString(
            query,
            "userIdHmac",
            correction.userIdHmac()
        );
        return query
            .map((row, metadata) -> Boolean.TRUE.equals(
                row.get("matches", Boolean.class)
            ))
            .one()
            .defaultIfEmpty(false);
    }

    @Override
    public Mono<Void> persistRows(
        ClaimedJob job,
        IngestionContext context,
        List<IngestedRow> rows,
        IngestionArtifactBatch artifacts
    ) {
        return persistRows(job, context, rows, artifacts, Map.of());
    }

    @Override
    public Mono<Void> persistRows(
        ClaimedJob job,
        IngestionContext context,
        List<IngestedRow> rows,
        IngestionArtifactBatch artifacts,
        Map<UUID, PushGoldenIsolationEvidence> evidenceByRevision
    ) {
        if (rows == null || rows.isEmpty()) {
            return Mono.empty();
        }
        if (rows.size() > 500) {
            return Mono.error(new IllegalArgumentException(
                "Push Quality ingestion batch exceeds 500 rows"
            ));
        }
        if (artifacts == null) {
            return Mono.error(new IllegalArgumentException(
                "Push Quality ingestion artifact batch is required"
            ));
        }
        CheckpointRange checkpoint = checkpointRange(job, context, rows);
        final Map<UUID, PushGoldenIsolationEvidence> evidence;
        try {
            evidence = Map.copyOf(evidenceByRevision);
            if (evidence.size() > 500) throw new IllegalArgumentException();
        } catch (RuntimeException invalid) {
            return Mono.error(new IllegalArgumentException("INGESTION_ISOLATION_EVIDENCE_BINDING_MISMATCH"));
        }
        return Mono.defer(() -> {
            AtomicBoolean advancingCheckpoint = new AtomicBoolean();
            List<UUID> redundantArtifacts = new java.util.ArrayList<>();
            Mono<Void> work = lockWritableRun(context)
                .then(requiresIsolationEvidence(context.projectId()))
                .switchIfEmpty(Mono.error(new IllegalStateException("INGESTION_ISOLATION_CAPTURE_GATE_UNAVAILABLE")))
                .doOnNext(required -> validateEvidence(context, rows, evidence, required))
                .then(lockWritableClaim(job, checkpoint))
                .doOnNext(advancingCheckpoint::set)
                .flatMap(shouldAdvance -> artifacts.promote()
                    .thenMany(Flux.fromIterable(rows)
                        .concatMap(row -> insertContentRevision(
                            context,
                            row
                        )
                            .doOnNext(canonicalLocator -> {
                                if (shouldDeleteRedundantArtifact(
                                    context.runType(),
                                    canonicalLocator,
                                    row.contentLocator()
                                )) {
                                    redundantArtifacts.add(
                                        row.originRowId()
                                    );
                                }
                            })
                            .then(Mono.defer(() -> {
                                var captured = evidence.get(row.contentRevisionId());
                                return captured == null ? Mono.empty() : isolationEvidence.store(captured)
                                    .switchIfEmpty(Mono.error(new IllegalStateException("INGESTION_ISOLATION_EVIDENCE_WRITE_FAILED")))
                                    .flatMap(stored -> stored.equals(captured) ? Mono.just(stored)
                                        : Mono.error(new IllegalStateException("INGESTION_ISOLATION_EVIDENCE_WRITE_MISMATCH")))
                                    .then();
                            }))
                            .then(insertEvaluationRow(
                                context,
                                row
                            )), 1))
                    .then(Mono.defer(() -> artifacts.deletePublished(
                        List.copyOf(redundantArtifacts)
                    )))
                    .then(fenceCheckpoint(job, checkpoint))
                    .onErrorResume(error -> cleanupThenError(
                        artifacts.rollback(shouldAdvance),
                        error
                    )));
            return transactions.transactional(work)
                .onErrorResume(error -> cleanupThenError(
                    compensateAfterTransactionFailure(
                        context,
                        rows,
                        artifacts,
                        advancingCheckpoint.get()
                    ),
                    error
                ))
                .then(artifacts.discardStaging());
        });
    }

    private static void validateEvidence(IngestionContext context, List<IngestedRow> rows,
        Map<UUID, PushGoldenIsolationEvidence> evidence, boolean required) {
        if (!required) {
            if (!evidence.isEmpty()) throw new IllegalArgumentException("INGESTION_ISOLATION_CAPTURE_SCOPE_CHANGED");
            return;
        }
        var revisions = new HashSet<UUID>();
        for (var row : rows) {
            revisions.add(row.contentRevisionId());
            var captured = evidence.get(row.contentRevisionId());
            if (captured == null || !context.projectId().equals(captured.projectId())
                || !row.contentHash().equals(captured.fullContentHash())) {
                throw new IllegalArgumentException("INGESTION_ISOLATION_EVIDENCE_BINDING_MISMATCH");
            }
            PushGoldenIsolationEvidenceBuilder.verify(captured);
        }
        if (!revisions.equals(evidence.keySet())) {
            throw new IllegalArgumentException("INGESTION_ISOLATION_EVIDENCE_BINDING_MISMATCH");
        }
    }

    @Override
    public Mono<Long> countRows(UUID projectId, UUID runId) {
        return database.sql("""
                SELECT count(*) AS row_count
                  FROM push_evaluation_rows
                 WHERE project_id = :projectId
                   AND run_id = :runId
                """)
            .bind("projectId", projectId)
            .bind("runId", runId)
            .map((row, metadata) -> longNumber(row.get("row_count")))
            .one()
            .defaultIfEmpty(0L);
    }

    private Mono<Void> lockWritableRun(IngestionContext context) {
        return database.sql("""
                SELECT 1 AS writable
                  FROM push_evaluation_runs
                 WHERE id = :runId
                   AND project_id = :projectId
                   AND owner_id = :ownerId
                   AND status = 'VALIDATING'
                   AND started_at = :startedAt
                   AND total_rows = :expectedRows
                   AND profile_version = :profileVersion
                   AND config_fingerprint = :configFingerprint
                 FOR UPDATE
                """)
            .bind("runId", context.runId())
            .bind("projectId", context.projectId())
            .bind("ownerId", context.ownerId())
            .bind("startedAt", timestamp(context.startedAt()))
            .bind("expectedRows", context.expectedRows())
            .bind("profileVersion", context.profileVersion())
            .bind("configFingerprint", context.configFingerprint())
            .map((row, metadata) -> true)
            .one()
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "Push Quality validation stage is no longer writable"
            )))
            .then();
    }

    private Mono<Boolean> lockWritableClaim(
        ClaimedJob job,
        CheckpointRange checkpoint
    ) {
        return database.sql("""
                SELECT checkpoint_row_number
                  FROM push_evaluation_jobs
                 WHERE run_id = :runId
                   AND project_id = :projectId
                   AND status = 'CLAIMED'
                   AND lease_owner = :leaseOwner
                   AND lease_token = :leaseToken
                   AND lease_expires_at > clock_timestamp()
                   AND checkpoint_row_number IN (
                       :previousCheckpoint,
                       :nextCheckpoint
                   )
                 FOR UPDATE
                """)
            .bind("runId", job.runId())
            .bind("projectId", job.projectId())
            .bind("leaseOwner", job.leaseOwner())
            .bind("leaseToken", job.leaseToken())
            .bind("previousCheckpoint", checkpoint.previous())
            .bind("nextCheckpoint", checkpoint.next())
            .map((row, metadata) ->
                number(row.get("checkpoint_row_number"))
                    == checkpoint.previous())
            .one()
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "Push Quality validation worker lease or checkpoint was lost"
            )));
    }

    private Mono<Void> compensateAfterTransactionFailure(
        IngestionContext context,
        List<IngestedRow> rows,
        IngestionArtifactBatch artifacts,
        boolean advancingCheckpoint
    ) {
        Mono<Void> compensation = lockRunForCompensation(context)
            .then(countMatchingRows(context, rows))
            .flatMap(matching -> {
                if (matching == rows.size()) {
                    return artifacts.discardStaging();
                }
                if (matching == 0) {
                    return artifacts.rollback(advancingCheckpoint);
                }
                return Mono.error(new IllegalStateException(
                    "Push Quality ingestion transaction left partial rows"
                ));
            });
        return transactions.transactional(compensation);
    }

    private Mono<Void> lockRunForCompensation(IngestionContext context) {
        return database.sql("""
                SELECT 1 AS locked
                  FROM push_evaluation_runs
                 WHERE id = :runId
                   AND project_id = :projectId
                 FOR UPDATE
                """)
            .bind("runId", context.runId())
            .bind("projectId", context.projectId())
            .map((row, metadata) -> true)
            .one()
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "Push Quality run disappeared during artifact compensation"
            )))
            .then();
    }

    private Mono<Long> countMatchingRows(
        IngestionContext context,
        List<IngestedRow> rows
    ) {
        return Flux.fromIterable(rows)
            .concatMap(row -> {
                DatabaseClient.GenericExecuteSpec query = database.sql("""
                    SELECT count(*) AS matching
                      FROM push_evaluation_rows
                     WHERE id = :rowId
                       AND project_id = :projectId
                       AND run_id = :runId
                       AND row_number = :rowNumber
                       AND origin_row_id = :originRowId
                       AND user_id IS NOT DISTINCT FROM :userId
                       AND user_id_hmac IS NOT DISTINCT FROM :userIdHmac
                       AND content_hash = :contentHash
                    """)
                .bind("rowId", row.rowId())
                .bind("projectId", context.projectId())
                .bind("runId", context.runId())
                .bind("rowNumber", row.rowNumber())
                .bind("originRowId", row.originRowId())
                .bind("contentHash", row.contentHash());
                query = bindNullableString(query, "userId", row.userId());
                query = bindNullableString(
                    query,
                    "userIdHmac",
                    row.userIdHmac()
                );
                return query
                    .map((result, metadata) ->
                        longNumber(result.get("matching")))
                    .one();
            }, 1)
            .reduce(0L, Long::sum);
    }

    private Mono<Void> fenceCheckpoint(
        ClaimedJob job,
        CheckpointRange checkpoint
    ) {
        return database.sql("""
                UPDATE push_evaluation_jobs
                   SET checkpoint_row_number = :nextCheckpoint,
                       updated_at = GREATEST(updated_at, clock_timestamp())
                 WHERE run_id = :runId
                   AND project_id = :projectId
                   AND status = 'CLAIMED'
                   AND lease_owner = :leaseOwner
                   AND lease_token = :leaseToken
                   AND lease_expires_at > clock_timestamp()
                   AND checkpoint_row_number IN (
                       :previousCheckpoint,
                       :nextCheckpoint
                   )
                """)
            .bind("nextCheckpoint", checkpoint.next())
            .bind("runId", job.runId())
            .bind("projectId", job.projectId())
            .bind("leaseOwner", job.leaseOwner())
            .bind("leaseToken", job.leaseToken())
            .bind("previousCheckpoint", checkpoint.previous())
            .fetch()
            .rowsUpdated()
            .flatMap(updated -> updated == 1
                ? Mono.empty()
                : Mono.error(new IllegalStateException(
                "Push Quality validation final batch fence was lost"
            )));
    }

    private static CheckpointRange checkpointRange(
        ClaimedJob job,
        IngestionContext context,
        List<IngestedRow> rows
    ) {
        if (job == null
            || job.runStatus() != RunStatus.VALIDATING
            || !job.runId().equals(context.runId())
            || !job.projectId().equals(context.projectId())) {
            throw new IllegalArgumentException(
                "Push Quality validation claim does not match its context"
            );
        }
        int first = rows.getFirst().rowNumber();
        int expected = first;
        for (IngestedRow row : rows) {
            if (row == null || row.rowNumber() != expected) {
                throw new IllegalArgumentException(
                    "Push Quality validation batch must be contiguous and ordered"
                );
            }
            expected++;
        }
        int last = expected - 1;
        if (first < 1 || last > context.expectedRows()) {
            throw new IllegalArgumentException(
                "Push Quality validation checkpoint is outside the run"
            );
        }
        return new CheckpointRange(first - 1, last);
    }

    private Mono<String> insertContentRevision(
        IngestionContext context,
        IngestedRow row
    ) {
        boolean reuseExisting = context.runType() == RunType.FULL_RESCORE
            || context.runType() == RunType.ROW_CORRECTION;
        DatabaseClient.GenericExecuteSpec insert = database.sql("""
                INSERT INTO push_content_revisions (
                    id, project_id, origin_row_id, content_hash, insight_hash,
                    artifact_locator, content_visibility,
                    created_by, created_at, retention_deadline
                ) VALUES (
                    :id, :projectId, :originRowId, :contentHash, :insightHash,
                    :locator, 'AVAILABLE',
                    :createdBy, :createdAt, :retentionDeadline
                )
                ON CONFLICT (id) DO NOTHING
                RETURNING artifact_locator
                    AS canonical_artifact_locator
                """)
            .bind("id", row.contentRevisionId())
            .bind("projectId", context.projectId())
            .bind("originRowId", row.originRowId())
            .bind("contentHash", row.contentHash())
            .bind("locator", row.contentLocator())
            .bind("createdBy", row.createdBy())
            .bind("createdAt", timestamp(row.createdAt()));
        insert = bindNullableString(insert, "insightHash", row.insightHash());
        insert = row.retentionDeadline() == null
            ? insert.bindNull("retentionDeadline", OffsetDateTime.class)
            : insert.bind(
            "retentionDeadline",
            timestamp(row.retentionDeadline())
        );
        return insert
            .map((result, metadata) -> result.get(
                "canonical_artifact_locator",
                String.class
            ))
            .one()
            .switchIfEmpty(findCanonicalContentRevision(
                context,
                row,
                reuseExisting
            ));
    }

    static boolean shouldDeleteRedundantArtifact(
        RunType runType,
        String canonicalLocator,
        String runOwnedLocator
    ) {
        Objects.requireNonNull(runType, "runType");
        Objects.requireNonNull(canonicalLocator, "canonicalLocator");
        Objects.requireNonNull(runOwnedLocator, "runOwnedLocator");
        // A repeated or corrected run has its own retention window.  Its
        // normalized snapshot must therefore survive independently from the
        // canonical revision owned by an older run in the same lineage.
        return runType == RunType.INITIAL
            && !canonicalLocator.equals(runOwnedLocator);
    }

    private Mono<String> findCanonicalContentRevision(
        IngestionContext context,
        IngestedRow row,
        boolean reuseExisting
    ) {
        DatabaseClient.GenericExecuteSpec query = database.sql("""
                SELECT artifact_locator
                  FROM push_content_revisions
                 WHERE id = :id
                   AND project_id = :projectId
                   AND origin_row_id = :originRowId
                   AND content_hash = :contentHash
                   AND insight_hash IS NOT DISTINCT FROM :insightHash
                   AND (
                       :reuseExisting
                       OR artifact_locator = :locator
                   )
                """)
            .bind("id", row.contentRevisionId())
            .bind("projectId", context.projectId())
            .bind("originRowId", row.originRowId())
            .bind("contentHash", row.contentHash())
            .bind("reuseExisting", reuseExisting)
            .bind("locator", row.contentLocator());
        query = bindNullableString(query, "insightHash", row.insightHash());
        return query
            .map((result, metadata) -> result.get(
                "artifact_locator",
                String.class
            ))
            .one()
            .switchIfEmpty(Mono.error(new IllegalStateException(
                "Content revision idempotency mismatch"
            )));
    }

    private Mono<Long> insertEvaluationRow(
        IngestionContext context,
        IngestedRow row
    ) {
        DatabaseClient.GenericExecuteSpec insert = database.sql("""
                INSERT INTO push_evaluation_rows (
                    id, project_id, run_id, row_number, origin_row_id,
                    user_id, user_id_hmac, content_hash, insight_hash, source_state,
                    content_visibility, created_at, updated_at
                ) VALUES (
                    :id, :projectId, :runId, :rowNumber, :originRowId,
                    :userId, :userIdHmac, :contentHash, :insightHash, 'AVAILABLE',
                    'AVAILABLE', :createdAt, :createdAt
                )
                ON CONFLICT (id) DO UPDATE
                   SET id = EXCLUDED.id
                 WHERE push_evaluation_rows.project_id = EXCLUDED.project_id
                   AND push_evaluation_rows.run_id = EXCLUDED.run_id
                   AND push_evaluation_rows.row_number = EXCLUDED.row_number
                   AND push_evaluation_rows.origin_row_id = EXCLUDED.origin_row_id
                   AND push_evaluation_rows.user_id IS NOT DISTINCT FROM EXCLUDED.user_id
                   AND push_evaluation_rows.user_id_hmac IS NOT DISTINCT FROM EXCLUDED.user_id_hmac
                   AND push_evaluation_rows.content_hash = EXCLUDED.content_hash
                   AND push_evaluation_rows.insight_hash IS NOT DISTINCT FROM EXCLUDED.insight_hash
                """)
            .bind("id", row.rowId())
            .bind("projectId", context.projectId())
            .bind("runId", context.runId())
            .bind("rowNumber", row.rowNumber())
            .bind("originRowId", row.originRowId())
            .bind("contentHash", row.contentHash())
            .bind("createdAt", timestamp(row.createdAt()));
        insert = bindNullableString(insert, "userId", row.userId());
        insert = bindNullableString(insert, "userIdHmac", row.userIdHmac());
        insert = bindNullableString(insert, "insightHash", row.insightHash());
        return insert
            .fetch()
            .rowsUpdated()
            .flatMap(updated -> updated == 1
                ? Mono.just(updated)
                : Mono.error(new IllegalStateException(
                "Evaluation row idempotency mismatch"
            )));
    }

    private static DatabaseClient.GenericExecuteSpec bindNullableString(
        DatabaseClient.GenericExecuteSpec spec,
        String name,
        String value
    ) {
        return value == null
            ? spec.bindNull(name, String.class)
            : spec.bind(name, value);
    }

    private InputSchemaSnapshot inputSchema(Object raw) {
        try {
            String value = raw instanceof Json json ? json.asString() : String.valueOf(raw);
            return objectMapper.readValue(value, InputSchemaSnapshot.class);
        } catch (Exception exception) {
            throw new IllegalStateException("Stored Push Quality input schema is invalid", exception);
        }
    }

    private static SelectedCorrection selectedCorrection(
        io.r2dbc.spi.Row row
    ) {
        UUID rowEvaluationId = row.get(
            "selected_row_evaluation_id",
            UUID.class
        );
        if (rowEvaluationId == null) {
            return null;
        }
        return new SelectedCorrection(
            row.get("correction_parent_run_id", UUID.class),
            row.get("correction_source_row_id", UUID.class),
            row.get("correction_origin_row_id", UUID.class),
            rowEvaluationId,
            row.get(
                "selected_content_revision_id",
                UUID.class
            ),
            number(row.get("correction_row_number")),
            row.get("correction_user_id_hmac", String.class),
            row.get("correction_content_hash", String.class),
            row.get("correction_artifact_locator", String.class)
        );
    }

    private static int number(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        throw new IllegalStateException("Required Push Quality ingestion number is missing");
    }

    private static long longNumber(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        throw new IllegalStateException("Required Push Quality row count is missing");
    }

    private static Instant instant(Object value) {
        if (value instanceof Instant instant) {
            return instant;
        }
        if (value instanceof OffsetDateTime offsetDateTime) {
            return offsetDateTime.toInstant();
        }
        throw new IllegalStateException("Required Push Quality ingestion timestamp is missing");
    }

    private static OffsetDateTime timestamp(Instant value) {
        return value.atOffset(ZoneOffset.UTC);
    }

    private static <T> Mono<T> cleanupThenError(
        Mono<Void> cleanup,
        Throwable error
    ) {
        return cleanup
            .onErrorResume(cleanupFailure -> {
                error.addSuppressed(cleanupFailure);
                return Mono.empty();
            })
            .then(Mono.error(error));
    }

    private record CheckpointRange(int previous, int next) {
    }

    private record IngestionProfileScope(
        String profileSchemaVersion
    ) {
    }

    private record StoredIngestionContext(
        UUID runId,
        UUID projectId,
        UUID rootRunId,
        RunType runType,
        String ownerId,
        String sourceArtifactUri,
        InputSchemaSnapshot inputSchema,
        int expectedRows,
        int profileVersion,
        String configFingerprint,
        Instant startedAt,
        SelectedCorrection selectedCorrection,
        Object inputSnapshot
    ) {

        private IngestionContext context(IngestionProfileScope scope) {
            return new IngestionContext(
                runId,
                projectId,
                rootRunId,
                runType,
                ownerId,
                sourceArtifactUri,
                inputSchema,
                expectedRows,
                profileVersion,
                configFingerprint,
                startedAt,
                selectedCorrection,
                scope.profileSchemaVersion()
            );
        }
    }
}
