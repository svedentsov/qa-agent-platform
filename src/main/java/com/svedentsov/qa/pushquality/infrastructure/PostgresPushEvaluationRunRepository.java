package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushRunRepositoryPort;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.SourceAccess;
import com.svedentsov.qa.pushquality.application.PushQualityAuditReceiptBoundary;
import com.svedentsov.qa.pushquality.application.PushQualityAuditPort;
import com.svedentsov.qa.pushquality.application.port.audit.PushRunAuditPort;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.ColumnMapping;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Preflight;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.PreflightStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.PublishedProfile;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .ProfileScorePolicy;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .ProfileRuntimeSnapshot;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts
        .EvaluationProfileOption;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Run;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunType;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RescoreCommit;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.StartCommit;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.SourceState;
import io.r2dbc.postgresql.codec.Json;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Flux;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static com.svedentsov.qa.pushquality.application.PushQualityMetricsPort.RunMetricStatus.STARTED;

@Repository
public class PostgresPushEvaluationRunRepository implements PushRunRepositoryPort {

    private static final Duration ABANDONED_DRAFT_TTL = Duration.ofHours(24);

    private static final String RUN_COLUMNS = """
            id, project_id, owner_id, source_artifact_uri, source_sha256,
            preflight_status, preflight_summary_json, column_mapping_json,
            profile_id, profile_version, status, progress, total_rows, processed_rows,
            total_score, verdict, decision_version, created_at, uploaded_at, started_at,
            updated_at, completed_at, failure_code, parent_run_id, root_run_id,
            run_type, version,
            config_fingerprint, idempotency_key_hash
            """;

    private final DatabaseClient databaseClient;
    private final TransactionalOperator transactions;
    private final ObjectMapper objectMapper;
    private final PushRunAuditPort audit;
    private final PushQualityAuditReceiptBoundary auditReceipts;
    private final PushQualityOperationalMetrics metrics;

    @Autowired
    public PostgresPushEvaluationRunRepository(
            DatabaseClient databaseClient,
            ReactiveTransactionManager transactionManager,
            ObjectMapper objectMapper,
            PushQualityAuditPort audit,
            PushQualityAuditReceiptBoundary auditReceipts,
            PushQualityOperationalMetrics metrics
    ) {
        this.databaseClient = databaseClient;
        this.transactions = TransactionalOperator.create(transactionManager);
        this.objectMapper = objectMapper;
        this.audit = audit;
        this.auditReceipts = auditReceipts;
        this.metrics = metrics;
    }

    public PostgresPushEvaluationRunRepository(
            DatabaseClient databaseClient,
            ReactiveTransactionManager transactionManager,
            ObjectMapper objectMapper,
            PushQualityAuditPort audit,
            PushQualityAuditReceiptBoundary auditReceipts
    ) {
        this(
                databaseClient,
                transactionManager,
                objectMapper,
                audit,
                auditReceipts,
                PushQualityOperationalMetrics.noop()
        );
    }

    @Override
    public Mono<Run> insertDraft(Run draft, long sourceBytes) {
        return insertDraft(draft, sourceBytes, "V1");
    }

    @Override
    public Mono<Run> insertDraft(
            Run draft,
            long sourceBytes,
            String auditApiVersion
    ) {
        if (!"V1".equals(auditApiVersion)) {
            return Mono.error(new IllegalArgumentException(
                    "Push audit API version must be V1"
            ));
        }
        String preflightJson = json(draft.preflight().withoutPreview());
        if (draft.sourceFilename() != null && !draft.sourceFilename().isBlank()) {
            try {
                var node = objectMapper.readTree(preflightJson);
                ((com.fasterxml.jackson.databind.node.ObjectNode) node).put(
                        "sourceFilename", draft.sourceFilename());
                preflightJson = objectMapper.writeValueAsString(node);
            } catch (Exception exception) {
                return Mono.error(new IllegalStateException(
                        "Could not persist Push Quality source filename", exception));
            }
        }
        final String persistedPreflightJson = preflightJson;
        Mono<Run> work = databaseNow().flatMap(uploadedAt ->
                databaseClient.sql("""
                                INSERT INTO push_evaluation_runs (
                                    id, project_id, owner_id, source_artifact_uri, source_sha256,
                                    source_state, retention_policy_version,
                                    draft_expires_at, source_expires_at,
                                    metadata_expires_at, retention_deadline, preflight_status,
                                    preflight_summary_json, status, progress, total_rows, processed_rows,
                                    decision_version, created_at, uploaded_at, updated_at,
                                    run_type, version, audit_api_version
                                ) VALUES (
                                    :id, :projectId, :ownerId, :sourceArtifactUri, :sourceSha256,
                                    'AVAILABLE', 'push-retention-v1',
                                    :retentionDeadline, NULL, NULL,
                                    :retentionDeadline, :preflightStatus,
                                    CAST(:preflightJson AS jsonb), 'UPLOADED', 0, :totalRows, 0,
                                    0, :uploadedAt, :uploadedAt, :uploadedAt,
                                    'INITIAL', 0, :auditApiVersion
                                )
                                """)
                        .bind("id", draft.id())
                        .bind("projectId", draft.projectId())
                        .bind("ownerId", draft.ownerId())
                        .bind("sourceArtifactUri", draft.sourceArtifactUri())
                        .bind("sourceSha256", draft.sourceSha256())
                        .bind("retentionDeadline", offset(
                                uploadedAt.plus(ABANDONED_DRAFT_TTL)
                        ))
                        .bind("preflightStatus", draft.preflight().status().name())
                        .bind("preflightJson", persistedPreflightJson)
                        .bind("totalRows", draft.totalRows())
                        .bind("uploadedAt", offset(uploadedAt))
                        .bind("auditApiVersion", auditApiVersion)
                        .fetch()
                        .rowsUpdated()
                        .flatMap(updated -> updated == 1
                                ? insertStateEvent(draft, uploadedAt)
                                : Mono.error(new IllegalStateException(
                                        "Push Quality draft was not inserted"
                                )))
                        .then(auditReceipts.registerInCurrentTransaction(
                                PushQualityAuditReceiptBoundary.Event.UPLOAD_COMPLETED,
                                draft.id(),
                                uploadedAt
                        ))
                        .then(auditReceipts.registerInCurrentTransaction(
                                PushQualityAuditReceiptBoundary.Event.PREFLIGHT_COMPLETED,
                                draft.id(),
                                uploadedAt
                        ))
                        .then(audit.uploadCompleted(
                                new PushQualityAuditPort.UploadCompleted(
                                        draft.projectId(),
                                        draft.id(),
                                        uploadedAt,
                                        draft.sourceSha256(),
                                        sourceBytes
                                )
                        ))
                        .then(audit.preflightCompleted(
                                new PushQualityAuditPort.PreflightCompleted(
                                        draft.projectId(),
                                        draft.id(),
                                        uploadedAt,
                                        draft.preflight().status(),
                                        draft.preflight().startAllowed(),
                                        draft.preflight().totalRows(),
                                        draft.preflight().headers().size()
                                )
                        ))
                        .then(findById(draft.id()))
        );
        return transactions.transactional(work);
    }

