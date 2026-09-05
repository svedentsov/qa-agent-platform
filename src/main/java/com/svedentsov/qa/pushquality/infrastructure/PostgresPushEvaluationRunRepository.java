package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.SourceAccess;
import com.svedentsov.qa.pushquality.application.PushQualityAuditPort;
import com.svedentsov.qa.pushquality.application.PushQualityAuditReceiptBoundary;
import com.svedentsov.qa.pushquality.application.PushQualityMetricsPort;
import com.svedentsov.qa.pushquality.application.PushProjectSemanticBudgetPort;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.port.audit.PushRunAuditPort;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushRunRepositoryPort;
import com.svedentsov.qa.pushquality.application.port.evaluation.PushRunRepositoryPort.ReplaceDraftSource;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.*;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.SourceState;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts.SemanticTaskType;
import com.svedentsov.qa.pushquality.domain.PushProfileCatalogContracts;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.ScoreFormulaSnapshot;
import com.svedentsov.qa.pushquality.domain.numeric.PushScoreSnapshotContracts.ScoreDecisionPolicySnapshot;
import io.r2dbc.postgresql.codec.Json;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import org.springframework.web.server.ResponseStatusException;
import com.svedentsov.qa.shared.exception.NotFoundException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

import static com.svedentsov.qa.pushquality.application.PushQualityMetricsPort.RunMetricStatus.STARTED;

@Repository
public class PostgresPushEvaluationRunRepository implements PushRunRepositoryPort {

    private static final Duration ABANDONED_DRAFT_TTL = Duration.ofHours(24);
    private static final String AUDIT_API_VERSION = "V1";
    private static final String LEGACY_PROFILE_SCHEMA_VERSION =
        "push-evaluation-profile-v1";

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
    private final PushQualityMetricsPort metrics;
    private final PushProjectSemanticBudgetPort projectBudgets;
    private final PushDatasetRunDatabaseArtifacts sourceArtifacts;

    @Autowired
    public PostgresPushEvaluationRunRepository(
        DatabaseClient databaseClient,
        ReactiveTransactionManager transactionManager,
        ObjectMapper objectMapper,
        PushQualityAuditPort audit,
        PushQualityAuditReceiptBoundary auditReceipts,
        PushQualityMetricsPort metrics,
        PushProjectSemanticBudgetPort projectBudgets
    ) {
        this.databaseClient = databaseClient;
        this.transactions = TransactionalOperator.create(transactionManager);
        this.objectMapper = objectMapper;
        this.audit = audit;
        this.auditReceipts = auditReceipts;
        this.metrics = metrics;
        this.projectBudgets = Objects.requireNonNull(projectBudgets);
        this.sourceArtifacts = new PushDatasetRunDatabaseArtifacts(databaseClient);
    }

    @Override
    public Mono<Boolean> matchesPreparedStart(StartCommit commit) {
        return databaseClient.sql("""
            SELECT EXISTS(SELECT 1 FROM push_evaluation_runs
                WHERE id=:run AND project_id=:project AND owner_id=:owner AND started_at IS NOT NULL
                  AND profile_id=:profile AND profile_version=:version
                  AND idempotency_key_hash=:key AND config_fingerprint=:configuration
                  AND input_snapshot_hash=:inputHash AND input_snapshot_json=CAST(:snapshot AS jsonb)
                  AND semantic_approval_id=:approval) AS matches
            """).bind("run", commit.runId()).bind("project", commit.projectId()).bind("owner", commit.ownerId())
            .bind("profile", commit.profileId()).bind("version", commit.profileVersion())
            .bind("key", commit.idempotencyKeyHash()).bind("configuration", commit.configFingerprint())
            .bind("inputHash", commit.inputSnapshotHash()).bind("snapshot", json(commit.inputSnapshot()))
            .bind("approval", commit.semanticApprovalId()).map((row, ignored) -> row.get("matches", Boolean.class)).one();
    }

