package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushProfileCalibrationPort;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.PushQualityFailure.FailureKind;
import com.svedentsov.qa.pushquality.domain.PushProfileCalibrationContracts
        .CalibrationAggregate;
import com.svedentsov.qa.pushquality.domain.PushProfileCalibrationContracts
        .CalibrationJobView;
import com.svedentsov.qa.pushquality.domain.PushProfileCalibrationContracts
        .CheckKind;
import com.svedentsov.qa.pushquality.domain.PushProfileCalibrationContracts
        .ExposureState;
import com.svedentsov.qa.pushquality.domain.PushProfileCalibrationContracts
        .JobStatus;
import com.svedentsov.qa.pushquality.domain.PushProfileCalibrationContracts
        .PromptBinding;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptProtection;
import com.svedentsov.qa.pushquality.domain.PushProfilePromptContracts
        .PromptSource;
import com.svedentsov.qa.pushquality.domain.PushSemanticRubricContracts
        .SemanticTaskType;
import com.svedentsov.qa.pushquality.application.PushWorkerLeaseMetricsPort
        .QueueSnapshot;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain
        .PushProfileCalibrationContracts.CONTRACT_VERSION;

/** PostgreSQL implementation of the fenced profile calibration queue. */
@Repository
public class PostgresPushProfileCalibrationRepository
        implements PushProfileCalibrationPort {

    private static final String JOB_COLUMNS = """
            job.id, job.project_id, job.draft_id, job.draft_revision,
            job.profile_family_id, job.task_type, job.check_kind, job.status,
            job.prompt_source, job.prompt_version_id, job.prompt_version,
            job.built_in_version, job.prompt_digest, job.protection_json,
            job.model_runtime_fingerprint, job.task_fingerprint,
            job.calibration_fingerprint, job.corpus_version,
            job.corpus_manifest_digest, job.oracle_version, job.locale,
            job.exposure_state, job.completed_count, job.total_count,
            job.aggregate_json, job.failure_code, job.requested_by,
            job.requested_at, job.started_at, job.completed_at,
            job.report_expires_at
            """;

    private final DatabaseClient database;
    private final ObjectMapper objectMapper;
    private final TransactionalOperator transactions;

    public PostgresPushProfileCalibrationRepository(
            DatabaseClient database,
            ObjectMapper objectMapper,
            ReactiveTransactionManager transactionManager
    ) {
        this.database = Objects.requireNonNull(database, "database");
        this.objectMapper = Objects.requireNonNull(
                objectMapper,
                "objectMapper"
        );
        this.transactions = TransactionalOperator.create(
                Objects.requireNonNull(
                        transactionManager,
                        "transactionManager"
                )
        );
    }

    @Override
    public Mono<CalibrationJobView> start(StartCalibrationCommand command) {
        Mono<CalibrationJobView> operation = findByIdempotency(command)
                .flatMap(existing -> sameRequest(existing, command))
                .switchIfEmpty(Mono.defer(() -> lockDraft(command)
                        .flatMap(ignored -> command.kind()
                                == CheckKind.ACCEPTANCE
                                ? nextCorpus(command)
                                .flatMap(corpus -> insertAndReserve(
                                        command,
                                        corpus
                                ))
                                .switchIfEmpty(Mono.defer(() ->
                                        findByIdempotency(command)
                                                .flatMap(existing ->
                                                        sameRequest(
                                                                existing,
                                                                command
                                                        ))))
                                : insertDevelopment(command))));
        return transactions.transactional(operation);
    }

    @Override
    public Mono<CalibrationJobView> find(
            UUID projectId,
            UUID draftId,
            UUID jobId
    ) {
        return database.sql("""
                        SELECT %s
                          FROM push_semantic_calibration_jobs job
                         WHERE job.project_id = :projectId
                           AND job.draft_id = :draftId
                           AND job.id = :jobId
                        """.formatted(JOB_COLUMNS))
                .bind("projectId", projectId)
                .bind("draftId", draftId)
                .bind("jobId", jobId)
                .map((row, metadata) -> job(row))
                .one();
    }

    @Override
    public Flux<CalibrationJobView> list(
            UUID projectId,
            UUID draftId,
            SemanticTaskType taskType
    ) {
        return database.sql("""
                        SELECT %s
                          FROM push_semantic_calibration_jobs job
                         WHERE job.project_id = :projectId
                           AND job.draft_id = :draftId
                           AND job.task_type = :taskType
                         ORDER BY job.requested_at DESC, job.id DESC
                         LIMIT 20
                        """.formatted(JOB_COLUMNS))
                .bind("projectId", projectId)
                .bind("draftId", draftId)
                .bind("taskType", taskType.name())
                .map((row, metadata) -> job(row))
                .all();
    }

    @Override
    public Mono<CalibrationJobView> findCurrentPassed(
            UUID projectId,
            SemanticTaskType taskType,
            String taskFingerprint,
            Instant now
    ) {
        return database.sql("""
                        SELECT %s
                          FROM push_semantic_calibration_jobs job
                         WHERE job.project_id = :projectId
                           AND job.task_type = :taskType
                           AND job.task_fingerprint = :taskFingerprint
                           AND job.status = 'PASSED'
                           AND (
                               job.check_kind = 'DEVELOPMENT'
                               OR job.report_expires_at > :now
                           )
                         ORDER BY
                               CASE WHEN job.check_kind = 'ACCEPTANCE'
                                   THEN 0 ELSE 1 END,
                               job.completed_at DESC,
                               job.id DESC
                         LIMIT 1
                        """.formatted(JOB_COLUMNS))
                .bind("projectId", projectId)
                .bind("taskType", taskType.name())
                .bind("taskFingerprint", taskFingerprint)
                .bind("now", timestamp(now))
                .map((row, metadata) -> job(row))
                .one();
    }

    @Override
    public Mono<ClaimedCalibrationJob> claim(
            String workerId,
            Duration leaseDuration
    ) {
        UUID leaseToken = UUID.randomUUID();
        long leaseSeconds = Math.max(1, leaseDuration.toSeconds());
        return database.sql("""
                        WITH candidate AS MATERIALIZED (
                            SELECT queued.id
                              FROM push_semantic_calibration_jobs queued
                             WHERE queued.status = 'QUEUED'
                                OR (
                                    queued.status = 'RUNNING'
                                    AND queued.lease_expires_at < clock_timestamp()
                                )
                             ORDER BY queued.requested_at, queued.id
                             FOR UPDATE SKIP LOCKED
                             LIMIT 1
                        )
                        UPDATE push_semantic_calibration_jobs job
                           SET status = 'RUNNING',
                               started_at = COALESCE(
                                   job.started_at,
                                   clock_timestamp()
                               ),
                               attempt_count = job.attempt_count + 1,
                               lease_owner = :workerId,
                               lease_token = :leaseToken,
                               lease_expires_at = clock_timestamp()
                                   + make_interval(secs => :leaseSeconds)
                          FROM candidate
                         WHERE job.id = candidate.id
                        RETURNING %s,
                                  job.lease_owner,
                                  job.lease_token,
                                  job.lease_expires_at
                        """.formatted(JOB_COLUMNS))
                .bind("workerId", workerId)
                .bind("leaseToken", leaseToken)
                .bind("leaseSeconds", leaseSeconds)
                .map((row, metadata) -> new ClaimedCalibrationJob(
                        job(row),
                        requiredText(row, "lease_owner"),
                        requiredUuid(row, "lease_token"),
                        requiredInstant(row, "lease_expires_at")
                ))
                .one();
    }

    @Override
    public Mono<Void> markExposed(
            ClaimedCalibrationJob claimed,
            Instant exposedAt
    ) {
        if (claimed.job().kind() != CheckKind.ACCEPTANCE) {
            return Mono.empty();
        }
        Mono<Void> operation = fencedExposureUpdate(claimed, exposedAt)
                .flatMap(updated -> updated == 1
                        ? exposeCorpus(claimed, exposedAt)
                        .then(insertExposureEvent(claimed, exposedAt))
                        : requireExposedFence(claimed))
                .then();
        return transactions.transactional(operation);
    }

    @Override
    public Mono<Void> progress(
            ClaimedCalibrationJob claimed,
            int completed,
            int total,
            Instant observedAt
    ) {
        return database.sql("""
                        UPDATE push_semantic_calibration_jobs
                           SET completed_count = GREATEST(
                                   completed_count,
                                   :completed
                               )
                         WHERE id = :jobId
                           AND project_id = :projectId
                           AND status = 'RUNNING'
                           AND lease_owner = :workerId
                           AND lease_token = :leaseToken
                           AND lease_expires_at >= clock_timestamp()
                           AND total_count = :total
                           AND :completed BETWEEN 0 AND total_count
                        """)
                .bind("completed", completed)
                .bind("jobId", claimed.job().id())
                .bind("projectId", claimed.job().projectId())
                .bind("workerId", claimed.workerId())
                .bind("leaseToken", claimed.leaseToken())
                .bind("total", total)
                .fetch()
                .rowsUpdated()
                .filter(updated -> updated == 1)
                .switchIfEmpty(fenceLost())
                .then();
    }

    @Override
    public Mono<Boolean> renew(
            ClaimedCalibrationJob claimed,
            Duration leaseDuration
    ) {
        long leaseSeconds = Math.max(1, leaseDuration.toSeconds());
        return database.sql("""
                        UPDATE push_semantic_calibration_jobs
                           SET lease_expires_at = clock_timestamp()
                                   + make_interval(secs => :leaseSeconds)
                         WHERE id = :jobId
                           AND project_id = :projectId
                           AND status = 'RUNNING'
                           AND lease_owner = :workerId
                           AND lease_token = :leaseToken
                           AND lease_expires_at >= clock_timestamp()
                        """)
                .bind("leaseSeconds", leaseSeconds)
                .bind("jobId", claimed.job().id())
                .bind("projectId", claimed.job().projectId())
                .bind("workerId", claimed.workerId())
                .bind("leaseToken", claimed.leaseToken())
                .fetch()
                .rowsUpdated()
                .map(updated -> updated == 1);
    }

    @Override
    public Mono<QueueSnapshot> queueSnapshot(Instant observedAt) {
        return database.sql("""
                        SELECT count(*) AS depth,
                               COALESCE(
                                   extract(epoch FROM (
                                       clock_timestamp()
                                       - min(requested_at)
                                   )) * 1000,
                                   0
                               ) AS oldest_millis
                          FROM push_semantic_calibration_jobs
                         WHERE status = 'QUEUED'
                            OR (
                                status = 'RUNNING'
                                AND lease_expires_at < clock_timestamp()
                            )
                        """)
                .map((row, metadata) -> new QueueSnapshot(
                        requiredLong(row, "depth"),
                        Duration.ofMillis(Math.max(
                                0,
                                requiredLong(row, "oldest_millis")
                        )),
                        observedAt
                ))
                .one();
    }

    @Override
    public Mono<CalibrationJobView> complete(
            CompleteCalibrationCommand command
    ) {
        ClaimedCalibrationJob claimed = command.claimed();
        DatabaseClient.GenericExecuteSpec statement = database.sql("""
                        UPDATE push_semantic_calibration_jobs
                           SET status = :status,
                               completed_count = CASE
                                   WHEN :status = 'PASSED' THEN total_count
                                   ELSE completed_count
                               END,
                               aggregate_json = :aggregate,
                               failure_code = :failureCode,
                               completed_at = :completedAt,
                               report_expires_at = :reportExpiresAt,
                               lease_owner = NULL,
                               lease_token = NULL,
                               lease_expires_at = NULL
                         WHERE id = :jobId
                           AND project_id = :projectId
                           AND status = 'RUNNING'
                           AND lease_owner = :workerId
                           AND lease_token = :leaseToken
                           AND lease_expires_at >= clock_timestamp()
                        """)
                .bind("status", command.status().name())
                .bind("completedAt", timestamp(command.completedAt()))
                .bind("jobId", claimed.job().id())
                .bind("projectId", claimed.job().projectId())
                .bind("workerId", claimed.workerId())
                .bind("leaseToken", claimed.leaseToken());
        statement = bindNullable(
                statement,
                "aggregate",
                command.aggregate() == null ? null : json(command.aggregate()),
                Json.class
        );
        statement = bindNullable(
                statement,
                "failureCode",
                command.failureCode(),
                String.class
        );
        statement = bindNullable(
                statement,
                "reportExpiresAt",
                command.reportExpiresAt() == null
                        ? null
                        : timestamp(command.reportExpiresAt()),
                OffsetDateTime.class
        );
        Mono<CalibrationJobView> operation = statement.fetch()
                .rowsUpdated()
                .filter(updated -> updated == 1)
                .switchIfEmpty(fenceLost())
                .then(insertCompletionEvent(command))
                .then(find(
                        claimed.job().projectId(),
                        claimed.job().draftId(),
                        claimed.job().id()
                ));
        return transactions.transactional(operation);
    }

    private Mono<CalibrationJobView> insertDevelopment(
            StartCalibrationCommand command
    ) {
        return insertJob(command, null)
                .flatMap(inserted -> inserted == 1
                        ? insertStartEvent(command)
                        .then(find(
                                command.projectId(),
                                command.draftId(),
                                command.jobId()
                        ))
                        : findByIdempotency(command)
                        .flatMap(existing -> sameRequest(existing, command)));
    }

    private Mono<CalibrationJobView> insertAndReserve(
            StartCalibrationCommand command,
            CorpusRow corpus
    ) {
        return insertJob(command, corpus.id())
                .flatMap(inserted -> {
                    if (inserted != 1) {
                        return findByIdempotency(command)
                                .flatMap(existing -> sameRequest(
                                        existing,
                                        command
                                ));
                    }
                    return reserveCorpus(command, corpus)
                            .filter(updated -> updated == 1)
                            .switchIfEmpty(Mono.error(
                                    new IllegalStateException(
                                            "Acceptance corpus claim was lost"
                                    )
                            ))
                            .then(insertStartEvent(command))
                            .then(find(
                                    command.projectId(),
                                    command.draftId(),
                                    command.jobId()
                            ));
                });
    }

    private Mono<Long> insertJob(
            StartCalibrationCommand command,
            UUID corpusId
    ) {
        DatabaseClient.GenericExecuteSpec statement = database.sql("""
                        INSERT INTO push_semantic_calibration_jobs (
                            id, project_id, draft_id, draft_revision,
                            profile_family_id, task_type, check_kind, status,
                            prompt_source, prompt_version_id, prompt_version,
                            built_in_version, prompt_digest, protection_json,
                            model_runtime_fingerprint, task_fingerprint,
                            calibration_fingerprint, corpus_id,
                            corpus_version, corpus_manifest_digest,
                            oracle_version, locale, exposure_state,
                            completed_count, total_count,
                            idempotency_key_hash, request_fingerprint,
                            requested_by, requested_at
                        ) VALUES (
                            :id, :projectId, :draftId, :draftRevision,
                            :profileFamilyId, :taskType, :checkKind, 'QUEUED',
                            :promptSource, :promptVersionId, :promptVersion,
                            :builtInVersion, :promptDigest, :protection,
                            :modelRuntimeFingerprint, :taskFingerprint,
                            :calibrationFingerprint, :corpusId,
                            :corpusVersion, :corpusManifestDigest,
                            :oracleVersion, :locale, :exposureState,
                            0, :total,
                            :idempotencyKeyHash, :requestFingerprint,
                            :actorId, :requestedAt
                        )
                        ON CONFLICT (project_id, idempotency_key_hash)
                        DO NOTHING
                        """)
                .bind("id", command.jobId())
                .bind("projectId", command.projectId())
                .bind("draftId", command.draftId())
                .bind("draftRevision", command.draftRevision())
                .bind("profileFamilyId", command.profileFamilyId())
                .bind("taskType", command.prompt().taskType().name())
                .bind("checkKind", command.kind().name())
                .bind("promptSource", command.prompt().source().name())
                .bind("promptDigest", command.prompt().promptDigest())
                .bind("protection", json(command.prompt().protection()))
                .bind(
                        "modelRuntimeFingerprint",
                        command.modelRuntimeFingerprint()
                )
                .bind("taskFingerprint", command.taskFingerprint())
                .bind(
                        "calibrationFingerprint",
                        command.calibrationFingerprint()
                )
                .bind("corpusVersion", command.corpusVersion())
                .bind(
                        "corpusManifestDigest",
                        command.corpusManifestDigest()
                )
                .bind("oracleVersion", command.oracleVersion())
                .bind("locale", command.locale())
                .bind(
                        "exposureState",
                        command.kind() == CheckKind.DEVELOPMENT
                                ? ExposureState.NOT_APPLICABLE.name()
                                : ExposureState.RESERVED.name()
                )
                .bind("total", command.total())
                .bind("idempotencyKeyHash", command.idempotencyKeyHash())
                .bind("requestFingerprint", command.requestFingerprint())
                .bind("actorId", command.actorId())
                .bind("requestedAt", timestamp(command.requestedAt()));
        statement = bindNullable(
                statement,
                "promptVersionId",
                command.prompt().promptVersionId(),
                UUID.class
        );
        statement = bindNullable(
                statement,
                "promptVersion",
                command.prompt().promptVersion(),
                Integer.class
        );
        statement = bindNullable(
                statement,
                "builtInVersion",
                command.prompt().builtInVersion(),
                String.class
        );
        statement = bindNullable(statement, "corpusId", corpusId, UUID.class);
        return statement.fetch().rowsUpdated();
    }

    private Mono<DraftRow> lockDraft(StartCalibrationCommand command) {
        return database.sql("""
                        SELECT profile_family_id, revision
                          FROM push_evaluation_profile_drafts
                         WHERE project_id = :projectId
                           AND id = :draftId
                           AND status = 'DRAFT'
                           AND revision = :draftRevision
                         FOR UPDATE
                        """)
                .bind("projectId", command.projectId())
                .bind("draftId", command.draftId())
                .bind("draftRevision", command.draftRevision())
                .map((row, metadata) -> new DraftRow(
                        requiredUuid(row, "profile_family_id"),
                        requiredLong(row, "revision")
                ))
                .one()
                .filter(row -> row.profileFamilyId().equals(
                        command.profileFamilyId()
                ));
    }

    private Mono<CorpusRow> nextCorpus(StartCalibrationCommand command) {
        return database.sql("""
                        SELECT id, corpus_version, manifest_digest,
                               oracle_version, locale
                          FROM push_semantic_acceptance_corpora
                         WHERE task_type = :taskType
                           AND pool_status = 'AVAILABLE'
                           AND corpus_version = :corpusVersion
                           AND manifest_digest = :manifestDigest
                         ORDER BY id
                         FOR UPDATE SKIP LOCKED
                         LIMIT 1
                        """)
                .bind("taskType", command.prompt().taskType().name())
                .bind("corpusVersion", command.corpusVersion())
                .bind("manifestDigest", command.corpusManifestDigest())
                .map((row, metadata) -> new CorpusRow(
                        requiredUuid(row, "id"),
                        requiredText(row, "corpus_version"),
                        requiredText(row, "manifest_digest"),
                        requiredText(row, "oracle_version"),
                        requiredText(row, "locale")
                ))
                .one();
    }

    private Mono<Long> reserveCorpus(
            StartCalibrationCommand command,
            CorpusRow corpus
    ) {
        return database.sql("""
                        UPDATE push_semantic_acceptance_corpora
                           SET pool_status = 'RESERVED',
                               reserved_by_job_id = :jobId,
                               reserved_task_fingerprint = :taskFingerprint,
                               reserved_at = :reservedAt
                         WHERE id = :corpusId
                           AND pool_status = 'AVAILABLE'
                        """)
                .bind("jobId", command.jobId())
                .bind("taskFingerprint", command.taskFingerprint())
                .bind("reservedAt", timestamp(command.requestedAt()))
                .bind("corpusId", corpus.id())
                .fetch()
                .rowsUpdated();
    }

    private Mono<Long> fencedExposureUpdate(
            ClaimedCalibrationJob claimed,
            Instant exposedAt
    ) {
        return database.sql("""
                        UPDATE push_semantic_calibration_jobs
                           SET exposure_state = 'EXPOSED'
                         WHERE id = :jobId
                           AND project_id = :projectId
                           AND status = 'RUNNING'
                           AND check_kind = 'ACCEPTANCE'
                           AND exposure_state = 'RESERVED'
                           AND lease_owner = :workerId
                           AND lease_token = :leaseToken
                           AND lease_expires_at >= clock_timestamp()
                        """)
                .bind("jobId", claimed.job().id())
                .bind("projectId", claimed.job().projectId())
                .bind("workerId", claimed.workerId())
                .bind("leaseToken", claimed.leaseToken())
                .fetch()
                .rowsUpdated();
    }

    private Mono<Void> exposeCorpus(
            ClaimedCalibrationJob claimed,
            Instant exposedAt
    ) {
        return database.sql("""
                        UPDATE push_semantic_acceptance_corpora
                           SET pool_status = 'EXPOSED',
                               exposed_at = :exposedAt
                         WHERE reserved_by_job_id = :jobId
                           AND pool_status = 'RESERVED'
                           AND reserved_task_fingerprint = :taskFingerprint
                        """)
                .bind("exposedAt", timestamp(exposedAt))
                .bind("jobId", claimed.job().id())
                .bind("taskFingerprint", claimed.job().taskFingerprint())
                .fetch()
                .rowsUpdated()
                .filter(updated -> updated == 1)
                .switchIfEmpty(Mono.error(new IllegalStateException(
                        "Acceptance corpus exposure was fenced"
                )))
                .then();
    }

    private Mono<Void> requireExposedFence(ClaimedCalibrationJob claimed) {
        return database.sql("""
                        SELECT count(*) AS value
                          FROM push_semantic_calibration_jobs job
                          JOIN push_semantic_acceptance_corpora corpus
                            ON corpus.reserved_by_job_id = job.id
                         WHERE job.id = :jobId
                           AND job.project_id = :projectId
                           AND job.status = 'RUNNING'
                           AND job.exposure_state = 'EXPOSED'
                           AND job.lease_owner = :workerId
                           AND job.lease_token = :leaseToken
                           AND job.lease_expires_at >= clock_timestamp()
                           AND corpus.pool_status = 'EXPOSED'
                        """)
                .bind("jobId", claimed.job().id())
                .bind("projectId", claimed.job().projectId())
                .bind("workerId", claimed.workerId())
                .bind("leaseToken", claimed.leaseToken())
                .map((row, metadata) -> requiredLong(row, "value"))
                .one()
                .filter(count -> count == 1)
                .switchIfEmpty(fenceLost())
                .then();
    }

    private Mono<Void> insertStartEvent(StartCalibrationCommand command) {
        String event = command.kind() == CheckKind.DEVELOPMENT
                ? "DEVELOPMENT_CHECK_STARTED"
                : "CALIBRATION_STARTED";
        return event(
                command.projectId(),
                command.profileFamilyId(),
                command.draftId(),
                event,
                command.kind().name() + "_REQUESTED",
                command.actorId(),
                command.prompt().promptDigest(),
                command.requestFingerprint(),
                Map.of(
                        "jobId", command.jobId(),
                        "taskType", command.prompt().taskType().name(),
                        "taskFingerprint", command.taskFingerprint(),
                        "corpusManifestDigest",
                        command.corpusManifestDigest(),
                        "exposureState",
                        command.kind() == CheckKind.ACCEPTANCE
                                ? "RESERVED"
                                : "NOT_APPLICABLE"
                ),
                command.requestedAt()
        );
    }

    private Mono<Void> insertExposureEvent(
            ClaimedCalibrationJob claimed,
            Instant exposedAt
    ) {
        CalibrationJobView job = claimed.job();
        return event(
                job.projectId(),
                job.profileFamilyId(),
                job.draftId(),
                "CALIBRATION_CORPUS_EXPOSED",
                "FIRST_PROVIDER_CALL_BOUNDARY",
                job.requestedBy(),
                job.prompt().promptDigest(),
                null,
                Map.of(
                        "jobId", job.id(),
                        "taskType", job.prompt().taskType().name(),
                        "taskFingerprint", job.taskFingerprint(),
                        "corpusManifestDigest", job.corpusManifestDigest(),
                        "exposureState", "EXPOSED"
                ),
                exposedAt
        );
    }

    private Mono<Void> insertCompletionEvent(
            CompleteCalibrationCommand command
    ) {
        CalibrationJobView job = command.claimed().job();
        String event = job.kind() == CheckKind.DEVELOPMENT
                ? "DEVELOPMENT_CHECK_COMPLETED"
                : "CALIBRATION_COMPLETED";
        return event(
                job.projectId(),
                job.profileFamilyId(),
                job.draftId(),
                event,
                command.status().name(),
                job.requestedBy(),
                job.prompt().promptDigest(),
                null,
                Map.of(
                        "jobId", job.id(),
                        "taskType", job.prompt().taskType().name(),
                        "taskFingerprint", job.taskFingerprint(),
                        "corpusManifestDigest", job.corpusManifestDigest(),
                        "exposureState", job.kind() == CheckKind.ACCEPTANCE
                                ? "EXPOSED"
                                : "NOT_APPLICABLE",
                        "result", command.status().name()
                ),
                command.completedAt()
        );
    }

    private Mono<Void> event(
            UUID projectId,
            UUID familyId,
            UUID draftId,
            String eventType,
            String reasonCode,
            String actorId,
            String promptDigest,
            String requestFingerprint,
            Map<String, Object> metadata,
            Instant occurredAt
    ) {
        DatabaseClient.GenericExecuteSpec statement = database.sql("""
                        INSERT INTO push_evaluation_profile_events (
                            id, project_id, profile_family_id, draft_id,
                            profile_id, event_type, reason_code, actor_id,
                            old_config_fingerprint, new_config_fingerprint,
                            old_prompt_digest, new_prompt_digest,
                            request_fingerprint, metadata_json, occurred_at
                        ) VALUES (
                            :id, :projectId, :familyId, :draftId,
                            NULL, :eventType, :reasonCode, :actorId,
                            NULL, NULL, NULL, :promptDigest,
                            :requestFingerprint, :metadata, :occurredAt
                        )
                        """)
                .bind("id", UUID.randomUUID())
                .bind("projectId", projectId)
                .bind("familyId", familyId)
                .bind("draftId", draftId)
                .bind("eventType", eventType)
                .bind("reasonCode", reasonCode)
                .bind("actorId", actorId)
                .bind("promptDigest", promptDigest)
                .bind("metadata", json(metadata))
                .bind("occurredAt", timestamp(occurredAt));
        statement = bindNullable(
                statement,
                "requestFingerprint",
                requestFingerprint,
                String.class
        );
        return statement.fetch().rowsUpdated().then();
    }

    private Mono<CalibrationJobView> findByIdempotency(
            StartCalibrationCommand command
    ) {
        return database.sql("""
                        SELECT %s
                          FROM push_semantic_calibration_jobs job
                         WHERE job.project_id = :projectId
                           AND job.idempotency_key_hash = :keyHash
                        """.formatted(JOB_COLUMNS))
                .bind("projectId", command.projectId())
                .bind("keyHash", command.idempotencyKeyHash())
                .map((row, metadata) -> job(row))
                .one();
    }

    private Mono<CalibrationJobView> sameRequest(
            CalibrationJobView existing,
            StartCalibrationCommand command
    ) {
        return database.sql("""
                        SELECT request_fingerprint
                          FROM push_semantic_calibration_jobs
                         WHERE project_id = :projectId
                           AND id = :jobId
                        """)
                .bind("projectId", existing.projectId())
                .bind("jobId", existing.id())
                .map((row, metadata) -> requiredText(
                        row,
                        "request_fingerprint"
                ))
                .one()
                .flatMap(fingerprint -> fingerprint.equals(
                        command.requestFingerprint()
                )
                        ? Mono.just(existing)
                        : Mono.error(new PushQualityFailure(
                        FailureKind.CONFLICT,
                        "CALIBRATION_IDEMPOTENCY_CONFLICT"
                )));
    }

    private Mono<Long> fenceLost() {
        return Mono.error(new IllegalStateException(
                "Profile calibration job fence was lost"
        ));
    }

    private CalibrationJobView job(Row row) {
        PromptSource source = requiredEnum(
                row,
                "prompt_source",
                PromptSource.class
        );
        PromptBinding prompt = new PromptBinding(
                requiredEnum(row, "task_type", SemanticTaskType.class),
                source,
                row.get("prompt_version_id", UUID.class),
                row.get("prompt_version", Integer.class),
                row.get("built_in_version", String.class),
                requiredText(row, "prompt_digest"),
                readJson(row.get("protection_json"), PromptProtection.class)
        );
        Object aggregateValue = row.get("aggregate_json");
        CalibrationAggregate aggregate = aggregateValue == null
                ? null
                : readJson(aggregateValue, CalibrationAggregate.class);
        return new CalibrationJobView(
                CONTRACT_VERSION,
                requiredUuid(row, "id"),
                requiredUuid(row, "project_id"),
                requiredUuid(row, "draft_id"),
                requiredLong(row, "draft_revision"),
                requiredUuid(row, "profile_family_id"),
                requiredEnum(row, "check_kind", CheckKind.class),
                requiredEnum(row, "status", JobStatus.class),
                prompt,
                requiredText(row, "model_runtime_fingerprint"),
                requiredText(row, "task_fingerprint"),
                requiredText(row, "calibration_fingerprint"),
                requiredText(row, "corpus_version"),
                requiredText(row, "corpus_manifest_digest"),
                requiredText(row, "oracle_version"),
                requiredText(row, "locale"),
                requiredEnum(row, "exposure_state", ExposureState.class),
                requiredInt(row, "completed_count"),
                requiredInt(row, "total_count"),
                aggregate,
                row.get("failure_code", String.class),
                requiredText(row, "requested_by"),
                requiredInstant(row, "requested_at"),
                nullableInstant(row, "started_at"),
                nullableInstant(row, "completed_at"),
                nullableInstant(row, "report_expires_at")
        );
    }

    private Json json(Object value) {
        try {
            return Json.of(objectMapper.writeValueAsString(value));
        } catch (Exception error) {
            throw new IllegalStateException(
                    "Could not serialize profile calibration metadata",
                    error
            );
        }
    }

    private <T> T readJson(Object value, Class<T> type) {
        try {
            String text = value instanceof Json postgres
                    ? postgres.asString()
                    : String.valueOf(value);
            return objectMapper.readValue(text, type);
        } catch (Exception error) {
            throw new IllegalStateException(
                    "Stored profile calibration metadata is invalid",
                    error
            );
        }
    }

    private static DatabaseClient.GenericExecuteSpec bindNullable(
            DatabaseClient.GenericExecuteSpec statement,
            String name,
            Object value,
            Class<?> type
    ) {
        return value == null
                ? statement.bindNull(name, type)
                : statement.bind(name, value);
    }

    private static UUID requiredUuid(Row row, String column) {
        UUID value = row.get(column, UUID.class);
        if (value == null) {
            throw new IllegalStateException(column + " is required");
        }
        return value;
    }

    private static String requiredText(Row row, String column) {
        String value = row.get(column, String.class);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(column + " is required");
        }
        return value;
    }

    private static long requiredLong(Row row, String column) {
        Object value = row.get(column);
        if (!(value instanceof Number number)) {
            throw new IllegalStateException(column + " is required");
        }
        return number.longValue();
    }

    private static int requiredInt(Row row, String column) {
        Object value = row.get(column);
        if (!(value instanceof Number number)) {
            throw new IllegalStateException(column + " is required");
        }
        return number.intValue();
    }

    private static Instant requiredInstant(Row row, String column) {
        Instant value = nullableInstant(row, column);
        if (value == null) {
            throw new IllegalStateException(column + " is required");
        }
        return value;
    }

    private static Instant nullableInstant(Row row, String column) {
        Object value = row.get(column);
        if (value == null) {
            return null;
        }
        if (value instanceof OffsetDateTime offset) {
            return offset.toInstant();
        }
        if (value instanceof Instant instant) {
            return instant;
        }
        throw new IllegalStateException(column + " is invalid");
    }

    private static <E extends Enum<E>> E requiredEnum(
            Row row,
            String column,
            Class<E> type
    ) {
        return Enum.valueOf(type, requiredText(row, column));
    }

    private static OffsetDateTime timestamp(Instant value) {
        return value.atOffset(ZoneOffset.UTC);
    }

    private record DraftRow(UUID profileFamilyId, long revision) {
    }

    private record CorpusRow(
            UUID id,
            String version,
            String manifestDigest,
            String oracleVersion,
            String locale
    ) {
    }
}