    @Override
    public Mono<Run> findById(UUID runId) {
        if (runId == null) {
            return Mono.empty();
        }
        return databaseClient.sql("SELECT " + RUN_COLUMNS
                        + " FROM push_quality_product_runs_v1"
                        + " WHERE id = :id")
                .bind("id", runId)
                .map((row, metadata) -> mapRun(row))
                .one();
    }

    @Override
    public Mono<String> findAuditApiVersion(
            UUID projectId,
            UUID runId
    ) {
        if (projectId == null || runId == null) {
            return Mono.empty();
        }
        return databaseClient.sql("""
                        SELECT audit_api_version
                          FROM push_evaluation_runs
                         WHERE project_id = :projectId
                           AND id = :runId
                        """)
                .bind("projectId", projectId)
                .bind("runId", runId)
                .map((row, metadata) -> row.get(
                        "audit_api_version",
                        String.class
                ))
                .one();
    }

    @Override
    public Mono<SourceAccess> findSourceAccess(UUID runId) {
        if (runId == null) {
            return Mono.empty();
        }
        return databaseClient.sql("""
                        SELECT id, project_id, effective_source_state,
                               observed_at
                          FROM push_quality_product_runs_v1
                         WHERE id = :id
                        """)
                .bind("id", runId)
                .map((row, metadata) -> new SourceAccess(
                        row.get("id", UUID.class),
                        row.get("project_id", UUID.class),
                        SourceState.valueOf(row.get(
                                "effective_source_state",
                                String.class
                        )),
                        instant(row.get("observed_at"))
                ))
                .one();
    }

    @Override
    public Mono<PublishedProfile> findPublishedProfile(UUID projectId, UUID profileId) {
        return databaseClient.sql("""
                        SELECT profile.id, profile.project_id, profile.version,
                               binding.availability_status AS status,
                               binding.profile_family_id,
                               binding.profile_schema_version,
                               profile.config_fingerprint,
                               profile.thresholds_json,
                               COALESCE(
                                   profile.thresholds_json ->> 'aiMode',
                                   'ADVISORY'
                               ) AS requested_ai_mode,
                               EXISTS (
                                   SELECT 1
                                     FROM push_evaluation_profile_defaults defaults
                                    WHERE defaults.project_id = profile.project_id
                                      AND defaults.profile_id = profile.id
                               ) AS is_default
                          FROM push_evaluation_profiles profile
                          JOIN push_evaluation_profile_version_bindings binding
                            ON binding.profile_id = profile.id
                           AND binding.project_id = profile.project_id
                         WHERE profile.id = :profileId
                           AND profile.project_id = :projectId
                           AND binding.availability_status IN (
                               'PUBLISHED', 'RETIRED'
                           )
                        """)
                .bind("profileId", profileId)
                .bind("projectId", projectId)
                .map((row, metadata) -> {
                    String schema = row.get(
                            "profile_schema_version",
                            String.class
                    );
                    ProfileScorePolicy score = scorePolicy(
                            row.get("thresholds_json"), schema
                    );
                    return new PublishedProfileHeader(
                            row.get("id", UUID.class),
                            row.get("project_id", UUID.class),
                            row.get("profile_family_id", UUID.class),
                            row.get("version", Integer.class),
                            row.get("status", String.class),
                            schema,
                            row.get("config_fingerprint", String.class),
                            row.get("requested_ai_mode", String.class),
                            Boolean.TRUE.equals(row.get(
                                    "is_default",
                                    Boolean.class
                            )),
                            score
                    );
                })
                .one()
                .map(PublishedProfileHeader::profile);
    }

    @Override
    public Flux<EvaluationProfileOption> listPublishedProfiles(
            UUID projectId
    ) {
        return databaseClient.sql("""
                        SELECT profile.id, binding.profile_family_id,
                               profile.name, profile.version,
                               EXISTS (
                                   SELECT 1
                                     FROM push_evaluation_profile_defaults defaults
                                    WHERE defaults.project_id = profile.project_id
                                      AND defaults.profile_id = profile.id
                               ) AS is_default,
                               COALESCE(
                                   profile.thresholds_json ->> 'aiMode',
                                   'ADVISORY'
                               ) AS requested_ai_mode
                          FROM push_evaluation_profiles profile
                          JOIN push_evaluation_profile_version_bindings binding
                            ON binding.profile_id = profile.id
                           AND binding.project_id = profile.project_id
                         WHERE profile.project_id = :projectId
                           AND binding.availability_status = 'PUBLISHED'
                         ORDER BY is_default DESC,
                                  lower(profile.name),
                                  profile.version DESC,
                                  profile.id
                        """)
                .bind("projectId", projectId)
                .map((row, metadata) -> new EvaluationProfileOption(
                        row.get("id", UUID.class),
                        row.get("profile_family_id", UUID.class),
                        row.get("name", String.class),
                        row.get("version", Integer.class),
                        Boolean.TRUE.equals(row.get(
                                "is_default",
                                Boolean.class
                        )),
                        row.get("requested_ai_mode", String.class)
                ))
                .all();
    }