    @Override
    public Mono<Run> insertDraft(Run draft, long sourceBytes) {
        String preflightJson = preflightJson(draft.preflight(), draft.sourceFilename());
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
                        run_type, version, audit_api_version, audit_name,
                        audit_description
                    ) VALUES (
                        :id, :projectId, :ownerId, :sourceArtifactUri, :sourceSha256,
                        'AVAILABLE', 'push-retention-v1',
                        :retentionDeadline, NULL, NULL,
                        :retentionDeadline, :preflightStatus,
                        CAST(:preflightJson AS jsonb), 'UPLOADED', 0, :totalRows, 0,
                        0, :uploadedAt, :uploadedAt, :uploadedAt,
                        'INITIAL', 0, :auditApiVersion, :auditName,
                        :auditDescription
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
                .bind("auditApiVersion", AUDIT_API_VERSION)
                .bind("auditName", auditNameFromFilename(draft.sourceFilename()))
                .bindNull("auditDescription", String.class)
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
    public Mono<Run> replaceDraftSource(ReplaceDraftSource replacement) {
        Objects.requireNonNull(replacement, "replacement");
        byte[] sourceBytes = replacement.sourceBytes();
        if (sourceBytes.length > PushQualityStorageProperties.MAX_UPLOAD_BYTES
            || !PushDatasetRunDatabaseArtifacts.hash(sourceBytes)
                .equals(replacement.sourceSha256())) {
            return Mono.error(new IllegalArgumentException(
                "Replacement source identity is invalid"
            ));
        }
        String persistedPreflightJson = preflightJson(
            replacement.preflight(),
            replacement.sourceFilename()
        );
        return Mono.defer(() -> {
            Mono<Run> work = lockForDraftSourceReplacement(replacement.runId())
                .switchIfEmpty(Mono.error(new NotFoundException(
                    "Evaluation run not found"
                )))
                .flatMap(locked -> databaseNow().flatMap(now -> {
                    Run current = locked.run();
                    if (!current.projectId().equals(replacement.projectId())
                        || !current.ownerId().equals(replacement.ownerId())) {
                        return Mono.error(new NotFoundException(
                            "Evaluation run not found"
                        ));
                    }
                    if (current.status() != RunStatus.UPLOADED
                        || current.evaluationStarted()) {
                        return Mono.error(new PushQualityFailure(
                            PushQualityFailure.FailureKind.CONFLICT,
                            "EVALUATION_ALREADY_STARTED"
                        ));
                    }
                    if (current.version() != replacement.expectedVersion()) {
                        return Mono.error(new PushQualityFailure(
                            PushQualityFailure.FailureKind.PRECONDITION_FAILED,
                            "DRAFT_VERSION_MISMATCH"
                        ));
                    }
                    if (!"AVAILABLE".equals(locked.sourceState())
                        || current.sourceArtifactUri() == null
                        || current.sourceArtifactUri().isBlank()
                        || locked.draftExpiresAt() == null) {
                        return Mono.error(new PushQualityFailure(
                            PushQualityFailure.FailureKind.GONE,
                            "SOURCE_UNAVAILABLE"
                        ));
                    }
                    if (!now.isBefore(locked.draftExpiresAt())) {
                        return Mono.error(draftExpired());
                    }
                    return sourceArtifacts.replaceSourceInCurrentTransaction(
                            replacement.projectId(),
                            replacement.runId(),
                            current.sourceSha256(),
                            sourceBytes
                        )
                        .flatMap(stored -> updateDraftSourceSnapshot(
                            replacement,
                            persistedPreflightJson,
                            now
                        ).flatMap(updated -> updated == 1
                            ? insertDraftSourceReplacedEvent(
                                replacement,
                                current.sourceSha256(),
                                now
                            )
                            : Mono.error(new PushQualityFailure(
                                PushQualityFailure.FailureKind.PRECONDITION_FAILED,
                                "DRAFT_VERSION_MISMATCH"
                            ))))
                        .then(findById(replacement.runId()));
                }));
            return transactions.transactional(work);
        });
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
    public Mono<Map<String, Object>> findInputSnapshot(UUID runId) {
        if (runId == null) {
            return Mono.empty();
        }
        return databaseClient.sql("""
                SELECT input_snapshot_json
                  FROM push_evaluation_runs
                 WHERE id = :runId
                """)
            .bind("runId", runId)
            .map((row, metadata) -> {
                Object rawSnapshot = row.get("input_snapshot_json");
                if (rawSnapshot == null) {
                    throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "RESCORE_SNAPSHOT_UNAVAILABLE"
                    );
                }
                try {
                    return objectMapper.readValue(
                        jsonString(rawSnapshot),
                        new TypeReference<Map<String, Object>>() {
                        }
                    );
                } catch (Exception error) {
                    throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "RESCORE_SNAPSHOT_UNAVAILABLE",
                        error
                    );
                }
            })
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
                   AND binding.profile_schema_version IN (
                       'push-evaluation-profile-v1',
                       :profileSchemaVersion
                   )
                   AND binding.availability_status IN (
                       'PUBLISHED', 'RETIRED'
                   )
                """)
            .bind("profileId", profileId)
            .bind("projectId", projectId)
            .bind(
                "profileSchemaVersion",
                PushProfileCatalogContracts.PROFILE_SCHEMA_VERSION
            )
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
                   AND binding.profile_schema_version IN (
                       'push-evaluation-profile-v1',
                       :profileSchemaVersion
                   )
                 ORDER BY is_default DESC,
                          lower(profile.name),
                          profile.version DESC,
                          profile.id
                """)
            .bind("projectId", projectId)
            .bind(
                "profileSchemaVersion",
                PushProfileCatalogContracts.PROFILE_SCHEMA_VERSION
            )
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
                    Preflight resolvedPreflight = resolveInputSchema(
                        current.preflight(),
                        commit
                    );
                    return projectBudgetAdmission(current, commit)
                        .then(Mono.defer(() -> lockStartProfileAuthority(commit)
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
                                        .doOnNext(ignored -> transitioned.set(true)))));
                }));
            return transactions.transactional(work)
                .doOnSuccess(run -> {
                    if (run != null && transitioned.get()) {
                        metrics.recordRunStatus(STARTED);
                    }
                });
        });
    }

    private static PushQualityFailure projectBudgetFailure(
        PushProjectSemanticBudgetPort.StartRejection rejection
    ) {
        return new PushQualityFailure(
            PushQualityFailure.FailureKind.CONFLICT,
            rejection.name()
        );
    }

    private Mono<Void> projectBudgetAdmission(
        Run current,
        StartCommit commit
    ) {
        if (!requiresProjectBudgetAdmission(commit)) {
            return Mono.empty();
        }
        return projectBudgets.readForAdmission(current.projectId())
            .switchIfEmpty(Mono.error(new PushQualityFailure(
                PushQualityFailure.FailureKind.SERVICE_UNAVAILABLE,
                "PROJECT_BUDGET_UNAVAILABLE"
            )))
            .flatMap(snapshot -> {
                PushProjectSemanticBudgetPort.StartAdmission admission =
                    snapshot.startAdmission();
                if (admission.admitted()) {
                    return Mono.<Void>empty();
                }
                return Mono.<Void>error(
                    projectBudgetFailure(admission.rejection())
                );
            });
    }

    private static boolean requiresProjectBudgetAdmission(StartCommit commit) {
        Object rawRuntime = commit.inputSnapshot().get("profileRuntime");
        if (!(rawRuntime instanceof ProfileRuntimeSnapshot runtime)) {
            return false;
        }
        return runtime.evaluatorPublication().bindings().stream()
            .anyMatch(binding -> binding.taskType() == SemanticTaskType.CONFIGURABLE_EVALUATOR_EXECUTE
                && binding.executionConfiguration().mechanism() == ExecutionMechanism.LLM);
    }

    @Override
    public Mono<Run> findRescoreByIdempotency(
        UUID projectId,
        String ownerId,
        UUID parentRunId,
        UUID profileId,
        int profileVersion,
        String idempotencyKeyHash
    ) {
        return findIdempotentRun(
            projectId,
            ownerId,
            idempotencyKeyHash
            )
            .flatMap(existing -> exactRescoreReplay(
                existing,
                parentRunId,
                profileId,
                profileVersion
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
                                                commit.profileVersion(),
                                                commit.configFingerprint(),
                                                commit.inputSnapshotHash(),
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
        return exactRescoreReplay(
            existing,
            commit.parentRunId(),
            commit.profileId(),
            commit.profileVersion()
        );
    }

    private Mono<Run> exactRescoreReplay(
        Run existing,
        UUID parentRunId,
        UUID profileId,
        int profileVersion
    ) {
        if (existing.runType() == RunType.FULL_RESCORE
            && parentRunId.equals(existing.parentRunId())
            && profileId.equals(existing.profileId())
            && profileVersion == existing.profileVersion()) {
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
            || parent.inputSnapshotHash() == null
            || commit.profileId() == null
            || commit.profileVersion() < 1
            || commit.inputSnapshotHash() == null
            || commit.configFingerprint() == null
            || commit.inputSnapshot().isEmpty()) {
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
                    :profileId, :profileVersion,
                    'VALIDATING', 0, source.total_rows, 0, 0, 0,
                    :startedAt, :startedAt, :startedAt, :startedAt,
                    source.id,
                    COALESCE(source.root_run_id, source.id),
                    'FULL_RESCORE', CAST(:inputSnapshot AS jsonb),
                    :inputSnapshotHash,
                    :configFingerprint,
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
            .bind("profileId", commit.profileId())
            .bind("profileVersion", commit.profileVersion())
            .bind("inputSnapshot", json(commit.inputSnapshot()))
            .bind("inputSnapshotHash", commit.inputSnapshotHash())
            .bind("configFingerprint", commit.configFingerprint())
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
                commit.configFingerprint()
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
                commit.configFingerprint()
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

    private Mono<DraftSourceReplacementLockedRun> lockForDraftSourceReplacement(
        UUID runId
    ) {
        return databaseClient.sql(
                "SELECT " + RUN_COLUMNS
                    + ", source_state, draft_expires_at "
                    + "FROM push_evaluation_runs WHERE id = :id FOR UPDATE"
            )
            .bind("id", runId)
            .map((row, metadata) -> new DraftSourceReplacementLockedRun(
                mapRun(row),
                row.get("source_state", String.class),
                nullableInstant(row.get("draft_expires_at"))
            ))
            .one();
    }

    private Mono<Long> updateDraftSourceSnapshot(
        ReplaceDraftSource replacement,
        String preflightJson,
        Instant updatedAt
    ) {
        return databaseClient.sql("""
                UPDATE push_evaluation_runs
                   SET source_sha256 = :sourceSha256,
                       preflight_status = :preflightStatus,
                       preflight_summary_json = CAST(:preflightJson AS jsonb),
                       total_rows = :totalRows,
                       updated_at = :updatedAt,
                       version = version + 1
                 WHERE id = :runId
                   AND project_id = :projectId
                   AND owner_id = :ownerId
                   AND status = 'UPLOADED'
                   AND started_at IS NULL
                   AND version = :expectedVersion
                   AND source_state = 'AVAILABLE'
                   AND source_artifact_uri IS NOT NULL
                   AND btrim(source_artifact_uri) <> ''
                   AND draft_expires_at > :updatedAt
                   AND draft_expires_at > statement_timestamp()
                """)
            .bind("sourceSha256", replacement.sourceSha256())
            .bind("preflightStatus", replacement.preflight().status().name())
            .bind("preflightJson", preflightJson)
            .bind("totalRows", replacement.preflight().totalRows())
            .bind("updatedAt", offset(updatedAt))
            .bind("runId", replacement.runId())
            .bind("projectId", replacement.projectId())
            .bind("ownerId", replacement.ownerId())
            .bind("expectedVersion", replacement.expectedVersion())
            .fetch()
            .rowsUpdated();
    }

    private Mono<Long> insertDraftSourceReplacedEvent(
        ReplaceDraftSource replacement,
        String previousSourceSha256,
        Instant occurredAt
    ) {
        return databaseClient.sql("""
                INSERT INTO push_evaluation_state_events (
                    id, project_id, run_id, sequence_number,
                    previous_status, new_status, reason_code,
                    actor_id, occurred_at, metadata_json
                )
                SELECT :eventId, :projectId, :runId,
                       COALESCE(MAX(sequence_number), 0) + 1,
                       'UPLOADED', 'UPLOADED', 'DRAFT_SOURCE_REPLACED',
                       :actorId, :occurredAt,
                       jsonb_build_object(
                           'previousSourceSha256', :previousSourceSha256,
                           'sourceSha256', :sourceSha256,
                           'sourceBytes', :sourceBytes,
                           'evaluationStarted', false
                       )
                  FROM push_evaluation_state_events
                 WHERE run_id = :runId
                """)
            .bind("eventId", UUID.randomUUID())
            .bind("projectId", replacement.projectId())
            .bind("runId", replacement.runId())
            .bind("actorId", replacement.ownerId())
            .bind("occurredAt", offset(occurredAt))
            .bind("previousSourceSha256", previousSourceSha256)
            .bind("sourceSha256", replacement.sourceSha256())
            .bind("sourceBytes", (long) replacement.sourceBytes().length)
            .fetch()
            .rowsUpdated();
    }

    /**
     * Requires the immutable evaluator publication captured in the start
     * command. A mutable profile row is never an authority for a new start.
     */
    private Mono<StartProfileAuthority> lockStartProfileAuthority(
        StartCommit commit
    ) {
        Object rawRuntime = commit.inputSnapshot().get("profileRuntime");
        if (!(rawRuntime instanceof ProfileRuntimeSnapshot runtime)) {
            return Mono.error(new ResponseStatusException(
                HttpStatus.UNPROCESSABLE_ENTITY,
                "EVALUATION_PROFILE_NOT_PUBLISHED"
            ));
        }
        var publication = runtime.evaluatorPublication();
        if (publication == null
            || !publication.hasStandaloneRuntimeConfiguration()) {
            return Mono.error(new ResponseStatusException(
                HttpStatus.UNPROCESSABLE_ENTITY,
                "EVALUATION_PROFILE_NOT_PUBLISHED"
            ));
        }
        return lockStandaloneEvaluatorPublicationForStart(commit, publication);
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
            .bind("mapping", json(resolvedPreflight.inputSchema()))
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

    private Preflight resolveInputSchema(
        Preflight preflight,
        StartCommit commit
    ) {
        if (preflight.status() == PreflightStatus.INVALID_SCHEMA) {
            throw new ResponseStatusException(
                HttpStatus.UNPROCESSABLE_ENTITY,
                "INPUT_SCHEMA_INVALID"
            );
        }
        InputSchemaSnapshot requested;
        InputSchemaSnapshot resolved;
        try {
            requested = requestedInputSchema(commit);
            resolved = InputSchemaSnapshot.fromHeaders(
                preflight.headers(),
                requested.columnMapping()
            );
        } catch (RuntimeException exception) {
            throw new ResponseStatusException(
                HttpStatus.UNPROCESSABLE_ENTITY,
                "INPUT_SCHEMA_INVALID",
                exception
            );
        }
        if (!resolved.equals(requested) || !resolved.mappingReady()) {
            throw new ResponseStatusException(
                HttpStatus.UNPROCESSABLE_ENTITY,
                "INPUT_SCHEMA_INVALID"
            );
        }
        return new Preflight(
            PreflightStatus.READY,
            preflight.encoding(),
            preflight.delimiter(),
            preflight.headers(),
            preflight.totalRows(),
            preflight.previewRowLimit(),
            List.of(),
            resolved,
            List.of()
        );
    }

    private InputSchemaSnapshot requestedInputSchema(StartCommit commit) {
        Object value = commit.inputSnapshot().get("inputSchema");
        if (value instanceof InputSchemaSnapshot snapshot) {
            return snapshot;
        }
        return objectMapper.convertValue(value, InputSchemaSnapshot.class);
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

    private String preflightJson(Preflight preflight, String sourceFilename) {
        String serialized = json(preflight.withoutPreview());
        if (sourceFilename == null || sourceFilename.isBlank()) {
            return serialized;
        }
        try {
            var node = objectMapper.readTree(serialized);
            if (!(node instanceof com.fasterxml.jackson.databind.node.ObjectNode object)) {
                throw new IllegalStateException(
                    "Stored Push Quality preflight must be an object"
                );
            }
            object.put("sourceFilename", sourceFilename);
            return objectMapper.writeValueAsString(object);
        } catch (Exception exception) {
            throw new IllegalStateException(
                "Could not persist Push Quality source filename",
                exception
            );
        }
    }

    private static String auditNameFromFilename(String sourceFilename) {
        String candidate = sourceFilename == null ? "" : sourceFilename.strip();
        StringBuilder safe = new StringBuilder(candidate.length());
        candidate.codePoints()
            .filter(codePoint -> !Character.isISOControl(codePoint))
            .forEach(safe::appendCodePoint);
        candidate = safe.toString().strip();
        if (candidate.isEmpty()) {
            return "Аудит";
        }
        int codePointCount = candidate.codePointCount(0, candidate.length());
        if (codePointCount > 160) {
            candidate = candidate.substring(
                0,
                candidate.offsetByCodePoints(0, 160)
            );
        }
        return candidate;
    }

    private Preflight preflight(Object rawJson) {
        return readStoredPreflight(objectMapper, rawJson);
    }

    static Preflight readStoredPreflight(
        ObjectMapper objectMapper,
        Object rawJson
    ) {
        try {
            var node = objectMapper.readTree(jsonString(rawJson));
            if (!node.hasNonNull("inputSchema")) {
                List<String> headers = new ArrayList<>();
                node.path("headers").forEach(header ->
                    headers.add(header.asText()));
                return new Preflight(
                    PreflightStatus.INVALID_SCHEMA,
                    node.path("encoding").asText("UTF-8"),
                    node.path("delimiter").asText(","),
                    headers,
                    Math.max(0, node.path("totalRows").asInt(0)),
                    Math.max(0, node.path("previewRowLimit").asInt(0)),
                    List.of(),
                    InputSchemaSnapshot.v2(),
                    List.of(new PreflightError(
                        "LEGACY_PUSH_RUN_UNSUPPORTED",
                        "",
                        "Запуск использует устаревшую входную схему"
                    ))
                );
            }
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

    private ProfileScorePolicy scorePolicy(
        Object value,
        String profileSchemaVersion
    ) {
        if (!isSupportedProfileSchemaVersion(profileSchemaVersion)) {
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
            ScoreFormulaSnapshot scoreFormula = thresholds.hasNonNull(
                "scoreFormula"
            )
                ? objectMapper.treeToValue(
                thresholds.get("scoreFormula"),
                ScoreFormulaSnapshot.class
            )
                : null;
            ScoreDecisionPolicySnapshot decisionPolicy =
                thresholds.hasNonNull("decisionPolicy")
                    ? objectMapper.treeToValue(
                        thresholds.get("decisionPolicy"),
                        ScoreDecisionPolicySnapshot.class
                    )
                    : null;
            return new ProfileScorePolicy(
                weights,
                thresholds.path("rowThreshold").intValue(),
                thresholds.path("batchThreshold").intValue(),
                thresholds.path("reaction").textValue(),
                scoreFormula,
                decisionPolicy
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

    private static boolean isSupportedProfileSchemaVersion(String version) {
        return PushProfileCatalogContracts.PROFILE_SCHEMA_VERSION.equals(
            version
        ) || LEGACY_PROFILE_SCHEMA_VERSION.equals(version);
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

    private record DraftSourceReplacementLockedRun(
        Run run,
        String sourceState,
        Instant draftExpiresAt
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
