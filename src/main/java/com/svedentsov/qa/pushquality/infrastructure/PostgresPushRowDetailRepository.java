package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.pushquality.application.PushRowDetailPort;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.ProviderLimitProfile;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.Severity;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.Verdict;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.ContentVisibility;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.RowEvaluationStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.SemanticState;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.SourceState;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.CacheStatus;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.DetailReviewState;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.EvaluationTrigger;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.FindingDetail;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.FindingResolution;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.RemediationDetail;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.ReviewAction;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.ReviewCommand;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.ReviewResult;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.RevisionSummary;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.RowDetailSnapshot;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.SemanticCachePolicy;
import com.svedentsov.qa.pushquality.domain.PushRowDetailContracts.SemanticStageDetail;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
import org.springframework.http.HttpStatus;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * PostgreSQL implementation of the project-scoped row-detail/review boundary.
 */
@Repository
public class PostgresPushRowDetailRepository
        implements PushRowDetailPort {

    private static final List<String> SEMANTIC_PROJECTION_KEYS = List.of(
            "semanticClusterId",
            "semanticClusterSize",
            "semanticUniqueContentCount",
            "semanticNearDuplicate",
            "semanticClusterAnalysisVersion"
    );

    private static final String DETAIL_SELECT = """
            WITH authorized_route AS (
                SELECT route_run.id AS route_run_id,
                       route_run.project_id,
                       COALESCE(
                           route_run.root_run_id,
                           route_run.id
                       ) AS canonical_root_run_id,
                       route_row.id AS route_row_id,
                       route_row.origin_row_id AS route_origin_row_id
                  FROM push_quality_product_runs_v1 route_run
                  JOIN push_evaluation_rows route_row
                    ON route_row.run_id = route_run.id
                   AND route_row.project_id = route_run.project_id
                 WHERE route_run.project_id = :projectId
                   AND route_run.id = :runId
                   AND route_row.id = :rowId
            )
            SELECT route.route_run_id AS run_id,
                   route.project_id,
                   source_run.source_sha256,
                   source_run.config_fingerprint,
                   source_run.input_snapshot_json,
                   CASE
                       WHEN source_run.source_state <> 'AVAILABLE'
                         OR (
                            source_run.status IN (
                                'COMPLETED', 'FAILED', 'CANCELLED'
                            )
                            AND (
                                source_run.source_expires_at IS NULL
                                OR source_run.source_expires_at
                                    <= statement_timestamp()
                            )
                         )
                       THEN 'EXPIRED'
                       ELSE route_row.source_state
                   END AS effective_source_state,
                   route.route_row_id AS row_id,
                   route_row.row_number,
                   route_row.user_id_hmac,
                   route_row.row_version,
                   route_row.initial_row_evaluation_id,
                   route_row.latest_row_evaluation_id,
                   evaluation.requires_human_review,
                   evaluation.display_metrics_json,
                   row.display_metrics_json
                       AS source_row_display_metrics_json,
                   evaluation.id AS row_evaluation_id,
                   evaluation.parent_row_evaluation_id,
                   evaluation.revision_number,
                   evaluation.trigger,
                   evaluation.status AS evaluation_status,
                   evaluation.contributes_to_batch_verdict,
                   evaluation.system_verdict,
                   evaluation.quality_score,
                   evaluation.max_severity,
                   evaluation.semantic_state,
                   evaluation.profile_version,
                   evaluation.rule_version,
                   evaluation.prompt_version,
                   evaluation.rubric_version,
                   evaluation.model_capability_profile_version,
                   evaluation.model_fingerprint,
                   evaluation.recommendation_policy_version,
                   evaluation.improvement_plan_json,
                   evaluation.semantic_cache_policy,
                   evaluation.cache_status,
                   evaluation.latest_semantic_execution_id,
                   evaluation.completed_at,
                   content.content_hash,
                   content.encrypted_artifact_locator,
                   CASE
                       WHEN content.content_visibility <> 'AVAILABLE'
                         OR content.retention_deadline <= statement_timestamp()
                       THEN 'EXPIRED'
                       ELSE 'AVAILABLE'
                   END AS effective_content_visibility,
                   COALESCE(
                       projection.effective_verdict,
                       evaluation.system_verdict
                   ) AS effective_verdict,
                   COALESCE(projection.review_version, 0)
                       AS selected_review_version,
                   COALESCE(
                       projection.review_state,
                       CASE
                           WHEN evaluation.requires_human_review THEN 'PENDING'
                           ELSE 'UNREVIEWED'
                       END
                   ) AS selected_review_state,
                   profile.platform_profile
              FROM authorized_route route
              JOIN push_evaluation_rows route_row
                ON route_row.id = route.route_row_id
               AND route_row.project_id = route.project_id
              JOIN push_row_evaluations evaluation
                ON evaluation.project_id = route.project_id
               AND evaluation.root_run_id =
                   route.canonical_root_run_id
               AND evaluation.origin_row_id =
                   route.route_origin_row_id
              JOIN push_quality_product_runs_v1 source_run
                ON source_run.id = evaluation.source_run_id
               AND source_run.project_id = evaluation.project_id
              JOIN push_evaluation_rows row
                ON row.id = evaluation.source_row_id
               AND row.project_id = evaluation.project_id
               AND row.run_id = evaluation.source_run_id
               AND row.origin_row_id = evaluation.origin_row_id
              JOIN push_content_revisions content
                ON content.id = evaluation.content_revision_id
               AND content.project_id = evaluation.project_id
               AND content.origin_row_id = evaluation.origin_row_id
              JOIN push_evaluation_profiles profile
                ON profile.id = source_run.profile_id
               AND profile.project_id = source_run.project_id
               AND profile.version = evaluation.profile_version
              LEFT JOIN push_row_review_projections projection
                ON projection.row_evaluation_id = evaluation.id
               AND projection.project_id = evaluation.project_id
             WHERE TRUE
            """;

    private static final String FINDINGS_SQL = """
            SELECT finding.id,
                   finding.rule_code,
                   finding.severity,
                   finding.source,
                   finding.evidence,
                   finding.details_json,
                   finding.verification_status,
                   finding.remediation_status,
                   finding.remediation_reason_code,
                   finding.remediation_action_code,
                   finding.remediation_target_fields,
                   finding.remediation_guidance,
                   finding.remediation_constraints_json,
                   finding.requires_external_fact,
                   finding.remediation_source,
                   finding.remediation_validation_status,
                   finding.remediation_definition_version,
                   last_review.action AS last_review_action
              FROM push_evaluation_findings finding
              LEFT JOIN LATERAL (
                    SELECT decision.action
                      FROM push_row_review_decisions decision
                     WHERE decision.project_id = finding.project_id
                       AND decision.row_evaluation_id =
                           finding.row_evaluation_id
                       AND decision.finding_id = finding.id
                     ORDER BY decision.decision_version DESC
                     LIMIT 1
             ) last_review ON TRUE
             WHERE finding.project_id = :projectId
               AND finding.row_evaluation_id = :rowEvaluationId
             ORDER BY
                   CASE finding.severity
                       WHEN 'CRITICAL' THEN 0
                       WHEN 'HIGH' THEN 1
                       WHEN 'MEDIUM' THEN 2
                       WHEN 'LOW' THEN 3
                       ELSE 4
                   END,
                   finding.rule_code,
                   finding.id
            """;

    private static final String HISTORY_SQL = """
            WITH selected AS (
                SELECT evaluation.root_run_id,
                       evaluation.origin_row_id
                 FROM push_row_evaluations evaluation
                 WHERE evaluation.project_id = :projectId
                   AND evaluation.id = :rowEvaluationId
            )
            SELECT evaluation.id,
                   evaluation.revision_number,
                   evaluation.parent_row_evaluation_id,
                   evaluation.trigger,
                   evaluation.status,
                   evaluation.contributes_to_batch_verdict,
                   evaluation.system_verdict,
                   COALESCE(
                       projection.effective_verdict,
                       evaluation.system_verdict
                   ) AS effective_verdict,
                   COALESCE(projection.review_version, 0) AS review_version,
                   evaluation.quality_score,
                   evaluation.cache_status,
                   evaluation.created_by,
                   evaluation.created_at,
                   evaluation.completed_at
              FROM push_row_evaluations evaluation
              JOIN selected
                ON selected.root_run_id = evaluation.root_run_id
               AND selected.origin_row_id = evaluation.origin_row_id
              LEFT JOIN push_row_review_projections projection
                ON projection.row_evaluation_id = evaluation.id
               AND projection.project_id = evaluation.project_id
             WHERE evaluation.project_id = :projectId
             ORDER BY evaluation.revision_number, evaluation.created_at,
                      evaluation.id
            """;

    private static final String SEMANTIC_STAGES_SQL = """
            SELECT attempt.id AS stage_attempt_id,
                   attempt.semantic_task_type,
                   batch.expected_references_json,
                   source_run.input_snapshot_json,
                   attempt.attempt_number,
                   attempt.status,
                   attempt.model_fingerprint,
                   attempt.prompt_version,
                   attempt.rubric_version,
                   attempt.output_schema_version,
                   attempt.semantic_execution_id,
                   attempt.failure_reason_code,
                   attempt.input_tokens,
                   attempt.output_tokens,
                   attempt.latency_millis,
                   attempt.started_at,
                   attempt.completed_at
              FROM push_semantic_stage_attempts attempt
              JOIN push_row_evaluations evaluation
                ON evaluation.id = attempt.row_evaluation_id
              JOIN push_semantic_batches batch
                ON batch.id = attempt.semantic_batch_id
               AND batch.project_id = evaluation.project_id
               AND batch.run_id = evaluation.source_run_id
              JOIN push_quality_product_runs_v1 source_run
                ON source_run.id = evaluation.source_run_id
               AND source_run.project_id = evaluation.project_id
             WHERE evaluation.project_id = :projectId
               AND evaluation.id = :rowEvaluationId
             ORDER BY attempt.semantic_task_type,
                      attempt.candidate_ref NULLS FIRST,
                      attempt.attempt_number,
                      attempt.id
            """;

    private static final String REVIEW_LOCK_SQL = """
            SELECT evaluation.system_verdict,
                   evaluation.status,
                   source_run.status AS run_status,
                   evaluation.contributes_to_batch_verdict,
                   evaluation.max_severity,
                   projection.effective_verdict,
                   projection.review_version,
                   EXISTS (
                       SELECT 1
                         FROM push_evaluation_findings critical
                        WHERE critical.project_id = evaluation.project_id
                          AND critical.row_evaluation_id = evaluation.id
                          AND critical.severity = 'CRITICAL'
                   ) AS has_critical,
                   CASE
                       WHEN :findingIdPresent
                       THEN EXISTS (
                           SELECT 1
                             FROM push_evaluation_findings target
                            WHERE target.project_id = evaluation.project_id
                              AND target.run_id = evaluation.source_run_id
                              AND target.row_id = evaluation.source_row_id
                              AND target.row_evaluation_id = evaluation.id
                              AND target.id = :findingId
                       )
                       ELSE TRUE
                   END AS finding_matches
              FROM push_row_evaluations evaluation
              JOIN push_evaluation_rows row
                ON row.id = evaluation.source_row_id
               AND row.project_id = evaluation.project_id
               AND row.run_id = evaluation.source_run_id
              JOIN push_quality_product_runs_v1 source_run
                ON source_run.id = evaluation.source_run_id
               AND source_run.project_id = evaluation.project_id
              JOIN push_row_review_projections projection
                ON projection.row_evaluation_id = evaluation.id
               AND projection.project_id = evaluation.project_id
             WHERE evaluation.project_id = :projectId
               AND evaluation.source_run_id = :runId
               AND evaluation.source_row_id = :rowId
               AND evaluation.id = :rowEvaluationId
             FOR UPDATE OF row, source_run, projection
            """;

    private final DatabaseClient database;
    private final TransactionalOperator transactions;
    private final ObjectMapper objectMapper;

    public PostgresPushRowDetailRepository(
            DatabaseClient database,
            ReactiveTransactionManager transactionManager,
            ObjectMapper objectMapper
    ) {
        this.database = database;
        this.transactions = TransactionalOperator.create(transactionManager);
        this.objectMapper = objectMapper;
    }

    @Override
    public Mono<RowDetailSnapshot> find(
            UUID projectId,
            UUID runId,
            UUID rowId,
            UUID rowEvaluationId
    ) {
        String selector = rowEvaluationId == null
                ? " AND evaluation.id = route_row.latest_row_evaluation_id"
                : " AND evaluation.id = :rowEvaluationId";
        DatabaseClient.GenericExecuteSpec detail = database.sql(
                        DETAIL_SELECT + selector
                )
                .bind("projectId", projectId)
                .bind("runId", runId)
                .bind("rowId", rowId);
        if (rowEvaluationId != null) {
            detail = detail.bind("rowEvaluationId", rowEvaluationId);
        }
        return detail.map((row, metadata) -> mapCore(row)).one()
                .flatMap(core -> Mono.zip(
                                findings(
                                        projectId,
                                        core.rowEvaluationId()
                                ),
                        history(
                                projectId,
                                core.rowEvaluationId()
                        ),
                        semanticStages(
                                projectId,
                                core.rowEvaluationId()
                        )
                )
                        .map(parts -> core.snapshot(
                                parts.getT1(),
                                parts.getT2(),
                                parts.getT3()
                        )));
    }

    @Override
    public Mono<ReviewResult> review(ReviewCommand command) {
        Mono<ReviewResult> operation = lock(command)
                .flatMap(locked -> applyReview(command, locked));
        return transactions.transactional(operation);
    }

    @Override
    public Mono<Void> rebuildProjection(
            UUID projectId,
            UUID rowEvaluationId
    ) {
        return database.sql("""
                        INSERT INTO push_row_review_projections (
                            row_evaluation_id, project_id,
                            effective_verdict, review_state,
                            review_version, updated_at
                        )
                        SELECT evaluation.id,
                               evaluation.project_id,
                               COALESCE(
                                   latest.new_effective_verdict,
                                   evaluation.system_verdict
                               ),
                               CASE latest.action
                                   WHEN 'APPROVE_ROW' THEN 'APPROVED'
                                   WHEN 'BLOCK_ROW' THEN 'OVERRIDDEN'
                                   WHEN 'ACCEPT_FINDING' THEN 'PENDING'
                                   WHEN 'DISMISS_FINDING' THEN 'PENDING'
                                   ELSE CASE
                                       WHEN evaluation.requires_human_review
                                           THEN 'PENDING'
                                       ELSE 'UNREVIEWED'
                                   END
                               END,
                               COALESCE(latest.decision_version, 0),
                               COALESCE(
                                   latest.created_at,
                                   evaluation.completed_at,
                                   evaluation.created_at
                               )
                          FROM push_row_evaluations evaluation
                          JOIN push_evaluation_rows row
                            ON row.id = evaluation.source_row_id
                           AND row.project_id = evaluation.project_id
                          LEFT JOIN LATERAL (
                              SELECT decision.action,
                                     decision.new_effective_verdict,
                                     decision.decision_version,
                                     decision.created_at
                                FROM push_row_review_decisions decision
                               WHERE decision.project_id =
                                   evaluation.project_id
                                 AND decision.row_evaluation_id =
                                   evaluation.id
                               ORDER BY decision.decision_version DESC
                               LIMIT 1
                          ) latest ON TRUE
                         WHERE evaluation.project_id = :projectId
                           AND evaluation.id = :rowEvaluationId
                           AND evaluation.status = 'COMPLETED'
                           AND evaluation.system_verdict IS NOT NULL
                        ON CONFLICT (row_evaluation_id) DO UPDATE
                           SET effective_verdict =
                                   EXCLUDED.effective_verdict,
                               review_state = EXCLUDED.review_state,
                               review_version = EXCLUDED.review_version,
                               updated_at = EXCLUDED.updated_at
                         WHERE push_row_review_projections.project_id =
                               EXCLUDED.project_id
                        """)
                .bind("projectId", projectId)
                .bind("rowEvaluationId", rowEvaluationId)
                .fetch()
                .rowsUpdated()
                .flatMap(updated -> updated == 1
                        ? Mono.empty()
                        : Mono.error(new IllegalStateException(
                                "Row review projection cannot be rebuilt"
                        )));
    }

    private Mono<ReviewLocked> lock(ReviewCommand command) {
        DatabaseClient.GenericExecuteSpec spec = database.sql(REVIEW_LOCK_SQL)
                .bind("projectId", command.projectId())
                .bind("runId", command.runId())
                .bind("rowId", command.rowId())
                .bind("rowEvaluationId", command.rowEvaluationId())
                .bind("findingIdPresent", command.findingId() != null);
        spec = command.findingId() == null
                ? spec.bindNull("findingId", UUID.class)
                : spec.bind("findingId", command.findingId());
        return spec.map((row, metadata) -> new ReviewLocked(
                        requiredEnum(
                                row,
                                "system_verdict",
                                Verdict.class
                        ),
                        requiredEnum(
                                row,
                                "status",
                                RowEvaluationStatus.class
                        ),
                        requiredEnum(
                                row,
                                "run_status",
                                RunStatus.class
                        ),
                        requiredBoolean(
                                row,
                                "contributes_to_batch_verdict"
                        ),
                        nullableEnum(
                                row.get("max_severity", String.class),
                                Severity.class
                        ),
                        requiredEnum(
                                row,
                                "effective_verdict",
                                Verdict.class
                        ),
                        requiredLong(row, "review_version"),
                        requiredBoolean(row, "has_critical"),
                        requiredBoolean(row, "finding_matches")
                ))
                .one();
    }

    private Mono<ReviewResult> applyReview(
            ReviewCommand command,
            ReviewLocked locked
    ) {
        if (locked.status() != RowEvaluationStatus.COMPLETED) {
            return conflict("ROW_EVALUATION_NOT_COMPLETED");
        }
        if (locked.runStatus() != RunStatus.COMPLETED) {
            return conflict("RUN_NOT_COMPLETED");
        }
        if (locked.reviewVersion() != command.expectedReviewVersion()) {
            return precondition("REVIEW_VERSION_MISMATCH");
        }
        if (!locked.findingMatches()) {
            return conflict("FINDING_REVISION_MISMATCH");
        }
        if ((command.action() == ReviewAction.DISMISS_FINDING
                || command.action() == ReviewAction.APPROVE_ROW)
                && (locked.hasCritical()
                || locked.systemVerdict() == Verdict.BLOCK
                || locked.effectiveVerdict() == Verdict.BLOCK)) {
            return conflict("DETERMINISTIC_BLOCK_IMMUTABLE");
        }
        if (command.action() == ReviewAction.BLOCK_ROW
                && locked.effectiveVerdict() == Verdict.BLOCK) {
            return conflict("ALREADY_BLOCKED");
        }

        long nextVersion = locked.reviewVersion() + 1;
        Verdict nextVerdict = switch (command.action()) {
            case APPROVE_ROW -> Verdict.PASS;
            case BLOCK_ROW -> Verdict.BLOCK;
            case ACCEPT_FINDING, DISMISS_FINDING ->
                    locked.effectiveVerdict();
        };
        String nextState = switch (command.action()) {
            case APPROVE_ROW -> "APPROVED";
            case BLOCK_ROW -> "OVERRIDDEN";
            case ACCEPT_FINDING, DISMISS_FINDING -> "PENDING";
        };

        return insertDecision(
                        command,
                        locked.effectiveVerdict(),
                        nextVerdict,
                        nextVersion
                )
                .then(updateProjection(
                        command,
                        nextVerdict,
                        nextState,
                        nextVersion
                ))
                .then(updateBatchProjection(
                        command,
                        locked.contributesToBatchVerdict(),
                        nextVerdict,
                        nextState,
                        nextVersion
                ))
                .thenReturn(new ReviewResult(
                        command.rowEvaluationId(),
                        command.action(),
                        command.findingId(),
                        locked.effectiveVerdict(),
                        nextVerdict,
                        detailReviewState(nextState),
                        nextVersion,
                        command.occurredAt()
                ));
    }

    private Mono<Long> insertDecision(
            ReviewCommand command,
            Verdict previous,
            Verdict next,
            long version
    ) {
        DatabaseClient.GenericExecuteSpec spec = database.sql("""
                        INSERT INTO push_row_review_decisions (
                            id, project_id, row_evaluation_id, finding_id,
                            action, reason, previous_effective_verdict,
                            new_effective_verdict, decision_version,
                            manual_draft_hash, created_by, created_at
                        ) VALUES (
                            :id, :projectId, :rowEvaluationId, :findingId,
                            :action, :reason, :previousVerdict,
                            :newVerdict, :decisionVersion,
                            :manualDraftHash, :createdBy, :createdAt
                        )
                        """)
                .bind("id", UUID.randomUUID())
                .bind("projectId", command.projectId())
                .bind("rowEvaluationId", command.rowEvaluationId())
                .bind("action", command.action().name())
                .bind("reason", command.reason())
                .bind("previousVerdict", previous.name())
                .bind("newVerdict", next.name())
                .bind("decisionVersion", version)
                .bind("createdBy", command.actorId())
                .bind("createdAt", timestamp(command.occurredAt()));
        spec = command.manualDraftHash() == null
                ? spec.bindNull("manualDraftHash", String.class)
                : spec.bind("manualDraftHash", command.manualDraftHash());
        spec = command.findingId() == null
                ? spec.bindNull("findingId", UUID.class)
                : spec.bind("findingId", command.findingId());
        return spec.fetch()
                .rowsUpdated()
                .flatMap(updated -> updated == 1
                        ? Mono.just(updated)
                        : conflict("REVIEW_DECISION_NOT_APPENDED"));
    }

    private Mono<Void> updateProjection(
            ReviewCommand command,
            Verdict verdict,
            String state,
            long version
    ) {
        return database.sql("""
                        UPDATE push_row_review_projections
                           SET effective_verdict = :verdict,
                               review_state = :reviewState,
                               review_version = :nextVersion,
                               updated_at = :updatedAt
                         WHERE row_evaluation_id = :rowEvaluationId
                           AND project_id = :projectId
                           AND review_version = :expectedVersion
                        """)
                .bind("verdict", verdict.name())
                .bind("reviewState", state)
                .bind("nextVersion", version)
                .bind("updatedAt", timestamp(command.occurredAt()))
                .bind("rowEvaluationId", command.rowEvaluationId())
                .bind("projectId", command.projectId())
                .bind("expectedVersion", command.expectedReviewVersion())
                .fetch()
                .rowsUpdated()
                .flatMap(updated -> updated == 1
                        ? Mono.empty()
                        : precondition("REVIEW_VERSION_MISMATCH"));
    }

    private Mono<Void> updateBatchProjection(
            ReviewCommand command,
            boolean contributesToBatchVerdict,
            Verdict verdict,
            String state,
            long version
    ) {
        if (!contributesToBatchVerdict) {
            return Mono.empty();
        }
        Mono<Long> rowUpdate = database.sql("""
                        UPDATE push_evaluation_rows
                           SET effective_verdict = :verdict,
                               review_state = :reviewState,
                               review_version = :reviewVersion,
                               updated_at = GREATEST(updated_at, :updatedAt)
                         WHERE id = :rowId
                           AND project_id = :projectId
                           AND run_id = :runId
                        """)
                .bind("verdict", verdict.name())
                .bind("reviewState", state)
                .bind("reviewVersion", version)
                .bind("updatedAt", timestamp(command.occurredAt()))
                .bind("rowId", command.rowId())
                .bind("projectId", command.projectId())
                .bind("runId", command.runId())
                .fetch()
                .rowsUpdated();
        Mono<Long> runUpdate = database.sql("""
                        UPDATE push_evaluation_runs
                           SET decision_version = decision_version + 1,
                               updated_at = GREATEST(updated_at, :updatedAt)
                         WHERE id = :runId
                           AND project_id = :projectId
                        """)
                .bind("updatedAt", timestamp(command.occurredAt()))
                .bind("runId", command.runId())
                .bind("projectId", command.projectId())
                .fetch()
                .rowsUpdated();
        return rowUpdate.flatMap(updated -> updated == 1
                        ? Mono.empty()
                        : conflict("ROW_PROJECTION_NOT_FOUND"))
                .then(runUpdate.flatMap(updated -> updated == 1
                        ? Mono.empty()
                        : conflict("RUN_PROJECTION_NOT_FOUND")));
    }

    private Mono<List<FindingDetail>> findings(
            UUID projectId,
            UUID rowEvaluationId
    ) {
        return database.sql(FINDINGS_SQL)
                .bind("projectId", projectId)
                .bind("rowEvaluationId", rowEvaluationId)
                .map((row, metadata) -> mapFinding(row))
                .all()
                .collectList();
    }

    private Mono<List<RevisionSummary>> history(
            UUID projectId,
            UUID rowEvaluationId
    ) {
        return database.sql(HISTORY_SQL)
                .bind("projectId", projectId)
                .bind("rowEvaluationId", rowEvaluationId)
                .map((row, metadata) -> new RevisionSummary(
                        row.get("id", UUID.class),
                        requiredInt(row, "revision_number"),
                        row.get("parent_row_evaluation_id", UUID.class),
                        requiredEnum(
                                row,
                                "trigger",
                                EvaluationTrigger.class
                        ),
                        requiredEnum(
                                row,
                                "status",
                                RowEvaluationStatus.class
                        ),
                        requiredBoolean(
                                row,
                                "contributes_to_batch_verdict"
                        ),
                        nullableEnum(
                                row.get("system_verdict", String.class),
                                Verdict.class
                        ),
                        nullableEnum(
                                row.get("effective_verdict", String.class),
                                Verdict.class
                        ),
                        requiredLong(row, "review_version"),
                        decimal(row.get("quality_score")),
                        requiredEnum(
                                row,
                                "cache_status",
                                CacheStatus.class
                        ),
                        row.get("created_by", String.class),
                        requiredInstant(row, "created_at"),
                        nullableInstant(row.get("completed_at"))
                ))
                .all()
                .collectList();
    }

    private Mono<List<SemanticStageDetail>> semanticStages(
            UUID projectId,
            UUID rowEvaluationId
    ) {
        return database.sql(SEMANTIC_STAGES_SQL)
                .bind("projectId", projectId)
                .bind("rowEvaluationId", rowEvaluationId)
                .map((row, ignored) -> {
                    String taskType = row.get(
                            "semantic_task_type",
                            String.class
                    );
                    StageEvaluatorMetadata evaluator =
                            stageEvaluatorMetadata(
                                    taskType,
                                    jsonNode(row.get(
                                            "expected_references_json"
                                    )),
                                    jsonNode(row.get(
                                            "input_snapshot_json"
                                    ))
                            );
                    return new SemanticStageDetail(
                            row.get("stage_attempt_id", UUID.class),
                            taskType,
                            evaluator.itemRef(),
                            evaluator.evaluatorCode(),
                            evaluator.evaluatorVersionId(),
                            evaluator.evaluatorVersion(),
                            evaluator.evaluatorPromptVersion(),
                            requiredInt(row, "attempt_number"),
                            row.get("status", String.class),
                            row.get("model_fingerprint", String.class),
                            row.get("prompt_version", String.class),
                            row.get("rubric_version", String.class),
                            row.get("output_schema_version", String.class),
                            row.get("semantic_execution_id", UUID.class),
                            row.get("failure_reason_code", String.class),
                            requiredInt(row, "input_tokens"),
                            requiredInt(row, "output_tokens"),
                            requiredLong(row, "latency_millis"),
                            requiredInstant(row, "started_at"),
                            nullableInstant(row.get("completed_at"))
                    );
                })
                .all()
                .collectList();
    }

    /**
     * Resolves safe evaluator identity from immutable execution metadata.
     * Prompt or response payloads are deliberately not consulted.
     */
    static StageEvaluatorMetadata stageEvaluatorMetadata(
            String taskType,
            JsonNode expectedReferences,
            JsonNode inputSnapshot
    ) {
        if (!"CONFIGURABLE_EVALUATOR_EXECUTE".equals(taskType)
                || expectedReferences == null
                || !expectedReferences.isArray()
                || expectedReferences.size() != 1) {
            return StageEvaluatorMetadata.EMPTY;
        }
        JsonNode reference = expectedReferences.get(0);
        String itemRef = text(reference, "itemRef", null);
        String contentHash = text(reference, "contentHash", null);
        if (itemRef == null || contentHash == null
                || !contentHash.matches("[0-9a-f]{64}")) {
            return StageEvaluatorMetadata.EMPTY;
        }
        JsonNode bindings = inputSnapshot == null
                ? null
                : inputSnapshot.at(
                        "/profileRuntime/evaluatorPublication/bindings"
                );
        if (bindings == null || !bindings.isArray()) {
            return StageEvaluatorMetadata.itemOnly(itemRef);
        }
        StageEvaluatorMetadata matched = null;
        for (JsonNode binding : bindings) {
            String evaluatorCode = text(
                    binding,
                    "evaluatorCode",
                    null
            );
            if (evaluatorCode == null
                    || !"CONFIGURABLE_EVALUATOR_EXECUTE".equals(text(
                    binding,
                    "taskType",
                    null
            ))) {
                continue;
            }
            String canonicalItemRef = "evaluator:"
                    + contentHash.substring(0, 16)
                    + ":"
                    + evaluatorCode.toLowerCase(Locale.ROOT);
            if (!canonicalItemRef.equals(itemRef)) {
                continue;
            }
            String versionId = text(
                    binding,
                    "evaluatorVersionId",
                    null
            );
            Integer version = integer(binding, "evaluatorVersion");
            String promptVersion = text(
                    binding,
                    "promptVersion",
                    null
            );
            try {
                StageEvaluatorMetadata candidate =
                        new StageEvaluatorMetadata(
                                itemRef,
                                evaluatorCode,
                                UUID.fromString(versionId),
                                version,
                                promptVersion
                        );
                if (version == null || version < 1
                        || promptVersion == null || matched != null) {
                    return StageEvaluatorMetadata.itemOnly(itemRef);
                }
                matched = candidate;
            } catch (RuntimeException ignored) {
                return StageEvaluatorMetadata.itemOnly(itemRef);
            }
        }
        return matched == null
                ? StageEvaluatorMetadata.itemOnly(itemRef)
                : matched;
    }

    private Core mapCore(Row row) {
        JsonNode input = jsonNode(row.get("input_snapshot_json"));
        JsonNode platformProfile = jsonNode(row.get("platform_profile"));
        ProviderLimitProfile limits = providerLimits(platformProfile);
        UUID projectId = row.get("project_id", UUID.class);
        UUID runId = row.get("run_id", UUID.class);
        ArtifactCoordinate artifact = artifactCoordinate(
                projectId,
                row.get("encrypted_artifact_locator", String.class)
        );
        return new Core(
                runId,
                row.get("row_id", UUID.class),
                row.get("row_evaluation_id", UUID.class),
                row.get("parent_row_evaluation_id", UUID.class),
                row.get("initial_row_evaluation_id", UUID.class),
                row.get("latest_row_evaluation_id", UUID.class),
                artifact.runId(),
                artifact.artifactId(),
                requiredInt(row, "revision_number"),
                requiredEnum(row, "trigger", EvaluationTrigger.class),
                requiredEnum(
                        row,
                        "evaluation_status",
                        RowEvaluationStatus.class
                ),
                requiredBoolean(row, "contributes_to_batch_verdict"),
                requiredLong(row, "row_version"),
                requiredLong(row, "selected_review_version"),
                requiredEnum(
                        row,
                        "semantic_cache_policy",
                        SemanticCachePolicy.class
                ),
                requiredEnum(row, "cache_status", CacheStatus.class),
                row.get("latest_semantic_execution_id", UUID.class),
                requiredInt(row, "row_number"),
                row.get("user_id_hmac", String.class),
                row.get("content_hash", String.class),
                text(input, "platform", "UNKNOWN"),
                limits.providerFamily(),
                limits.profileVersion(),
                limits,
                requiredEnum(
                        row,
                        "effective_source_state",
                        SourceState.class
                ),
                requiredEnum(
                        row,
                        "effective_content_visibility",
                        ContentVisibility.class
                ),
                nullableEnum(
                        row.get("system_verdict", String.class),
                        Verdict.class
                ),
                nullableEnum(
                        row.get("effective_verdict", String.class),
                        Verdict.class
                ),
                decimal(row.get("quality_score")),
                nullableEnum(
                        row.get("max_severity", String.class),
                        Severity.class
                ),
                requiredBoolean(row, "requires_human_review"),
                requiredEnum(
                        row,
                        "semantic_state",
                        SemanticState.class
                ),
                row.get("selected_review_state", String.class),
                mergeDisplayMetrics(
                        jsonNode(row.get("display_metrics_json")),
                        jsonNode(row.get(
                                "source_row_display_metrics_json"
                        ))
                ),
                jsonNode(row.get("improvement_plan_json")),
                Integer.toString(requiredInt(row, "profile_version")),
                row.get("rule_version", String.class),
                row.get("prompt_version", String.class),
                row.get("rubric_version", String.class),
                row.get(
                        "model_capability_profile_version",
                        String.class
                ),
                row.get("model_fingerprint", String.class),
                row.get("recommendation_policy_version", String.class),
                row.get("source_sha256", String.class),
                row.get("config_fingerprint", String.class),
                nullableInstant(row.get("completed_at"))
        );
    }

    private FindingDetail mapFinding(Row row) {
        Severity severity = requiredEnum(row, "severity", Severity.class);
        String lastAction = row.get("last_review_action", String.class);
        FindingResolution resolution = switch (
                lastAction == null ? "" : lastAction
        ) {
            case "ACCEPT_FINDING" -> FindingResolution.ACCEPTED;
            case "DISMISS_FINDING" -> FindingResolution.DISMISSED;
            default -> FindingResolution.OPEN;
        };
        return new FindingDetail(
                row.get("id", UUID.class),
                row.get("rule_code", String.class),
                severity,
                row.get("source", String.class),
                severity == Severity.CRITICAL,
                jsonNode(row.get("evidence")),
                jsonNode(row.get("details_json")),
                "RULE_" + row.get("rule_code", String.class),
                row.get("verification_status", String.class),
                resolution,
                new RemediationDetail(
                        row.get("remediation_status", String.class),
                        row.get("remediation_reason_code", String.class),
                        row.get("remediation_action_code", String.class),
                        stringList(row.get("remediation_target_fields")),
                        row.get("remediation_guidance", String.class),
                        jsonNode(row.get("remediation_constraints_json")),
                        requiredBoolean(row, "requires_external_fact"),
                        row.get("remediation_source", String.class),
                        row.get(
                                "remediation_validation_status",
                                String.class
                        ),
                        row.get(
                                "remediation_definition_version",
                                String.class
                        )
                )
        );
    }

    private ProviderLimitProfile providerLimits(JsonNode platformProfile) {
        JsonNode source = platformProfile.path("providerLimitProfile");
        if (!source.isObject()) {
            source = platformProfile;
        }
        if (!hasAnyProviderLimit(source)) {
            return ProviderLimitProfile.unbounded();
        }
        return new ProviderLimitProfile(
                text(source, "providerFamily", "PROFILE"),
                text(source, "profileVersion", "provider-limits-profile-v1"),
                integer(source, "titleGraphemeHardMax"),
                integer(source, "descriptionGraphemeHardMax"),
                integer(source, "titleUtf8ByteHardMax"),
                integer(source, "descriptionUtf8ByteHardMax"),
                integer(source, "payloadUtf8ByteHardMax"),
                integer(source, "titleGraphemeSafeMax"),
                integer(source, "descriptionGraphemeSafeMax"),
                integer(source, "payloadFixedUtf8Bytes", 0)
        );
    }

    private static boolean hasAnyProviderLimit(JsonNode source) {
        return source.hasNonNull("titleGraphemeHardMax")
                || source.hasNonNull("descriptionGraphemeHardMax")
                || source.hasNonNull("titleUtf8ByteHardMax")
                || source.hasNonNull("descriptionUtf8ByteHardMax")
                || source.hasNonNull("payloadUtf8ByteHardMax")
                || source.hasNonNull("titleGraphemeSafeMax")
                || source.hasNonNull("descriptionGraphemeSafeMax")
                || source.hasNonNull("payloadFixedUtf8Bytes");
    }

    private JsonNode jsonNode(Object raw) {
        try {
            if (raw == null) {
                return objectMapper.createObjectNode();
            }
            String value = raw instanceof Json json
                    ? json.asString()
                    : String.valueOf(raw);
            return objectMapper.readTree(value);
        } catch (Exception error) {
            throw new IllegalStateException(
                    "Stored Push Quality detail JSON is invalid",
                    error
            );
        }
    }

    static JsonNode mergeDisplayMetrics(
            JsonNode evaluationMetrics,
            JsonNode sourceRowMetrics
    ) {
        if (!evaluationMetrics.isObject() || !sourceRowMetrics.isObject()) {
            throw new IllegalStateException(
                    "Stored Push Quality display metrics are invalid"
            );
        }
        ObjectNode merged = ((ObjectNode) evaluationMetrics).deepCopy();
        for (String key : SEMANTIC_PROJECTION_KEYS) {
            merged.remove(key);
            if (sourceRowMetrics.has(key)) {
                merged.set(key, sourceRowMetrics.get(key).deepCopy());
            }
        }
        return merged;
    }

    private List<String> stringList(Object raw) {
        JsonNode node = jsonNode(raw);
        if (!node.isArray()) {
            throw new IllegalStateException(
                    "Stored Push Quality string list is invalid"
            );
        }
        List<String> values = new ArrayList<>();
        node.forEach(value -> values.add(value.asText()));
        return List.copyOf(values);
    }

    private static ArtifactCoordinate artifactCoordinate(
            UUID projectId,
            String locator
    ) {
        String prefix = "pushquality://projects/" + projectId
                + "/runs/";
        if (locator == null || !locator.startsWith(prefix)) {
            throw new IllegalStateException(
                    "Stored Push Quality content locator is invalid"
            );
        }
        String coordinate = locator.substring(prefix.length());
        if (coordinate.contains("\\")) {
            throw new IllegalStateException(
                    "Stored Push Quality content locator is invalid"
            );
        }
        String[] components = coordinate.split("/", -1);
        if (components.length != 3
                || !"normalized".equals(components[1])) {
            throw new IllegalStateException(
                    "Stored Push Quality content locator is invalid"
            );
        }
        return new ArtifactCoordinate(
                parseUuid(components[0]),
                parseUuid(components[2])
        );
    }

    private static UUID parseUuid(String value) {
        try {
            return UUID.fromString(value);
        } catch (RuntimeException error) {
            throw new IllegalStateException(
                    "Stored Push Quality content locator is invalid"
            );
        }
    }

    private static String text(
            JsonNode node,
            String field,
            String fallback
    ) {
        String value = node.path(field).asText(null);
        return value == null || value.isBlank() ? fallback : value;
    }

    private static Integer integer(JsonNode node, String field) {
        return node.hasNonNull(field) ? node.path(field).intValue() : null;
    }

    private static int integer(
            JsonNode node,
            String field,
            int fallback
    ) {
        return node.hasNonNull(field)
                ? node.path(field).intValue()
                : fallback;
    }

    private static int requiredInt(Row row, String column) {
        return requiredNumber(row, column).intValue();
    }

    private static long requiredLong(Row row, String column) {
        return requiredNumber(row, column).longValue();
    }

    private static Number requiredNumber(Row row, String column) {
        Object value = row.get(column);
        if (value instanceof Number number) {
            return number;
        }
        throw new IllegalStateException(
                "Required Push Quality detail number is missing: " + column
        );
    }

    private static boolean requiredBoolean(Row row, String column) {
        Boolean value = row.get(column, Boolean.class);
        if (value == null) {
            throw new IllegalStateException(
                    "Required Push Quality detail boolean is missing: "
                            + column
            );
        }
        return value;
    }

    private static BigDecimal decimal(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        if (value instanceof Number number) {
            return BigDecimal.valueOf(number.doubleValue());
        }
        throw new IllegalStateException(
                "Stored Push Quality decimal is invalid"
        );
    }

    private static Instant requiredInstant(Row row, String column) {
        Instant value = nullableInstant(row.get(column));
        if (value == null) {
            throw new IllegalStateException(
                    "Required Push Quality detail timestamp is missing: "
                            + column
            );
        }
        return value;
    }

    private static Instant nullableInstant(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Instant instant) {
            return instant;
        }
        if (value instanceof OffsetDateTime offset) {
            return offset.toInstant();
        }
        throw new IllegalStateException(
                "Stored Push Quality timestamp is invalid"
        );
    }

    private static <T extends Enum<T>> T requiredEnum(
            Row row,
            String column,
            Class<T> type
    ) {
        T value = nullableEnum(row.get(column, String.class), type);
        if (value == null) {
            throw new IllegalStateException(
                    "Required Push Quality detail enum is missing: " + column
            );
        }
        return value;
    }

    private static <T extends Enum<T>> T nullableEnum(
            String value,
            Class<T> type
    ) {
        return value == null
                ? null
                : Enum.valueOf(type, value.toUpperCase(Locale.ROOT));
    }

    private static <T> Mono<T> conflict(String code) {
        return Mono.error(new ResponseStatusException(
                HttpStatus.CONFLICT,
                code
        ));
    }

    private static <T> Mono<T> precondition(String code) {
        return Mono.error(new ResponseStatusException(
                HttpStatus.PRECONDITION_FAILED,
                code
        ));
    }

    private static OffsetDateTime timestamp(Instant instant) {
        return instant.atOffset(java.time.ZoneOffset.UTC);
    }

    private static DetailReviewState detailReviewState(String value) {
        return switch (value) {
            case "PENDING" -> DetailReviewState.OPEN;
            case "UNREVIEWED" -> DetailReviewState.NOT_REQUIRED;
            case "APPROVED" -> DetailReviewState.APPROVED;
            case "REJECTED" -> DetailReviewState.REJECTED;
            case "OVERRIDDEN" -> DetailReviewState.OVERRIDDEN;
            default -> throw new IllegalStateException(
                    "Stored Push Quality review state is invalid"
            );
        };
    }

    private record Core(
            UUID runId,
            UUID rowId,
            UUID rowEvaluationId,
            UUID parentRowEvaluationId,
            UUID initialRowEvaluationId,
            UUID latestRowEvaluationId,
            UUID contentArtifactRunId,
            UUID contentArtifactId,
            int revisionNumber,
            EvaluationTrigger trigger,
            RowEvaluationStatus evaluationStatus,
            boolean contributesToBatchVerdict,
            long rowVersion,
            long reviewVersion,
            SemanticCachePolicy semanticCachePolicy,
            CacheStatus cacheStatus,
            UUID semanticExecutionRef,
            int rowNumber,
            String userIdHmac,
            String contentHash,
            String platform,
            String provider,
            String providerProfileVersion,
            ProviderLimitProfile providerLimits,
            SourceState sourceState,
            ContentVisibility storedContentVisibility,
            Verdict systemVerdict,
            Verdict effectiveVerdict,
            BigDecimal qualityScore,
            Severity maxSeverity,
            boolean requiresManualReview,
            SemanticState semanticState,
            String storedReviewState,
            JsonNode persistedDisplayMetrics,
            JsonNode improvementPlan,
            String profileVersion,
            String ruleVersion,
            String promptVersion,
            String rubricVersion,
            String modelCapabilityProfileVersion,
            String modelFingerprint,
            String recommendationPolicyVersion,
            String sourceSha256,
            String configFingerprint,
            Instant evaluatedAt
    ) {

        RowDetailSnapshot snapshot(
                List<FindingDetail> findings,
                List<RevisionSummary> history,
                List<SemanticStageDetail> semanticStages
        ) {
            return new RowDetailSnapshot(
                    runId,
                    rowId,
                    rowEvaluationId,
                    parentRowEvaluationId,
                    initialRowEvaluationId,
                    latestRowEvaluationId,
                    contentArtifactRunId,
                    contentArtifactId,
                    revisionNumber,
                    trigger,
                    evaluationStatus,
                    contributesToBatchVerdict,
                    rowVersion,
                    reviewVersion,
                    semanticCachePolicy,
                    cacheStatus,
                    semanticExecutionRef,
                    rowNumber,
                    userIdHmac,
                    contentHash,
                    platform,
                    provider,
                    providerProfileVersion,
                    providerLimits,
                    sourceState,
                    storedContentVisibility,
                    systemVerdict,
                    effectiveVerdict,
                    qualityScore,
                    maxSeverity,
                    requiresManualReview,
                    semanticState,
                    semanticStages,
                    storedReviewState,
                    persistedDisplayMetrics,
                    improvementPlan,
                    profileVersion,
                    ruleVersion,
                    promptVersion,
                    rubricVersion,
                    modelCapabilityProfileVersion,
                    modelFingerprint,
                    recommendationPolicyVersion,
                    sourceSha256,
                    configFingerprint,
                    evaluatedAt,
                    findings,
                    history
            );
        }
    }

    private record ArtifactCoordinate(UUID runId, UUID artifactId) {
    }

    record StageEvaluatorMetadata(
            String itemRef,
            String evaluatorCode,
            UUID evaluatorVersionId,
            Integer evaluatorVersion,
            String evaluatorPromptVersion
    ) {
        private static final StageEvaluatorMetadata EMPTY =
                new StageEvaluatorMetadata(null, null, null, null, null);

        private static StageEvaluatorMetadata itemOnly(String itemRef) {
            return new StageEvaluatorMetadata(
                    itemRef,
                    null,
                    null,
                    null,
                    null
            );
        }
    }

    private record ReviewLocked(
            Verdict systemVerdict,
            RowEvaluationStatus status,
            RunStatus runStatus,
            boolean contributesToBatchVerdict,
            Severity maxSeverity,
            Verdict effectiveVerdict,
            long reviewVersion,
            boolean hasCritical,
            boolean findingMatches
    ) {
    }
}