    @Override
    public Mono<Run> start(StartCommit commit) {
        return Mono.defer(() -> {
            AtomicBoolean transitioned = new AtomicBoolean();
            Mono<Run> work = lockForStart(commit.runId())
                .switchIfEmpty(Mono.error(new OptimisticLockingFailureException(
                        "Push Quality run disappeared"
                )))
                // Read the admission time only after FOR UPDATE has been acquired.
                // A request timestamp captured before a lock wait must not authorize
                // a start that actually enters the state machine after retention.
                .flatMap(locked -> databaseNow().flatMap(admissionTime -> {
                    Run current = locked.run();
                    if (current.status() != RunStatus.UPLOADED) {
                        if (sameStartedCommand(current, commit)) {
                            return Mono.just(current);
                        }
                        if (current.status() == RunStatus.CANCELLED
                                && current.startedAt() == null
                                && "DRAFT_EXPIRED".equals(current.failureCode())) {
                            return Mono.error(draftExpired());
                        }
                        return Mono.error(new ResponseStatusException(
                                HttpStatus.CONFLICT,
                                "EVALUATION_ALREADY_STARTED"
                        ));
                    }
                    if (current.version() != commit.expectedVersion()) {
                        return Mono.error(new OptimisticLockingFailureException(
                                "Push Quality draft version changed"
                        ));
                    }
                    if (!"AVAILABLE".equals(locked.sourceState())
                            || current.sourceArtifactUri() == null
                            || current.sourceArtifactUri().isBlank()
                            || locked.retentionDeadline() == null) {
                        return Mono.error(new ResponseStatusException(
                                HttpStatus.GONE,
                                "SOURCE_UNAVAILABLE"
                        ));
                    }
                    if (!admissionTime.isBefore(locked.retentionDeadline())) {
                        return Mono.error(draftExpired());
                    }
                    ColumnMapping committedMapping = validateCommittedMapping(
                            current.preflight(),
                            commit.columnMapping()
                    );
                    Preflight resolvedPreflight = resolvedPreflight(
                            current.preflight(),
                            committedMapping
                    );
                    return lockStartProfileAuthority(commit)
                            .flatMap(profileAuthority ->
                            insertApproval(commit, admissionTime)
                            .then(updateStarted(
                                    commit,
                                    resolvedPreflight,
                                    admissionTime
                            ))
                            .flatMap(updated -> updated == 1
                                    ? appendStartedState(commit, admissionTime)
                                    // The run row is still locked and its status/version/source
                                    // predicates were validated above. The DB-time predicate is
                                    // the only condition that can legitimately expire here.
                                    : Mono.error(draftExpired()))
                            .then(enqueueJob(commit, admissionTime))
                            .then(auditReceipts.registerInCurrentTransaction(
                                    PushQualityAuditReceiptBoundary.Event
                                            .EVALUATION_STARTED,
                                    commit.runId(),
                                    admissionTime
                            ))
                            .then(audit.evaluationStarted(
                                    new PushQualityAuditPort.EvaluationStarted(
                                            commit.projectId(),
                                            commit.runId(),
                                            admissionTime,
                                            current.runType(),
                                            commit.profileVersion(),
                                            commit.configFingerprint(),
                                            commit.inputSnapshotHash(),
                                            commit.semanticApprovalId()
                                    )
                            ))
                            .then(findById(commit.runId()))
                            .doOnNext(ignored -> transitioned.set(true)));
                }));
            return transactions.transactional(work)
                    .doOnSuccess(run -> {
                        if (run != null && transitioned.get()) {
                            metrics.recordRunStatus(STARTED);
                        }
                    });
        });
    }

    @Override
    public Mono<Run> findRescoreByIdempotency(
            UUID projectId,
            String ownerId,
            UUID parentRunId,
            String idempotencyKeyHash
    ) {
        return findIdempotentRun(
                        projectId,
                        ownerId,
                        idempotencyKeyHash
                )
                .flatMap(existing -> exactRescoreReplay(
                        existing,
                        parentRunId
                ));
    }

    @Override
    public Mono<Run> rescore(RescoreCommit commit) {
        return Mono.defer(() -> {
            AtomicBoolean transitioned = new AtomicBoolean();
            Mono<Run> work = lockForRescore(commit.parentRunId())
                    .switchIfEmpty(Mono.error(new ResponseStatusException(
                            HttpStatus.NOT_FOUND,
                            "Evaluation run not found"
                    )))
                    .flatMap(parent -> findIdempotentRun(commit)
                            .flatMap(existing -> exactRescoreReplay(
                                    existing,
                                    commit
                            ))
                            .switchIfEmpty(databaseNow().flatMap(
                                    admissionTime -> {
                                        validateRescoreSource(
                                                parent,
                                                commit,
                                                admissionTime
                                        );
                                        return insertRescore(
                                                        parent,
                                                        commit,
                                                        admissionTime
                                                )
                                                .flatMap(updated -> {
                                                    if (updated == 0) {
                                                        return findIdempotentRun(
                                                                        commit
                                                                )
                                                                .flatMap(existing ->
                                                                        exactRescoreReplay(
                                                                                existing,
                                                                                commit
                                                                        ))
                                                                .switchIfEmpty(
                                                                        Mono.error(
                                                                                idempotencyConflict()
                                                                        )
                                                                );
                                                    }
                                                    UUID rootRunId =
                                                            parent.run().rootRunId()
                                                                    == null
                                                                    ? parent.run().id()
                                                                    : parent.run().rootRunId();
                                                    return insertRescoreApproval(
                                                                    parent,
                                                                    commit,
                                                                    admissionTime
                                                            )
                                                            .then(appendRescoreState(
                                                                    parent,
                                                                    commit,
                                                                    rootRunId,
                                                                    admissionTime
                                                            ))
                                                            .then(enqueueRescoreJob(
                                                                    commit,
                                                                    admissionTime
                                                            ))
                                                            .then(auditReceipts
                                                                    .registerInCurrentTransaction(
                                                                            PushQualityAuditReceiptBoundary
                                                                                    .Event
                                                                                    .EVALUATION_STARTED,
                                                                            commit.runId(),
                                                                            admissionTime
                                                                    ))
                                                            .then(audit.evaluationStarted(
                                                                    new PushQualityAuditPort
                                                                            .EvaluationStarted(
                                                                            commit.projectId(),
                                                                            commit.runId(),
                                                                            admissionTime,
                                                                            RunType.FULL_RESCORE,
                                                                            parent.run()
                                                                                    .profileVersion(),
                                                                            parent.run()
                                                                                    .configFingerprint(),
                                                                            parent.inputSnapshotHash(),
                                                                            commit.semanticApprovalId()
                                                                    )
                                                            ))
                                                            .then(findById(
                                                                    commit.runId()
                                                            ))
                                                            .doOnNext(ignored ->
                                                                    transitioned.set(true));
                                                });
                                    }
                            )));
            return transactions.transactional(work)
                    .doOnSuccess(run -> {
                        if (run != null && transitioned.get()) {
                            metrics.recordRunStatus(STARTED);
                        }
                    });
        });
    }

