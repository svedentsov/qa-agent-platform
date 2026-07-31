package com.svedentsov.qa.pushquality.infrastructure;

import com.svedentsov.qa.pushquality.application.PushCorrectedRunPort;
import com.svedentsov.qa.pushquality.domain.PushCorrectedRunContracts
        .AdmissionCommand;
import com.svedentsov.qa.pushquality.domain.PushCorrectedRunContracts
        .CorrectionSource;
import com.svedentsov.qa.pushquality.domain.PushCorrectedRunContracts.CreatedRun;
import com.svedentsov.qa.pushquality.domain.PushCorrectedRunContracts
        .ReplayQuery;
import com.svedentsov.qa.pushquality.domain.PushCorrectedRunContracts
        .SelectedCorrection;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunType;
import org.springframework.http.HttpStatus;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static com.svedentsov.qa.pushquality.domain.PushCorrectedRunContracts
        .MINIMUM_RETENTION_BUDGET;

/**
 * PostgreSQL implementation of the all-or-nothing corrected-run admission
 * boundary.
 */
@Repository
public class PostgresPushCorrectedRunRepository
        implements PushCorrectedRunPort {

    private static final Duration APPROVAL_TTL = Duration.ofDays(7);

    private final DatabaseClient databaseClient;
    private final TransactionalOperator transactions;

    public PostgresPushCorrectedRunRepository(
            DatabaseClient databaseClient,
            ReactiveTransactionManager transactionManager
    ) {
        this.databaseClient = Objects.requireNonNull(
                databaseClient,
                "databaseClient"
        );
        this.transactions = TransactionalOperator.create(
                Objects.requireNonNull(
                        transactionManager,
                        "transactionManager"
                )
        );
    }

    @Override
    public Mono<CreatedRun> findReplay(ReplayQuery query) {
        return findExisting(query)
                .flatMap(existing -> exactReplay(existing, query));
    }

    @Override
    public Mono<CreatedRun> admit(AdmissionCommand command) {
        return Mono.defer(() -> transactions.transactional(
                lockFamily(command.parentRunId())
                        .switchIfEmpty(Mono.error(notFound()))
                        .flatMap(family -> findExisting(
                                        command.replayQuery()
                                )
                                .flatMap(existing -> exactReplay(
                                        existing,
                                        command.replayQuery()
                                ))
                                .switchIfEmpty(Mono.defer(() ->
                                        databaseNow().flatMap(now -> {
                                            validateFamily(
                                                    family,
                                                    command,
                                                    now
                                            );
                                            return lockSelection(command)
                                                    .switchIfEmpty(Mono.error(
                                                            unprocessable(
                                                                    "EDITED_COMPLETED_REVISION_REQUIRED"
                                                            )
                                                    ))
                                                    .flatMap(selection -> {
                                                        validateSelection(
                                                                selection,
                                                                family,
                                                                command,
                                                                now
                                                        );
                                                        return insertAdmission(
                                                                family,
                                                                selection,
                                                                command,
                                                                now
                                                        );
                                                    });
                                        })
                                )))
        ));
    }

    @Override
    public Mono<CorrectionSource> findCorrectionSource(
            UUID projectId,
            UUID parentRunId,
            UUID sourceRowId,
            UUID rowEvaluationId
    ) {
        return databaseClient.sql("""
                        SELECT content.id AS content_revision_id,
                               content.content_hash,
                               content.encrypted_artifact_locator,
                               CASE
                                   WHEN parent.source_expires_at IS NOT NULL
                                    AND root.source_expires_at IS NOT NULL
                                    AND content.retention_deadline IS NOT NULL
                                   THEN LEAST(
                                       parent.source_expires_at,
                                       root.source_expires_at,
                                       content.retention_deadline
                                   )
                                   ELSE transaction_timestamp()
                               END AS effective_retention_deadline,
                               (
                                   parent.source_state = 'AVAILABLE'
                                   AND root.source_state = 'AVAILABLE'
                                   AND source_row.source_state = 'AVAILABLE'
                                   AND source_row.content_visibility =
                                       'AVAILABLE'
                                   AND content.content_visibility =
                                       'AVAILABLE'
                                   AND parent.source_artifact_uri IS NOT NULL
                                   AND btrim(parent.source_artifact_uri) <> ''
                                   AND root.source_artifact_uri IS NOT NULL
                                   AND btrim(root.source_artifact_uri) <> ''
                                   AND parent.source_expires_at
                                       > transaction_timestamp()
                                   AND root.source_expires_at
                                       > transaction_timestamp()
                                   AND content.retention_deadline
                                       > transaction_timestamp()
                               ) AS available
                          FROM push_evaluation_rows source_row
                          JOIN push_row_evaluations evaluation
                            ON evaluation.id = :rowEvaluationId
                           AND evaluation.project_id = :projectId
                           AND evaluation.source_run_id = :parentRunId
                           AND evaluation.source_row_id = source_row.id
                           AND evaluation.origin_row_id =
                               source_row.origin_row_id
                           AND evaluation.trigger = 'EDITED_CONTENT'
                           AND evaluation.status = 'COMPLETED'
                           AND NOT evaluation.contributes_to_batch_verdict
                          JOIN push_content_revisions content
                            ON content.id = evaluation.content_revision_id
                           AND content.project_id = :projectId
                           AND content.origin_row_id =
                               source_row.origin_row_id
                          JOIN push_evaluation_runs parent
                            ON parent.id = :parentRunId
                           AND parent.project_id = :projectId
                          JOIN push_evaluation_runs root
                            ON root.id =
                               COALESCE(parent.root_run_id, parent.id)
                           AND root.project_id = :projectId
                         WHERE source_row.id = :sourceRowId
                           AND source_row.project_id = :projectId
                           AND source_row.run_id = :parentRunId
                        """)
                .bind("projectId", projectId)
                .bind("parentRunId", parentRunId)
                .bind("sourceRowId", sourceRowId)
                .bind("rowEvaluationId", rowEvaluationId)
                .map((row, metadata) -> new CorrectionSource(
                        row.get("content_revision_id", UUID.class),
                        row.get("content_hash", String.class),
                        row.get(
                                "encrypted_artifact_locator",
                                String.class
                        ),
                        instant(row.get(
                                "effective_retention_deadline"
                        )),
                        Boolean.TRUE.equals(row.get(
                                "available",
                                Boolean.class
                        ))
                ))
                .one();
    }

    @Override
    public Mono<SelectedCorrection> findSelectedCorrection(
            UUID projectId,
            UUID childRunId
    ) {
        return databaseClient.sql("""
                        SELECT input.parent_run_id,
                               input.source_row_id,
                               input.origin_row_id,
                               input.selected_row_evaluation_id,
                               input.content_revision_id,
                               source_row.row_number,
                               source_row.user_id_hmac,
                               input.selected_content_hash
                                   AS content_hash,
                               input.child_content_artifact_locator
                                   AS encrypted_artifact_locator
                          FROM push_corrected_run_inputs input
                          JOIN push_evaluation_rows source_row
                            ON source_row.id = input.source_row_id
                           AND source_row.project_id = input.project_id
                           AND source_row.run_id = input.parent_run_id
                          JOIN push_row_evaluations evaluation
                            ON evaluation.id =
                               input.selected_row_evaluation_id
                           AND evaluation.project_id = input.project_id
                           AND evaluation.source_run_id =
                               input.parent_run_id
                           AND evaluation.source_row_id =
                               input.source_row_id
                           AND evaluation.origin_row_id =
                               input.origin_row_id
                          JOIN push_content_revisions content
                            ON content.id = input.content_revision_id
                           AND content.id =
                               evaluation.content_revision_id
                           AND content.project_id = input.project_id
                           AND content.origin_row_id =
                               input.origin_row_id
                         WHERE input.project_id = :projectId
                           AND input.child_run_id = :childRunId
                        """)
                .bind("projectId", projectId)
                .bind("childRunId", childRunId)
                .map((row, metadata) -> new SelectedCorrection(
                        row.get("parent_run_id", UUID.class),
                        row.get("source_row_id", UUID.class),
                        row.get("origin_row_id", UUID.class),
                        row.get(
                                "selected_row_evaluation_id",
                                UUID.class
                        ),
                        row.get("content_revision_id", UUID.class),
                        integer(row.get("row_number")),
                        row.get("user_id_hmac", String.class),
                        row.get("content_hash", String.class),
                        row.get(
                                "encrypted_artifact_locator",
                                String.class
                        )
                ))
                .one();
    }

    private Mono<CreatedRun> insertAdmission(
            LockedFamily family,
            LockedSelection selection,
            AdmissionCommand command,
            Instant now
    ) {
        return insertChild(family, selection, command, now)
                .flatMap(inserted -> {
                    if (inserted == 0) {
                        return findExisting(command.replayQuery())
                                .switchIfEmpty(Mono.error(
                                        idempotencyConflict()
                                ))
                                .flatMap(existing -> exactReplay(
                                        existing,
                                        command.replayQuery()
                                ));
                    }
                    return insertInput(selection, command, now)
                            .then(insertApproval(
                                    family,
                                    command,
                                    now
                            ))
                            .then(appendState(
                                    family,
                                    selection,
                                    command,
                                    now
                            ))
                            .then(enqueueJob(command, now))
                            .thenReturn(new CreatedRun(
                                    command.childRunId(),
                                    command.parentRunId(),
                                    family.root().id(),
                                    selection.originRowId(),
                                    RunType.ROW_CORRECTION,
                                    RunStatus.VALIDATING,
                                    false,
                                    now
                            ));
                });
    }

    private Mono<LockedFamily> lockFamily(UUID parentRunId) {
        return databaseClient.sql("""
                        SELECT id, project_id, status, started_at,
                               source_artifact_uri, source_sha256,
                               source_state, source_expires_at,
                               decision_version, root_run_id,
                               profile_id, profile_version,
                               config_fingerprint, input_snapshot_hash,
                               (input_snapshot_json IS NOT NULL)
                                   AS has_input_snapshot,
                               (column_mapping_json IS NOT NULL)
                                   AS has_column_mapping
                          FROM push_evaluation_runs
                         WHERE project_id = (
                               SELECT project_id
                                 FROM push_evaluation_runs
                                WHERE id = :parentRunId
                         )
                           AND id IN (
                               :parentRunId,
                               (
                                   SELECT COALESCE(root_run_id, id)
                                     FROM push_evaluation_runs
                                    WHERE id = :parentRunId
                               )
                           )
                         ORDER BY id
                         FOR UPDATE
                        """)
                .bind("parentRunId", parentRunId)
                .map((row, metadata) -> new LockedRun(
                        row.get("id", UUID.class),
                        row.get("project_id", UUID.class),
                        row.get("status", String.class),
                        nullableInstant(row.get("started_at")),
                        row.get("source_artifact_uri", String.class),
                        row.get("source_sha256", String.class),
                        row.get("source_state", String.class),
                        nullableInstant(row.get("source_expires_at")),
                        longValue(row.get("decision_version")),
                        row.get("root_run_id", UUID.class),
                        row.get("profile_id", UUID.class),
                        nullableInteger(row.get("profile_version")),
                        row.get("config_fingerprint", String.class),
                        row.get("input_snapshot_hash", String.class),
                        Boolean.TRUE.equals(row.get(
                                "has_input_snapshot",
                                Boolean.class
                        )),
                        Boolean.TRUE.equals(row.get(
                                "has_column_mapping",
                                Boolean.class
                        ))
                ))
                .all()
                .collectList()
                .flatMap(locked -> {
                    LockedRun parent = locked.stream()
                            .filter(run -> run.id().equals(parentRunId))
                            .findFirst()
                            .orElse(null);
                    if (parent == null) {
                        return Mono.empty();
                    }
                    UUID rootId = parent.rootRunId() == null
                            ? parent.id()
                            : parent.rootRunId();
                    LockedRun root = locked.stream()
                            .filter(run -> run.id().equals(rootId))
                            .findFirst()
                            .orElse(null);
                    if (root == null) {
                        return Mono.error(gone("SOURCE_EXPIRED"));
                    }
                    return Mono.just(new LockedFamily(parent, root));
                });
    }

    private Mono<LockedSelection> lockSelection(
            AdmissionCommand command
    ) {
        return databaseClient.sql("""
                        SELECT source_row.project_id AS row_project_id,
                               source_row.run_id AS row_run_id,
                               source_row.origin_row_id,
                               source_row.source_state AS row_source_state,
                               source_row.content_visibility
                                   AS row_content_visibility,
                               evaluation.project_id
                                   AS evaluation_project_id,
                               evaluation.source_run_id,
                               evaluation.source_row_id,
                               evaluation.origin_row_id
                                   AS evaluation_origin_row_id,
                               evaluation.content_revision_id,
                               evaluation.trigger,
                               evaluation.status,
                               evaluation.contributes_to_batch_verdict,
                               content.project_id AS content_project_id,
                               content.origin_row_id
                                   AS content_origin_row_id,
                               content.content_hash,
                               content.content_visibility,
                               content.retention_deadline
                          FROM push_evaluation_rows source_row,
                               push_row_evaluations evaluation,
                               push_content_revisions content
                         WHERE source_row.id = :sourceRowId
                           AND evaluation.id = :rowEvaluationId
                           AND content.id =
                               evaluation.content_revision_id
                         FOR UPDATE OF source_row, evaluation, content
                        """)
                .bind("sourceRowId", command.sourceRowId())
                .bind("rowEvaluationId", command.rowEvaluationId())
                .map((row, metadata) -> new LockedSelection(
                        row.get("row_project_id", UUID.class),
                        row.get("row_run_id", UUID.class),
                        row.get("origin_row_id", UUID.class),
                        row.get("row_source_state", String.class),
                        row.get("row_content_visibility", String.class),
                        row.get("evaluation_project_id", UUID.class),
                        row.get("source_run_id", UUID.class),
                        row.get("source_row_id", UUID.class),
                        row.get(
                                "evaluation_origin_row_id",
                                UUID.class
                        ),
                        row.get("content_revision_id", UUID.class),
                        row.get("trigger", String.class),
                        row.get("status", String.class),
                        Boolean.TRUE.equals(row.get(
                                "contributes_to_batch_verdict",
                                Boolean.class
                        )),
                        row.get("content_project_id", UUID.class),
                        row.get("content_origin_row_id", UUID.class),
                        row.get("content_hash", String.class),
                        row.get("content_visibility", String.class),
                        nullableInstant(row.get("retention_deadline"))
                ))
                .one();
    }

    private Mono<ExistingRun> findExisting(ReplayQuery query) {
        return databaseClient.sql("""
                        SELECT run.id, run.parent_run_id, run.root_run_id,
                               run.changed_origin_row_id, run.run_type,
                               run.status, run.parent_decision_version,
                               input.source_row_id,
                               input.selected_row_evaluation_id,
                                input.expected_parent_decision_version,
                                input.request_fingerprint,
                                COALESCE(input.operation_generation, 0)
                                    AS operation_generation,
                                input.created_at AS admitted_at
                          FROM push_evaluation_runs run
                          LEFT JOIN push_corrected_run_inputs input
                            ON input.child_run_id = run.id
                         WHERE run.project_id = :projectId
                           AND run.owner_id = :actorId
                           AND run.idempotency_key_hash =
                               :idempotencyKeyHash
                        """)
                .bind("projectId", query.projectId())
                .bind("actorId", query.actorId())
                .bind(
                        "idempotencyKeyHash",
                        query.idempotencyKeyHash()
                )
                .map((row, metadata) -> new ExistingRun(
                        row.get("id", UUID.class),
                        row.get("parent_run_id", UUID.class),
                        row.get("root_run_id", UUID.class),
                        row.get("changed_origin_row_id", UUID.class),
                        row.get("run_type", String.class),
                        row.get("status", String.class),
                        nullableLong(row.get("parent_decision_version")),
                        row.get("source_row_id", UUID.class),
                        row.get(
                                "selected_row_evaluation_id",
                                UUID.class
                        ),
                         nullableLong(row.get(
                                 "expected_parent_decision_version"
                         )),
                         row.get("request_fingerprint", String.class),
                         longValue(row.get("operation_generation")),
                         nullableInstant(row.get("admitted_at"))
                ))
                .one();
    }

    private static Mono<CreatedRun> exactReplay(
            ExistingRun existing,
            ReplayQuery query
    ) {
        if (!"ROW_CORRECTION".equals(existing.runType())
                || !query.parentRunId().equals(existing.parentRunId())
                || !query.sourceRowId().equals(existing.sourceRowId())
                || !query.rowEvaluationId().equals(
                        existing.rowEvaluationId()
                )
                || existing.parentDecisionVersion() == null
                || existing.expectedParentDecisionVersion() == null
                || existing.parentDecisionVersion()
                != query.expectedParentDecisionVersion()
                || existing.expectedParentDecisionVersion()
                != query.expectedParentDecisionVersion()
                 || !query.requestFingerprint().equals(
                         existing.requestFingerprint()
                 )
                 || query.operationGeneration()
                 != existing.operationGeneration()) {
            return Mono.error(idempotencyConflict());
        }
        return Mono.just(new CreatedRun(
                existing.runId(),
                existing.parentRunId(),
                existing.rootRunId(),
                existing.changedOriginRowId(),
                RunType.ROW_CORRECTION,
                RunStatus.valueOf(existing.status()),
                true,
                existing.admittedAt()
        ));
    }

    private static void validateFamily(
            LockedFamily family,
            AdmissionCommand command,
            Instant now
    ) {
        LockedRun parent = family.parent();
        LockedRun root = family.root();
        if (!parent.projectId().equals(command.projectId())) {
            throw notFound();
        }
        if (parent.decisionVersion()
                != command.expectedParentDecisionVersion()) {
            throw new ResponseStatusException(
                    HttpStatus.PRECONDITION_FAILED,
                    "PARENT_DECISION_CHANGED"
            );
        }
        if (!"COMPLETED".equals(parent.status())
                || parent.startedAt() == null) {
            throw conflict("CORRECTED_RUN_PARENT_NOT_COMPLETED");
        }
        Instant requiredUntil = now.plus(MINIMUM_RETENTION_BUDGET);
        if (!availableUntil(parent, requiredUntil)
                || !availableUntil(root, requiredUntil)
                || !parent.projectId().equals(root.projectId())
                || !Objects.equals(
                        parent.sourceSha256(),
                        root.sourceSha256()
                )
                || !Objects.equals(
                        parent.sourceSha256(),
                        command.sourceSha256()
                )) {
            throw gone("SOURCE_EXPIRED");
        }
        if (parent.profileId() == null
                || parent.profileVersion() == null
                || parent.configFingerprint() == null
                || parent.inputSnapshotHash() == null
                || !parent.hasInputSnapshot()
                || !parent.hasColumnMapping()) {
            throw conflict("CORRECTED_RUN_SNAPSHOT_UNAVAILABLE");
        }
    }

    private static boolean availableUntil(
            LockedRun run,
            Instant requiredUntil
    ) {
        return "AVAILABLE".equals(run.sourceState())
                && run.sourceArtifactUri() != null
                && !run.sourceArtifactUri().isBlank()
                && run.sourceSha256() != null
                && run.sourceExpiresAt() != null
                && !run.sourceExpiresAt().isBefore(requiredUntil);
    }

    private static void validateSelection(
            LockedSelection selected,
            LockedFamily family,
            AdmissionCommand command,
            Instant now
    ) {
        boolean exact = command.projectId().equals(selected.rowProjectId())
                && command.parentRunId().equals(selected.rowRunId())
                && command.projectId().equals(
                        selected.evaluationProjectId()
                )
                && command.parentRunId().equals(
                        selected.evaluationSourceRunId()
                )
                && command.sourceRowId().equals(
                        selected.evaluationSourceRowId()
                )
                && selected.originRowId().equals(
                        selected.evaluationOriginRowId()
                )
                && command.projectId().equals(
                        selected.contentProjectId()
                )
                && selected.originRowId().equals(
                        selected.contentOriginRowId()
                )
                && command.selectedContentHash().equals(
                        selected.contentHash()
                )
                && "EDITED_CONTENT".equals(selected.trigger())
                && "COMPLETED".equals(selected.status())
                && !selected.contributesToBatchVerdict();
        if (!exact) {
            throw unprocessable(
                    "EDITED_COMPLETED_REVISION_REQUIRED"
            );
        }
        if (!"AVAILABLE".equals(selected.rowSourceState())
                || !"AVAILABLE".equals(selected.rowContentVisibility())
                || !"AVAILABLE".equals(selected.contentVisibility())
                || selected.contentRetentionDeadline() == null
                || selected.contentRetentionDeadline().isBefore(
                        now.plus(MINIMUM_RETENTION_BUDGET)
                )) {
            throw gone("SOURCE_EXPIRED");
        }
        Instant effectiveDeadline = List.of(
                        family.parent().sourceExpiresAt(),
                        family.root().sourceExpiresAt(),
                        selected.contentRetentionDeadline()
                )
                .stream()
                .min(Instant::compareTo)
                .orElseThrow();
        if (!effectiveDeadline.equals(
                    command.correctionRetentionDeadline()
                )
                || !correctionArtifactLocator(command).equals(
                        command.correctionArtifactLocator()
                )) {
            throw conflict("CORRECTED_RUN_ARTIFACT_BINDING_CHANGED");
        }
    }

    private Mono<Long> insertChild(
            LockedFamily family,
            LockedSelection selection,
            AdmissionCommand command,
            Instant now
    ) {
        return databaseClient.sql("""
                        INSERT INTO push_evaluation_runs (
                            id, project_id, owner_id,
                            source_artifact_uri, source_sha256, source_state,
                            retention_deadline, retention_policy_version,
                            preflight_status, preflight_summary_json,
                            column_mapping_json, profile_id, profile_version,
                            status, progress, total_rows, processed_rows,
                            partial_failure_count, decision_version,
                            created_at, uploaded_at, started_at, updated_at,
                            parent_run_id, root_run_id, run_type,
                            changed_origin_row_id, base_snapshot_hash,
                            input_snapshot_json, input_snapshot_hash,
                            config_fingerprint, semantic_approval_id,
                            parent_decision_version, review_cutoff, version,
                            idempotency_key_hash
                        )
                        SELECT
                            :childRunId, parent.project_id, :actorId,
                            :sourceArtifactUri, :sourceSha256, 'AVAILABLE',
                            :correctionRetentionDeadline,
                            parent.retention_policy_version,
                            parent.preflight_status,
                            parent.preflight_summary_json,
                            parent.column_mapping_json,
                            parent.profile_id, parent.profile_version,
                            'VALIDATING', 0, parent.total_rows, 0, 0, 0,
                            :now, :now, :now, :now,
                            parent.id, COALESCE(parent.root_run_id, parent.id),
                            'ROW_CORRECTION', :originRowId,
                            parent.input_snapshot_hash,
                            parent.input_snapshot_json
                                || jsonb_build_object(
                                    'correctedRun',
                                    jsonb_build_object(
                                        'sourceRowId',
                                            CAST(:sourceRowId AS text),
                                        'rowEvaluationId',
                                            CAST(:rowEvaluationId AS text),
                                        'contentRevisionId',
                                            CAST(:contentRevisionId AS text),
                                        'originRowId',
                                            CAST(:originRowId AS text),
                                        'parentDecisionVersion',
                                            :expectedDecisionVersion,
                                        'requestFingerprint',
                                            :requestFingerprint
                                    )
                                ),
                            encode(
                                digest(
                                    convert_to(
                                        parent.input_snapshot_hash
                                            || ':'
                                            || :requestFingerprint,
                                        'UTF8'
                                    ),
                                    'sha256'
                                ),
                                'hex'
                            ),
                            parent.config_fingerprint,
                            :semanticApprovalId,
                            :expectedDecisionVersion,
                            :now, 1, :idempotencyKeyHash
                          FROM push_evaluation_runs parent
                         WHERE parent.id = :parentRunId
                           AND parent.project_id = :projectId
                        ON CONFLICT DO NOTHING
                        """)
                .bind("childRunId", command.childRunId())
                .bind("actorId", command.actorId())
                .bind("sourceArtifactUri", command.sourceArtifactUri())
                .bind("sourceSha256", command.sourceSha256())
                .bind(
                        "correctionRetentionDeadline",
                        offset(command.correctionRetentionDeadline())
                )
                .bind("now", offset(now))
                .bind("originRowId", selection.originRowId())
                .bind("sourceRowId", command.sourceRowId())
                .bind("rowEvaluationId", command.rowEvaluationId())
                .bind(
                        "contentRevisionId",
                        selection.contentRevisionId()
                )
                .bind(
                        "expectedDecisionVersion",
                        command.expectedParentDecisionVersion()
                )
                .bind(
                        "requestFingerprint",
                        command.requestFingerprint()
                )
                .bind(
                        "semanticApprovalId",
                        command.semanticApprovalId()
                )
                .bind(
                        "idempotencyKeyHash",
                        command.idempotencyKeyHash()
                )
                .bind("parentRunId", command.parentRunId())
                .bind("projectId", command.projectId())
                .fetch()
                .rowsUpdated();
    }

    private Mono<Long> insertInput(
            LockedSelection selection,
            AdmissionCommand command,
            Instant now
    ) {
        return databaseClient.sql("""
                        INSERT INTO push_corrected_run_inputs (
                            child_run_id, project_id, parent_run_id,
                            source_row_id, origin_row_id,
                            selected_row_evaluation_id,
                            content_revision_id,
                            child_content_artifact_id,
                            child_content_artifact_locator,
                            child_content_artifact_sha256,
                            selected_content_hash,
                            correction_retention_deadline,
                             expected_parent_decision_version,
                             request_fingerprint, reason_fingerprint,
                             operation_generation,
                             created_by, created_at
                        ) VALUES (
                            :childRunId, :projectId, :parentRunId,
                            :sourceRowId, :originRowId,
                            :rowEvaluationId, :contentRevisionId,
                            :correctionArtifactId,
                            :correctionArtifactLocator,
                            :correctionArtifactSha256,
                            :selectedContentHash,
                            :correctionRetentionDeadline,
                             :expectedDecisionVersion,
                             :requestFingerprint, :reasonFingerprint,
                             :operationGeneration,
                             :actorId, :now
                        )
                        """)
                .bind("childRunId", command.childRunId())
                .bind("projectId", command.projectId())
                .bind("parentRunId", command.parentRunId())
                .bind("sourceRowId", command.sourceRowId())
                .bind("originRowId", selection.originRowId())
                .bind("rowEvaluationId", command.rowEvaluationId())
                .bind(
                        "contentRevisionId",
                        selection.contentRevisionId()
                )
                .bind(
                        "correctionArtifactId",
                        command.correctionArtifactId()
                )
                .bind(
                        "correctionArtifactLocator",
                        command.correctionArtifactLocator()
                )
                .bind(
                        "correctionArtifactSha256",
                        command.correctionArtifactSha256()
                )
                .bind(
                        "selectedContentHash",
                        command.selectedContentHash()
                )
                .bind(
                        "correctionRetentionDeadline",
                        offset(command.correctionRetentionDeadline())
                )
                .bind(
                        "expectedDecisionVersion",
                        command.expectedParentDecisionVersion()
                )
                .bind(
                        "requestFingerprint",
                        command.requestFingerprint()
                )
                 .bind(
                         "reasonFingerprint",
                         command.reasonFingerprint()
                 )
                 .bind(
                         "operationGeneration",
                         command.operationGeneration()
                 )
                .bind("actorId", command.actorId())
                .bind("now", offset(now))
                .fetch()
                .rowsUpdated();
    }

    private Mono<Long> insertApproval(
            LockedFamily family,
            AdmissionCommand command,
            Instant now
    ) {
        Instant expiresAt = List.of(
                        now.plus(APPROVAL_TTL),
                        command.correctionRetentionDeadline()
                )
                .stream()
                .min(Instant::compareTo)
                .orElseThrow();
        return databaseClient.sql("""
                        INSERT INTO push_semantic_execution_approvals (
                            id, project_id, run_id,
                            evaluation_subject_type,
                            evaluation_subject_id,
                            agent_name, config_fingerprint,
                            permission_code, authorized_read_scopes,
                            authorized_write_scopes, status,
                            created_by, created_at, expires_at
                        ) VALUES (
                            :approvalId, :projectId, :childRunId,
                            'BATCH_RUN', :childRunId,
                            'push-message-semantic-evaluator',
                            :configFingerprint,
                            'PUSHQUALITY_SEMANTIC_EVALUATE',
                            '["PUSHQUALITY_SEMANTIC_BATCH_READ"]'::jsonb,
                            '["PUSHQUALITY_SEMANTIC_STAGE_RESULTS_WRITE"]'
                                ::jsonb,
                            'ACTIVE', :actorId, :now, :expiresAt
                        )
                        """)
                .bind("approvalId", command.semanticApprovalId())
                .bind("projectId", command.projectId())
                .bind("childRunId", command.childRunId())
                .bind(
                        "configFingerprint",
                        family.parent().configFingerprint()
                )
                .bind("actorId", command.actorId())
                .bind("now", offset(now))
                .bind("expiresAt", offset(expiresAt))
                .fetch()
                .rowsUpdated();
    }

    private Mono<Long> appendState(
            LockedFamily family,
            LockedSelection selection,
            AdmissionCommand command,
            Instant now
    ) {
        return databaseClient.sql("""
                        INSERT INTO push_evaluation_state_events (
                            id, project_id, run_id, sequence_number,
                            previous_status, new_status, reason_code,
                            actor_id, occurred_at, metadata_json
                        ) VALUES (
                            :eventId, :projectId, :childRunId, 1,
                            NULL, 'VALIDATING', 'ROW_CORRECTION_STARTED',
                            :actorId, :now,
                            jsonb_build_object(
                                'parentRunId',
                                    CAST(:parentRunId AS text),
                                'rootRunId',
                                    CAST(:rootRunId AS text),
                                'sourceRowId',
                                    CAST(:sourceRowId AS text),
                                'rowEvaluationId',
                                    CAST(:rowEvaluationId AS text),
                                'changedOriginRowId',
                                    CAST(:originRowId AS text),
                                'parentDecisionVersion',
                                    :expectedDecisionVersion,
                                'approvalId',
                                    CAST(:approvalId AS text)
                            )
                        )
                        """)
                .bind("eventId", UUID.randomUUID())
                .bind("projectId", command.projectId())
                .bind("childRunId", command.childRunId())
                .bind("actorId", command.actorId())
                .bind("now", offset(now))
                .bind("parentRunId", command.parentRunId())
                .bind("rootRunId", family.root().id())
                .bind("sourceRowId", command.sourceRowId())
                .bind("rowEvaluationId", command.rowEvaluationId())
                .bind("originRowId", selection.originRowId())
                .bind(
                        "expectedDecisionVersion",
                        command.expectedParentDecisionVersion()
                )
                .bind("approvalId", command.semanticApprovalId())
                .fetch()
                .rowsUpdated();
    }

    private Mono<Long> enqueueJob(
            AdmissionCommand command,
            Instant now
    ) {
        return databaseClient.sql("""
                        INSERT INTO push_evaluation_jobs (
                            run_id, project_id, status,
                            checkpoint_row_number, attempt_count,
                            next_attempt_at, created_at, updated_at
                        ) VALUES (
                            :childRunId, :projectId, 'QUEUED',
                            0, 0, :now, :now, :now
                        )
                        """)
                .bind("childRunId", command.childRunId())
                .bind("projectId", command.projectId())
                .bind("now", offset(now))
                .fetch()
                .rowsUpdated();
    }

    private Mono<Instant> databaseNow() {
        return databaseClient.sql("SELECT transaction_timestamp() AS now")
                .map((row, metadata) -> instant(row.get("now")))
                .one();
    }

    private static String correctionArtifactLocator(
            AdmissionCommand command
    ) {
        return "pushquality://projects/"
                + command.projectId()
                + "/runs/"
                + command.childRunId()
                + "/normalized/"
                + command.correctionArtifactId();
    }

    private static ResponseStatusException notFound() {
        return new ResponseStatusException(
                HttpStatus.NOT_FOUND,
                "Evaluation run not found"
        );
    }

    private static ResponseStatusException idempotencyConflict() {
        return conflict("IDEMPOTENCY_KEY_REUSED");
    }

    private static ResponseStatusException conflict(String reason) {
        return new ResponseStatusException(HttpStatus.CONFLICT, reason);
    }

    private static ResponseStatusException gone(String reason) {
        return new ResponseStatusException(HttpStatus.GONE, reason);
    }

    private static ResponseStatusException unprocessable(String reason) {
        return new ResponseStatusException(
                HttpStatus.UNPROCESSABLE_ENTITY,
                reason
        );
    }

    private static int integer(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        throw new IllegalStateException("Required integer column is missing");
    }

    private static Integer nullableInteger(Object value) {
        return value == null ? null : integer(value);
    }

    private static long longValue(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        throw new IllegalStateException("Required long column is missing");
    }

    private static Long nullableLong(Object value) {
        return value == null ? null : longValue(value);
    }

    private static Instant instant(Object value) {
        Instant result = nullableInstant(value);
        if (result == null) {
            throw new IllegalStateException(
                    "Required timestamp column is missing"
            );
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
        throw new IllegalStateException(
                "Unsupported timestamp type: " + value.getClass()
        );
    }

    private static OffsetDateTime offset(Instant value) {
        return value.atOffset(ZoneOffset.UTC);
    }

    private record LockedRun(
            UUID id,
            UUID projectId,
            String status,
            Instant startedAt,
            String sourceArtifactUri,
            String sourceSha256,
            String sourceState,
            Instant sourceExpiresAt,
            long decisionVersion,
            UUID rootRunId,
            UUID profileId,
            Integer profileVersion,
            String configFingerprint,
            String inputSnapshotHash,
            boolean hasInputSnapshot,
            boolean hasColumnMapping
    ) {
    }

    private record LockedFamily(LockedRun parent, LockedRun root) {
    }

    private record LockedSelection(
            UUID rowProjectId,
            UUID rowRunId,
            UUID originRowId,
            String rowSourceState,
            String rowContentVisibility,
            UUID evaluationProjectId,
            UUID evaluationSourceRunId,
            UUID evaluationSourceRowId,
            UUID evaluationOriginRowId,
            UUID contentRevisionId,
            String trigger,
            String status,
            boolean contributesToBatchVerdict,
            UUID contentProjectId,
            UUID contentOriginRowId,
            String contentHash,
            String contentVisibility,
            Instant contentRetentionDeadline
    ) {
    }

    private record ExistingRun(
            UUID runId,
            UUID parentRunId,
            UUID rootRunId,
            UUID changedOriginRowId,
            String runType,
            String status,
            Long parentDecisionVersion,
            UUID sourceRowId,
            UUID rowEvaluationId,
            Long expectedParentDecisionVersion,
            String requestFingerprint,
            long operationGeneration,
            Instant admittedAt
    ) {
    }
}