    private Mono<RescoreLockedRun> lockForRescore(UUID runId) {
        return databaseClient.sql(
                        "SELECT " + RUN_COLUMNS
                                + ", source_state, source_expires_at, "
                                + "input_snapshot_hash AS rescore_input_snapshot_hash "
                                + "FROM push_evaluation_runs "
                                + "WHERE project_id = ("
                                + "    SELECT project_id "
                                + "      FROM push_evaluation_runs "
                                + "     WHERE id = :id"
                                + ") "
                                + "AND id IN ("
                                + "    :id, "
                                + "    (SELECT COALESCE(root_run_id, id) "
                                + "       FROM push_evaluation_runs "
                                + "      WHERE id = :id)"
                                + ") "
                                + "ORDER BY id "
                                + "FOR UPDATE"
                )
                .bind("id", runId)
                .map((row, metadata) -> new RescoreLockCandidate(
                        mapRun(row),
                        row.get("source_state", String.class),
                        nullableInstant(row.get("source_expires_at")),
                        row.get(
                                "rescore_input_snapshot_hash",
                                String.class
                        )
                ))
                .all()
                .collectList()
                .flatMap(candidates -> {
                    RescoreLockCandidate parent = candidates.stream()
                            .filter(candidate ->
                                    candidate.run().id().equals(runId))
                            .findFirst()
                            .orElse(null);
                    if (parent == null) {
                        return Mono.empty();
                    }
                    UUID rootRunId = parent.run().rootRunId() == null
                            ? parent.run().id()
                            : parent.run().rootRunId();
                    RescoreLockCandidate canonicalRoot = candidates.stream()
                            .filter(candidate ->
                                    candidate.run().id().equals(rootRunId))
                            .findFirst()
                            .orElse(null);
                    if (canonicalRoot == null) {
                        return Mono.error(new ResponseStatusException(
                                HttpStatus.GONE,
                                "SOURCE_UNAVAILABLE"
                        ));
                    }
                    return Mono.just(new RescoreLockedRun(
                            parent.run(),
                            parent.sourceState(),
                            parent.sourceExpiresAt(),
                            parent.inputSnapshotHash(),
                            canonicalRoot.run(),
                            canonicalRoot.sourceState(),
                            canonicalRoot.sourceExpiresAt()
                    ));
                });
    }

    private Mono<Run> findIdempotentRun(RescoreCommit commit) {
        return findIdempotentRun(
                commit.projectId(),
                commit.ownerId(),
                commit.idempotencyKeyHash()
        );
    }

    private Mono<Run> findIdempotentRun(
            UUID projectId,
            String ownerId,
            String idempotencyKeyHash
    ) {
        return databaseClient.sql(
                        "SELECT " + RUN_COLUMNS
                                + " FROM push_evaluation_runs "
                                + "WHERE project_id = :projectId "
                                + "AND owner_id = :ownerId "
                                + "AND idempotency_key_hash = :idempotencyKeyHash"
                )
                .bind("projectId", projectId)
                .bind("ownerId", ownerId)
                .bind("idempotencyKeyHash", idempotencyKeyHash)
                .map((row, metadata) -> mapRun(row))
                .one();
    }

    private Mono<Run> exactRescoreReplay(
            Run existing,
            RescoreCommit commit
    ) {
        return exactRescoreReplay(existing, commit.parentRunId());
    }

    private Mono<Run> exactRescoreReplay(
            Run existing,
            UUID parentRunId
    ) {
        if (existing.runType() == RunType.FULL_RESCORE
                && parentRunId.equals(existing.parentRunId())) {
            return Mono.just(existing);
        }
        return Mono.error(idempotencyConflict());
    }

    private static void validateRescoreSource(
            RescoreLockedRun parent,
            RescoreCommit commit,
            Instant admissionTime
    ) {
        Run run = parent.run();
        if (run.startedAt() == null
                || !List.of(
                        RunStatus.COMPLETED,
                        RunStatus.FAILED,
                        RunStatus.CANCELLED
                ).contains(run.status())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "RESCORE_SOURCE_NOT_TERMINAL"
            );
        }
        if (!run.projectId().equals(commit.projectId())
                || !"AVAILABLE".equals(parent.sourceState())
                || run.sourceArtifactUri() == null
                || run.sourceArtifactUri().isBlank()
                || parent.sourceExpiresAt() == null
                || !admissionTime.isBefore(parent.sourceExpiresAt())
                || !run.sourceSha256().equals(commit.sourceSha256())) {
            throw new ResponseStatusException(
                    HttpStatus.GONE,
                    "SOURCE_UNAVAILABLE"
            );
        }
        Run canonicalRoot = parent.canonicalRoot();
        if (!run.projectId().equals(canonicalRoot.projectId())
                || !"AVAILABLE".equals(parent.canonicalSourceState())
                || canonicalRoot.sourceArtifactUri() == null
                || canonicalRoot.sourceArtifactUri().isBlank()
                || parent.canonicalSourceExpiresAt() == null
                || !admissionTime.isBefore(
                        parent.canonicalSourceExpiresAt()
                )
                || !run.sourceSha256().equals(
                        canonicalRoot.sourceSha256()
                )) {
            throw new ResponseStatusException(
                    HttpStatus.GONE,
                    "SOURCE_UNAVAILABLE"
            );
        }
        if (run.profileId() == null
                || run.profileVersion() == null
                || run.configFingerprint() == null
                || parent.inputSnapshotHash() == null) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "RESCORE_SNAPSHOT_UNAVAILABLE"
            );
        }
    }

    private Mono<Long> insertRescore(
            RescoreLockedRun parent,
            RescoreCommit commit,
            Instant admissionTime
    ) {
        return databaseClient.sql("""
                        INSERT INTO push_evaluation_runs (
                            id, project_id, owner_id,
                            source_artifact_uri, source_sha256, source_state,
                            retention_deadline,
                            retention_policy_version, preflight_status,
                            preflight_summary_json, column_mapping_json,
                            profile_id, profile_version, status, progress,
                            total_rows, processed_rows, partial_failure_count,
                            decision_version, created_at, uploaded_at,
                            started_at, updated_at, parent_run_id, root_run_id,
                            run_type, input_snapshot_json,
                            input_snapshot_hash, config_fingerprint,
                            semantic_approval_id, parent_decision_version,
                            review_cutoff, version, idempotency_key_hash
                        )
                        SELECT
                            :runId, source.project_id, :ownerId,
                            :sourceArtifactUri, :sourceSha256, 'AVAILABLE',
                            :familySourceExpiresAt,
                            source.retention_policy_version,
                            source.preflight_status,
                            source.preflight_summary_json,
                            source.column_mapping_json,
                            source.profile_id, source.profile_version,
                            'VALIDATING', 0, source.total_rows, 0, 0, 0,
                            :startedAt, :startedAt, :startedAt, :startedAt,
                            source.id,
                            COALESCE(source.root_run_id, source.id),
                            'FULL_RESCORE', source.input_snapshot_json,
                            source.input_snapshot_hash,
                            source.config_fingerprint,
                            :semanticApprovalId, source.decision_version,
                            :startedAt, 1, :idempotencyKeyHash
                          FROM push_evaluation_runs source
                         WHERE source.id = :parentRunId
                           AND source.project_id = :projectId
                        ON CONFLICT DO NOTHING
                        """)
                .bind("runId", commit.runId())
                .bind("ownerId", commit.ownerId())
                .bind("sourceArtifactUri", commit.sourceArtifactUri())
                .bind("sourceSha256", commit.sourceSha256())
                .bind(
                        "familySourceExpiresAt",
                        offset(parent.canonicalSourceExpiresAt())
                )
                .bind("startedAt", offset(admissionTime))
                .bind(
                        "semanticApprovalId",
                        commit.semanticApprovalId()
                )
                .bind(
                        "idempotencyKeyHash",
                        commit.idempotencyKeyHash()
                )
                .bind("parentRunId", parent.run().id())
                .bind("projectId", commit.projectId())
                .fetch()
                .rowsUpdated();
    }

    private Mono<Long> insertRescoreApproval(
            RescoreLockedRun parent,
            RescoreCommit commit,
            Instant admissionTime
    ) {
        return databaseClient.sql("""
                        INSERT INTO push_semantic_execution_approvals (
                            id, project_id, run_id,
                            evaluation_subject_type, evaluation_subject_id,
                            agent_name, config_fingerprint, permission_code,
                            authorized_read_scopes, authorized_write_scopes,
                            status, created_by, created_at, expires_at
                        ) VALUES (
                            :approvalId, :projectId, :runId,
                            'BATCH_RUN', :runId,
                            'push-message-semantic-evaluator',
                            :configFingerprint,
                            'PUSHQUALITY_SEMANTIC_EVALUATE',
                            '["PUSHQUALITY_SEMANTIC_BATCH_READ"]'::jsonb,
                            '["PUSHQUALITY_SEMANTIC_STAGE_RESULTS_WRITE"]'::jsonb,
                            'ACTIVE', :actorId, :createdAt, :expiresAt
                        )
                        """)
                .bind("approvalId", commit.semanticApprovalId())
                .bind("projectId", commit.projectId())
                .bind("runId", commit.runId())
                .bind(
                        "configFingerprint",
                        parent.run().configFingerprint()
                )
                .bind("actorId", commit.ownerId())
                .bind("createdAt", offset(admissionTime))
                .bind(
                        "expiresAt",
                        offset(admissionTime.plus(Duration.ofDays(7)))
                )
                .fetch()
                .rowsUpdated();
    }

    private Mono<Long> appendRescoreState(
            RescoreLockedRun parent,
            RescoreCommit commit,
            UUID rootRunId,
            Instant admissionTime
    ) {
        return databaseClient.sql("""
                        INSERT INTO push_evaluation_state_events (
                            id, project_id, run_id, sequence_number,
                            previous_status, new_status, reason_code,
                            actor_id, occurred_at, metadata_json
                        ) VALUES (
                            :eventId, :projectId, :runId, 1,
                            NULL, 'VALIDATING', 'FULL_RESCORE_STARTED',
                            :actorId, :occurredAt,
                            jsonb_build_object(
                                'parentRunId', CAST(:parentRunId AS text),
                                'rootRunId', CAST(:rootRunId AS text),
                                'configFingerprint', :configFingerprint,
                                'approvalId', CAST(:approvalId AS text)
                            )
                        )
                        """)
                .bind("eventId", UUID.randomUUID())
                .bind("projectId", commit.projectId())
                .bind("runId", commit.runId())
                .bind("actorId", commit.ownerId())
                .bind("occurredAt", offset(admissionTime))
                .bind("parentRunId", commit.parentRunId())
                .bind("rootRunId", rootRunId)
                .bind(
                        "configFingerprint",
                        parent.run().configFingerprint()
                )
                .bind("approvalId", commit.semanticApprovalId())
                .fetch()
                .rowsUpdated();
    }

    private Mono<Long> enqueueRescoreJob(
            RescoreCommit commit,
            Instant admissionTime
    ) {
        return databaseClient.sql("""
                        INSERT INTO push_evaluation_jobs (
                            run_id, project_id, status,
                            checkpoint_row_number, attempt_count,
                            next_attempt_at, created_at, updated_at
                        ) VALUES (
                            :runId, :projectId, 'QUEUED',
                            0, 0, :now, :now, :now
                        )
                        """)
                .bind("runId", commit.runId())
                .bind("projectId", commit.projectId())
                .bind("now", offset(admissionTime))
                .fetch()
                .rowsUpdated();
    }

    private static ResponseStatusException idempotencyConflict() {
        return new ResponseStatusException(
                HttpStatus.CONFLICT,
                "IDEMPOTENCY_KEY_REUSED"
        );
    }

    private Mono<Long> insertApproval(StartCommit commit, Instant admissionTime) {
        return databaseClient.sql("""
                        INSERT INTO push_semantic_execution_approvals (
                            id, project_id, run_id,
                            evaluation_subject_type, evaluation_subject_id,
                            agent_name, config_fingerprint, permission_code,
                            authorized_read_scopes, authorized_write_scopes,
                            status, created_by, created_at, expires_at
                        ) VALUES (
                            :approvalId, :projectId, :runId,
                            'BATCH_RUN', :runId,
                            'push-message-semantic-evaluator',
                            :configFingerprint, 'PUSHQUALITY_SEMANTIC_EVALUATE',
                            '["PUSHQUALITY_SEMANTIC_BATCH_READ"]'::jsonb,
                            '["PUSHQUALITY_SEMANTIC_STAGE_RESULTS_WRITE"]'::jsonb,
                            'ACTIVE', :actorId, :createdAt, :expiresAt
                        )
                        """)
                .bind("approvalId", commit.semanticApprovalId())
                .bind("projectId", commit.projectId())
                .bind("runId", commit.runId())
                .bind("configFingerprint", commit.configFingerprint())
                .bind("actorId", commit.ownerId())
                .bind("createdAt", offset(admissionTime))
                .bind("expiresAt", offset(admissionTime.plus(Duration.ofDays(7))))
                .fetch()
                .rowsUpdated();
    }

    private Mono<StartLockedRun> lockForStart(UUID runId) {
        return databaseClient.sql(
                        "SELECT " + RUN_COLUMNS
                                + ", source_state, draft_expires_at "
                                + "FROM push_evaluation_runs WHERE id = :id FOR UPDATE"
                )
                .bind("id", runId)
                .map((row, metadata) -> new StartLockedRun(
                        mapRun(row),
                        row.get("source_state", String.class),
                        nullableInstant(row.get("draft_expires_at"))
                ))
                .one();
    }

    /**
     * Fences retirement against the exact profile version selected by the
     * caller. A standalone evaluator publication is append-only at the database
     * boundary, so its exact immutable identity is sufficient; unlike the
     * mutable legacy profile, it must not require UPDATE privilege merely to
     * take a row lock during a read-only start fence.
     */
    private Mono<StartProfileAuthority> lockStartProfileAuthority(
            StartCommit commit
    ) {
        return standaloneEvaluatorPublication(commit)
                .map(publication -> lockStandaloneEvaluatorPublicationForStart(
                        commit,
                        publication
                ))
                .orElseGet(() -> lockLegacyProfileForStart(commit));
    }

    /**
     * A standalone evaluator start is fenced by the immutable evaluator publication,
     * not a V1-V3 profile row.  The application assembles this typed snapshot
     * server-side before the transactional start; its plan digest is checked
     * again against the append-only evaluator row to prevent a compatibility
     * fallback. No `FOR SHARE` lock is taken: PostgreSQL requires UPDATE
     * privilege for row locks, while the runtime role intentionally has only
     * SELECT/INSERT on this immutable authority table.
     */
    private Mono<StartProfileAuthority> lockStandaloneEvaluatorPublicationForStart(
            StartCommit commit,
            com.svedentsov.qa.pushquality.domain
                    .PushEvaluatorProfileContracts.Publication publication
    ) {
        if (!commit.projectId().equals(publication.projectId())
                || !commit.profileId().equals(publication.profileId())
                || commit.profileVersion() != publication.profileVersion()
                || !publication.hasStandaloneRuntimeConfiguration()) {
            return Mono.error(new ResponseStatusException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "EVALUATION_PROFILE_NOT_PUBLISHED"
            ));
        }
        return databaseClient.sql("""
                        SELECT publication.id
                          FROM push_evaluator_profile_publications publication
                         WHERE publication.project_id = :projectId
                           AND publication.profile_id = :profileId
                           AND publication.profile_version = :profileVersion
                           AND publication.execution_plan_digest = :planDigest
                           AND NULLIF(
                               publication.runtime_configuration_json,
                               'null'::jsonb
                           ) IS NOT NULL
                        """)
                .bind("projectId", commit.projectId())
                .bind("profileId", commit.profileId())
                .bind("profileVersion", commit.profileVersion())
                .bind("planDigest", publication.executionPlanDigest())
                .map((row, metadata) -> new StartProfileAuthority())
                .one()
                .switchIfEmpty(Mono.error(new ResponseStatusException(
                        HttpStatus.UNPROCESSABLE_ENTITY,
                        "EVALUATION_PROFILE_NOT_PUBLISHED"
                )));
    }

    private static Optional<com.svedentsov.qa.pushquality.domain
            .PushEvaluatorProfileContracts.Publication> standaloneEvaluatorPublication(
            StartCommit commit
    ) {
        Object rawRuntime = commit.inputSnapshot().get("profileRuntime");
        if (!(rawRuntime instanceof ProfileRuntimeSnapshot runtime)) {
            return Optional.empty();
        }
        return Optional.ofNullable(runtime.evaluatorPublication())
                .filter(com.svedentsov.qa.pushquality.domain
                        .PushEvaluatorProfileContracts.Publication
                        ::hasStandaloneRuntimeConfiguration);
    }

    private Mono<StartProfileAuthority> lockLegacyProfileForStart(
            StartCommit commit
    ) {
        return databaseClient.sql("""
                        SELECT binding.profile_schema_version
                          FROM push_evaluation_profile_version_bindings binding
                          JOIN push_evaluation_profiles profile
                            ON profile.id = binding.profile_id
                           AND profile.project_id = binding.project_id
                         WHERE binding.project_id = :projectId
                           AND binding.profile_id = :profileId
                           AND profile.version = :profileVersion
                           AND binding.availability_status = 'PUBLISHED'
                         FOR SHARE OF binding
                        """)
                .bind("projectId", commit.projectId())
                .bind("profileId", commit.profileId())
                .bind("profileVersion", commit.profileVersion())
                .map((row, metadata) -> new StartProfileAuthority())
                .one()
                .switchIfEmpty(Mono.error(new ResponseStatusException(
                        HttpStatus.UNPROCESSABLE_ENTITY,
                        "EVALUATION_PROFILE_NOT_PUBLISHED"
                )));
    }

    private Mono<Instant> databaseNow() {
        return databaseClient.sql("SELECT clock_timestamp() AS admission_time")
                .map((row, metadata) -> instant(row.get("admission_time")))
                .one();
    }

    private Mono<Long> updateStarted(
            StartCommit commit,
            Preflight resolvedPreflight,
            Instant admissionTime
    ) {
        return databaseClient.sql("""
                        UPDATE push_evaluation_runs
                           SET column_mapping_json = CAST(:mapping AS jsonb),
                               preflight_status = 'READY',
                               preflight_summary_json =
                                   CAST(:preflightSummary AS jsonb)
                                   || CASE
                                          WHEN preflight_summary_json ? 'sourceFilename'
                                          THEN jsonb_build_object(
                                              'sourceFilename',
                                              preflight_summary_json -> 'sourceFilename'
                                          )
                                          ELSE '{}'::jsonb
                                      END,
                               input_snapshot_json = CAST(:inputSnapshot AS jsonb),
                               profile_id = :profileId,
                               profile_version = :profileVersion,
                               status = 'VALIDATING',
                               started_at = :startedAt,
                               updated_at = :startedAt,
                               input_snapshot_hash = :inputSnapshotHash,
                               config_fingerprint = :configFingerprint,
                               semantic_approval_id = :semanticApprovalId,
                               idempotency_key_hash = :idempotencyKeyHash,
                               draft_expires_at = NULL,
                               retention_deadline = NULL,
                               version = version + 1
                         WHERE id = :runId
                           AND project_id = :projectId
                           AND status = 'UPLOADED'
                           AND version = :expectedVersion
                           AND source_state = 'AVAILABLE'
                           AND source_artifact_uri IS NOT NULL
                           AND btrim(source_artifact_uri) <> ''
                           AND draft_expires_at > clock_timestamp()
                        """)
                .bind("mapping", json(commit.columnMapping()))
                .bind("preflightSummary", json(resolvedPreflight.withoutPreview()))
                .bind("inputSnapshot", json(commit.inputSnapshot()))
                .bind("profileId", commit.profileId())
                .bind("profileVersion", commit.profileVersion())
                .bind("startedAt", offset(admissionTime))
                .bind("inputSnapshotHash", commit.inputSnapshotHash())
                .bind("configFingerprint", commit.configFingerprint())
                .bind("semanticApprovalId", commit.semanticApprovalId())
                .bind("idempotencyKeyHash", commit.idempotencyKeyHash())
                .bind("runId", commit.runId())
                .bind("projectId", commit.projectId())
                .bind("expectedVersion", commit.expectedVersion())
                .fetch()
                .rowsUpdated();
    }

    private static ResponseStatusException draftExpired() {
        return new ResponseStatusException(
                HttpStatus.GONE,
                "DRAFT_EXPIRED"
        );
    }

    private ColumnMapping validateCommittedMapping(
            Preflight preflight,
            Map<String, Object> rawMapping
    ) {
        if (!rawMapping.keySet().equals(Set.of("userId", "title", "description"))) {
            throw new ResponseStatusException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "COLUMN_MAPPING_INVALID"
            );
        }
        Object userId = rawMapping.get("userId");
        Object title = rawMapping.get("title");
        Object description = rawMapping.get("description");
        if (!(userId instanceof String)
                || !(title instanceof String)
                || !(description instanceof String)) {
            throw new ResponseStatusException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "COLUMN_MAPPING_INVALID"
            );
        }
        ColumnMapping mapping = new ColumnMapping(
                (String) userId,
                (String) title,
                (String) description
        );
        if (!mapping.complete()
                || mapping.selectedHeaders().stream().distinct().count() != 3
                || !preflight.headers().containsAll(mapping.selectedHeaders())) {
            throw new ResponseStatusException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "COLUMN_MAPPING_INVALID"
            );
        }
        return mapping;
    }

    private static Preflight resolvedPreflight(
            Preflight stored,
            ColumnMapping committedMapping
    ) {
        return new Preflight(
                PreflightStatus.READY,
                stored.encoding(),
                stored.delimiter(),
                stored.headers(),
                stored.totalRows(),
                stored.previewRowLimit(),
                List.of(),
                committedMapping,
                List.of()
        );
    }

    private Mono<Long> appendStartedState(
            StartCommit commit,
            Instant admissionTime
    ) {
        return databaseClient.sql("""
                        INSERT INTO push_evaluation_state_events (
                            id, project_id, run_id, sequence_number,
                            previous_status, new_status, reason_code,
                            actor_id, occurred_at, metadata_json
                        ) VALUES (
                            :eventId, :projectId, :runId, 2,
                            'UPLOADED', 'VALIDATING', 'EXPLICIT_START',
                            :actorId, :occurredAt,
                            jsonb_build_object(
                                'configFingerprint', :configFingerprint,
                                'approvalId', CAST(:approvalId AS text)
                            )
                        )
                        """)
                .bind("eventId", UUID.randomUUID())
                .bind("projectId", commit.projectId())
                .bind("runId", commit.runId())
                .bind("actorId", commit.ownerId())
                .bind("occurredAt", offset(admissionTime))
                .bind("configFingerprint", commit.configFingerprint())
                .bind("approvalId", commit.semanticApprovalId())
                .fetch()
                .rowsUpdated();
    }

    private Mono<Long> enqueueJob(StartCommit commit, Instant admissionTime) {
        return databaseClient.sql("""
                        INSERT INTO push_evaluation_jobs (
                            run_id, project_id, status, checkpoint_row_number,
                            attempt_count, next_attempt_at, created_at, updated_at
                        ) VALUES (
                            :runId, :projectId, 'QUEUED', 0,
                            0, :now, :now, :now
                        )
                        """)
                .bind("runId", commit.runId())
                .bind("projectId", commit.projectId())
                .bind("now", offset(admissionTime))
                .fetch()
                .rowsUpdated();
    }

    private Mono<Long> insertStateEvent(Run draft, Instant uploadedAt) {
        return databaseClient.sql("""
                        INSERT INTO push_evaluation_state_events (
                            id, project_id, run_id, sequence_number,
                            previous_status, new_status, reason_code,
                            actor_id, occurred_at, metadata_json
                        ) VALUES (
                            :eventId, :projectId, :runId, 1,
                            NULL, 'UPLOADED', 'UPLOAD_PREFLIGHT_COMPLETED',
                            :actorId, :occurredAt,
                            jsonb_build_object(
                                'sourceSha256', :sourceSha256,
                                'evaluationStarted', false
                            )
                        )
                        """)
                .bind("eventId", UUID.randomUUID())
                .bind("projectId", draft.projectId())
                .bind("runId", draft.id())
                .bind("actorId", draft.ownerId())
                .bind("occurredAt", offset(uploadedAt))
                .bind("sourceSha256", draft.sourceSha256())
                .fetch()
                .rowsUpdated();
    }

    private boolean sameStartedCommand(Run run, StartCommit commit) {
        return run.projectId().equals(commit.projectId())
                && commit.idempotencyKeyHash().equals(run.idempotencyKeyHash())
                && commit.configFingerprint().equals(run.configFingerprint());
    }

    private Run mapRun(io.r2dbc.spi.Row row) {
        return new Run(
                row.get("id", UUID.class),
                row.get("project_id", UUID.class),
                row.get("owner_id", String.class),
                row.get("source_artifact_uri", String.class),
                row.get("source_sha256", String.class),
                preflight(row.get("preflight_summary_json")),
                row.get("profile_id", UUID.class),
                row.get("profile_version", Integer.class),
                RunStatus.valueOf(row.get("status", String.class)),
                number(row.get("progress")).doubleValue(),
                number(row.get("total_rows")).intValue(),
                number(row.get("processed_rows")).intValue(),
                nullableDouble(row.get("total_score")),
                row.get("verdict", String.class),
                number(row.get("decision_version")).longValue(),
                instant(row.get("created_at")),
                instant(row.get("uploaded_at")),
                nullableInstant(row.get("started_at")),
                instant(row.get("updated_at")),
                nullableInstant(row.get("completed_at")),
                row.get("failure_code", String.class),
                row.get("parent_run_id", UUID.class),
                row.get("root_run_id", UUID.class),
                RunType.valueOf(row.get("run_type", String.class)),
                number(row.get("version")).longValue(),
                row.get("config_fingerprint", String.class),
                row.get("idempotency_key_hash", String.class),
                null
        ).withSourceFilename(sourceFilename(row.get("preflight_summary_json")));
    }

    private String sourceFilename(Object rawJson) {
        try {
            return objectMapper.readTree(jsonString(rawJson)).path("sourceFilename").asText(null);
        } catch (Exception exception) {
            return null;
        }
    }

    private Preflight preflight(Object rawJson) {
        try {
            var node = objectMapper.readTree(jsonString(rawJson));
            if (node instanceof com.fasterxml.jackson.databind.node.ObjectNode object) {
                object.remove("sourceFilename");
            }
            return objectMapper.treeToValue(node, Preflight.class);
        } catch (Exception exception) {
            throw new IllegalStateException("Stored Push Quality preflight is invalid", exception);
        }
    }

    private String json(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception exception) {
            throw new IllegalStateException("Could not serialize Push Quality data", exception);
        }
    }

    private <T> T readJson(Object value, Class<T> type) {
        try {
            return objectMapper.readValue(jsonString(value), type);
        } catch (Exception exception) {
            throw new IllegalStateException(
                    "Stored Push profile lineage is invalid",
                    exception
            );
        }
    }

    private ProfileScorePolicy scorePolicy(
            Object value,
            String profileSchemaVersion
    ) {
        if (!PushProfileCatalogContracts.PROFILE_SCHEMA_VERSION.equals(
                profileSchemaVersion
        )) {
            return null;
        }
        try {
            JsonNode thresholds = objectMapper.readTree(jsonString(value));
            JsonNode storedWeights = thresholds.path("weights");
            if (!storedWeights.isObject()) {
                throw new IllegalStateException(
                        "Stored Push profile evaluator weights are missing"
                );
            }
            Map<String, Integer> weights = new LinkedHashMap<>();
            storedWeights.fields().forEachRemaining(entry -> {
                if (!entry.getValue().isIntegralNumber()) {
                    throw new IllegalStateException(
                            "Stored Push profile evaluator weight is invalid"
                    );
                }
                weights.put(entry.getKey(), entry.getValue().intValue());
            });
            return new ProfileScorePolicy(
                    weights,
                    thresholds.path("rowThreshold").intValue(),
                    thresholds.path("batchThreshold").intValue(),
                    thresholds.path("reaction").textValue()
            );
        } catch (RuntimeException error) {
            throw error;
        } catch (Exception error) {
            throw new IllegalStateException(
                    "Stored Push profile score policy is invalid",
                    error
            );
        }
    }

    private static String jsonString(Object value) {
        if (value instanceof Json json) {
            return json.asString();
        }
        return String.valueOf(value);
    }

    private static Number number(Object value) {
        if (value instanceof Number number) {
            return number;
        }
        throw new IllegalStateException("Required numeric Push Quality column is missing");
    }

    private static Double nullableDouble(Object value) {
        return value == null ? null : number(value).doubleValue();
    }

    private static Instant instant(Object value) {
        Instant result = nullableInstant(value);
        if (result == null) {
            throw new IllegalStateException("Required Push Quality timestamp is missing");
        }
        return result;
    }

    private static Instant nullableInstant(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Instant instant) {
            return instant;
        }
        if (value instanceof OffsetDateTime offsetDateTime) {
            return offsetDateTime.toInstant();
        }
        throw new IllegalStateException("Unsupported Push Quality timestamp type: " + value.getClass());
    }

    private static OffsetDateTime offset(Instant value) {
        return value.atOffset(ZoneOffset.UTC);
    }

    private record StartLockedRun(
            Run run,
            String sourceState,
            Instant retentionDeadline
    ) {
    }

    private record StartProfileAuthority() {
    }

    private record PublishedProfileHeader(
            UUID id,
            UUID projectId,
            UUID profileFamilyId,
            int version,
            String status,
            String profileSchemaVersion,
            String configFingerprint,
            String requestedAiMode,
            boolean defaultProfile,
            ProfileScorePolicy scorePolicy
    ) {

        private PublishedProfile profile() {
            return new PublishedProfile(
                    id,
                    projectId,
                    profileFamilyId,
                    version,
                    status,
                    profileSchemaVersion,
                    configFingerprint,
                    requestedAiMode,
                    defaultProfile,
                    scorePolicy
            );
        }
    }

    private record RescoreLockedRun(
            Run run,
            String sourceState,
            Instant sourceExpiresAt,
            String inputSnapshotHash,
            Run canonicalRoot,
            String canonicalSourceState,
            Instant canonicalSourceExpiresAt
    ) {
    }

    private record RescoreLockCandidate(
            Run run,
            String sourceState,
            Instant sourceExpiresAt,
            String inputSnapshotHash
    ) {
    }
}
