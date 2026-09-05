package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.svedentsov.qa.pushquality.application.PushEvaluationPorts.StoredArtifact;
import com.svedentsov.qa.pushquality.application.PushExportPorts.ExportRepository;
import com.svedentsov.qa.pushquality.application.PushExportPorts.ExportSourceUnavailableException;
import com.svedentsov.qa.pushquality.application.PushMetricQueryPort;
import com.svedentsov.qa.pushquality.application.PushQualityAuditPort;
import com.svedentsov.qa.pushquality.application.PushQualityAuditReceiptBoundary;
import com.svedentsov.qa.pushquality.application.port.audit.PushExportAuditPort;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.InputSchemaSnapshot;
import com.svedentsov.qa.pushquality.domain.PushExportContracts.*;
import com.svedentsov.qa.pushquality.domain.PushDecisionPolicyRuntimeContracts
    .BatchDecisionProvenance;
import com.svedentsov.qa.pushquality.domain.PushDecisionPolicyRuntimeContracts
    .RowDecisionProvenance;
import com.svedentsov.qa.pushquality.domain.PushMetricContracts.SnapshotSelection;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.*;

import static com.svedentsov.qa.pushquality.domain.PushExportContracts.CORRECTED_CSV_SCHEMA_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushExportContracts.FORMULA_ESCAPE_VERSION;
import static com.svedentsov.qa.pushquality.domain.PushExportContracts.MANIFEST_SCHEMA_VERSION;

@Repository
public class PostgresPushExportRepository implements ExportRepository {

    private static final int MAX_CORRECTED_SELECTIONS = 100_000;
    private static final String JOB_COLUMNS = """
        id, project_id, run_id, requested_by, export_type, status,
        selection_fingerprint, report_fingerprint, artifact_locator,
        artifact_sha256, artifact_bytes, row_count, download_token_hash,
        idempotency_key_hash, failure_code, manifest_metadata_json,
        attempt_count, lease_owner, lease_token, lease_expires_at,
        created_at, completed_at, expires_at
        """;
    private static final String EFFECTIVE_JOB_COLUMNS = """
        job.id, job.project_id, job.run_id, job.requested_by,
        job.export_type,
        CASE
            WHEN job.status IN ('QUEUED', 'RUNNING', 'COMPLETED')
             AND (
                 run.effective_source_state <> 'AVAILABLE'
                 OR (
                     job.status = 'COMPLETED'
                     AND job.expires_at <= run.observed_at
                 )
             )
            THEN 'EXPIRED'
            ELSE job.status
        END AS status,
        job.selection_fingerprint, job.report_fingerprint,
        job.artifact_locator, job.artifact_sha256, job.artifact_bytes,
        job.row_count, job.download_token_hash, job.idempotency_key_hash,
        job.failure_code, job.manifest_metadata_json, job.attempt_count,
        job.lease_owner, job.lease_token, job.lease_expires_at,
        job.created_at, job.completed_at, job.expires_at
        """;
    private static final String ROW_QUERY = """
        SELECT r.row_id AS id, r.origin_row_id,
               r.initial_row_evaluation_id,
               r.row_number, r.user_id_hmac, r.content_hash, r.system_verdict,
               r.effective_verdict, r.quality_score, r.max_severity,
               r.cluster_id, r.requires_human_review,
               r.profile_version, r.rule_version,
               r.model_capability_profile_version, r.model_fingerprint,
               (
                   SELECT jsonb_agg(
                              evaluator_result.value
                              || jsonb_build_object(
                                  'evaluatorName', definition.label,
                                  'evaluatorDescription',
                                      definition.description
                              )
                              ORDER BY evaluator_result.ordinality
                          )
                     FROM jsonb_array_elements(
                              COALESCE(
                                  r.display_metrics_json
                                      -> 'evaluatorResults',
                                  '[]'::jsonb
                              )
                          ) WITH ORDINALITY evaluator_result(value, ordinality)
                     LEFT JOIN push_evaluator_template_definitions definition
                       ON definition.evaluator_code =
                          evaluator_result.value ->> 'evaluatorCode'
               ) AS evaluator_results,
               r.display_metrics_json -> 'decisionPolicyOutcome'
                   AS decision_policy_outcome,
               COALESCE((
                   SELECT jsonb_agg(x.rule_code ORDER BY x.rule_code)
                     FROM (
                         SELECT DISTINCT f.rule_code
                           FROM push_evaluation_findings f
                          WHERE f.row_evaluation_id = r.row_evaluation_id
                     ) x
               ), '[]'::jsonb) AS issue_codes,
               COALESCE((
                   SELECT jsonb_agg(f.evidence ORDER BY f.rule_code, f.id)
                     FROM push_evaluation_findings f
                    WHERE f.row_evaluation_id = r.row_evaluation_id
               ), '[]'::jsonb) AS evidence,
               '[]'::jsonb AS claim_types
          FROM push_quality_product_row_snapshots_v1(
                   :projectId,
                   :runId,
                   :reviewCutoff
               ) r
         WHERE r.run_status = 'COMPLETED'
           AND r.effective_source_state = 'AVAILABLE'
         ORDER BY r.row_number
        """;

    private static final String EVALUATOR_RESULT_ROW_QUERY = """
        WITH scoped_run AS (
            SELECT run.project_id,
                   run.id,
                   run.profile_version,
                   run.input_snapshot_json #> ARRAY[
                       'profileRuntime',
                       'evaluatorPublication',
                       'bindings'
                   ] AS bindings
              FROM push_quality_product_runs_v1 run
              LEFT JOIN push_evaluation_jobs job
                ON job.project_id = run.project_id
               AND job.run_id = run.id
             WHERE run.project_id = :projectId
               AND run.id = :runId
               AND (
                   run.status = 'COMPLETED'
                   OR (
                       run.status = 'EVALUATING'
                       AND job.status = 'PAUSED'
                   )
               )
               AND run.effective_source_state = 'AVAILABLE'
        ),
        evaluator_bindings AS (
            SELECT binding.ordinality::integer AS binding_ordinal,
                   binding.value AS binding,
                   binding.value ->> 'evaluatorCode' AS evaluator_code,
                   binding.value ->> 'familyCode' AS family_code
              FROM scoped_run run
              CROSS JOIN LATERAL jsonb_array_elements(
                  COALESCE(run.bindings, '[]'::jsonb)
              ) WITH ORDINALITY binding(value, ordinality)
        )
        SELECT source_row.id,
               source_row.row_number,
               source_row.user_id_hmac,
               source_row.content_hash,
               COALESCE(
                   progress_evaluation.status::text,
                   NULLIF(source_row.semantic_state::text, 'NOT_REQUESTED'),
                   'NOT_STARTED'
               ) AS row_status,
               source_row.effective_verdict,
               source_row.quality_score,
               jsonb_agg(
                   jsonb_build_object(
                       'evaluatorCode', binding.evaluator_code,
                       'evaluatorName', COALESCE(
                           definition.label,
                           binding.evaluator_code
                       ),
                       'evaluatorDescription', definition.description,
                       'familyCode', binding.family_code,
                       'taskType', binding.binding ->> 'taskType',
                       'evaluatorVersionId',
                           binding.binding ->> 'evaluatorVersionId',
                       'evaluatorVersion',
                           binding.binding -> 'evaluatorVersion',
                       'resultSchemaVersion',
                           binding.binding ->> 'resultSchemaVersion',
                       'status', 'NOT_CALCULATED',
                       'executionStatus', 'NOT_STARTED',
                       'reason', 'Проверка не запускалась'
                   ) || COALESCE(evaluator_result.value, '{}'::jsonb)
                   ORDER BY binding.binding_ordinal
               ) AS evaluator_results
          FROM scoped_run run
          JOIN push_evaluation_rows source_row
            ON source_row.project_id = run.project_id
           AND source_row.run_id = run.id
          JOIN evaluator_bindings binding ON TRUE
          LEFT JOIN LATERAL (
              SELECT candidate.id, candidate.status
                FROM push_row_evaluations candidate
               WHERE candidate.project_id = source_row.project_id
                 AND candidate.source_run_id = source_row.run_id
                 AND candidate.source_row_id = source_row.id
               ORDER BY candidate.revision_number DESC,
                        candidate.created_at DESC,
                        candidate.id DESC
               LIMIT 1
          ) progress_evaluation ON TRUE
          LEFT JOIN LATERAL (
              SELECT candidate.value
                FROM (
                    SELECT live.value, 0 AS priority
                      FROM jsonb_array_elements(COALESCE(
                           source_row.display_metrics_json
                               -> 'liveEvaluatorResults',
                           '[]'::jsonb
                      )) live(value)
                    UNION ALL
                    SELECT canonical.value, 1 AS priority
                      FROM jsonb_array_elements(COALESCE(
                           source_row.display_metrics_json
                               -> 'evaluatorResults',
                           '[]'::jsonb
                      )) canonical(value)
                ) candidate
               WHERE candidate.value ->> 'evaluatorCode'
                   = binding.evaluator_code
               ORDER BY candidate.priority
               LIMIT 1
          ) evaluator_result ON TRUE
          LEFT JOIN push_evaluator_template_definitions definition
            ON definition.evaluator_code = binding.evaluator_code
         WHERE source_row.source_state = 'AVAILABLE'
           /* ROW_FILTER */
         GROUP BY source_row.id,
                  source_row.row_number,
                  source_row.user_id_hmac,
                  source_row.content_hash,
                  source_row.semantic_state,
                  source_row.effective_verdict,
                  source_row.quality_score,
                  progress_evaluation.status
         ORDER BY source_row.row_number
        """;

    private final DatabaseClient database;
    private final TransactionalOperator transactions;
    private final ObjectMapper objectMapper;
    private final PushExportAuditPort audit;
    private final PushQualityAuditReceiptBoundary auditReceipts;
    private final PushMetricQueryPort metricQueries;

    public PostgresPushExportRepository(
        DatabaseClient database,
        ReactiveTransactionManager transactionManager,
        ObjectMapper objectMapper,
        PushQualityAuditPort audit,
        PushQualityAuditReceiptBoundary auditReceipts,
        PushMetricQueryPort metricQueries
    ) {
        this.database = database;
        this.transactions = TransactionalOperator.create(transactionManager);
        this.objectMapper = objectMapper;
        this.audit = audit;
        this.auditReceipts = auditReceipts;
        this.metricQueries = metricQueries;
    }

    @Override
    public Mono<Instant> databaseTime() {
        return database.sql("SELECT clock_timestamp() AS database_time")
            .map((row, metadata) -> instant(row.get("database_time")))
            .one();
    }

    @Override
    public Mono<ExportRunContext> findCompletedRun(UUID runId) {
        return database.sql("""
                SELECT run.project_id, run.id, run.source_sha256,
                       run.effective_source_state AS source_state,
                       run.column_mapping_json, run.decision_version,
                       run.total_rows, run.profile_version,
                       run.config_fingerprint,
                       run.input_snapshot_json #>>
                           '{profileRuntime,scorePolicy,decisionPolicy,definition,schemaVersion}'
                           AS decision_policy_version,
                       run.input_snapshot_json #>>
                           '{profileRuntime,scorePolicy,decisionPolicy,policyDigest}'
                           AS decision_policy_digest,
                       run.input_snapshot_json #>>
                           '{profileRuntime,scorePolicy,decisionPolicy,snapshotVersion}'
                           AS decision_policy_snapshot_version,
                       (
                           SELECT event.metadata_json ->
                                      'decisionPolicyOutcome'
                             FROM push_evaluation_state_events event
                            WHERE event.project_id = run.project_id
                              AND event.run_id = run.id
                              AND event.reason_code = 'BATCH_AGGREGATED'
                            ORDER BY event.sequence_number DESC
                            LIMIT 1
                       ) AS batch_decision_policy_outcome
                  FROM push_quality_product_runs_v1 run
                 WHERE run.id = :runId
                   AND run.status = 'COMPLETED'
                   AND run.completed_at IS NOT NULL
                """)
            .bind("runId", runId)
            .map((row, metadata) -> exportRunContext(row, true))
            .one();
    }

    @Override
    public Mono<ExportRunContext> findReportableRun(UUID runId) {
        return database.sql("""
                SELECT run.project_id, run.id, run.status AS run_status,
                       run.source_sha256,
                       run.effective_source_state AS source_state,
                       run.column_mapping_json, run.decision_version,
                       run.total_rows, run.profile_version,
                       run.config_fingerprint,
                       run.input_snapshot_json #>>
                           '{profileRuntime,scorePolicy,decisionPolicy,definition,schemaVersion}'
                           AS decision_policy_version,
                       run.input_snapshot_json #>>
                           '{profileRuntime,scorePolicy,decisionPolicy,policyDigest}'
                           AS decision_policy_digest,
                       run.input_snapshot_json #>>
                           '{profileRuntime,scorePolicy,decisionPolicy,snapshotVersion}'
                           AS decision_policy_snapshot_version,
                       (
                           SELECT event.metadata_json ->
                                      'decisionPolicyOutcome'
                             FROM push_evaluation_state_events event
                            WHERE event.project_id = run.project_id
                              AND event.run_id = run.id
                              AND event.reason_code = 'BATCH_AGGREGATED'
                            ORDER BY event.sequence_number DESC
                            LIMIT 1
                       ) AS batch_decision_policy_outcome
                  FROM push_quality_product_runs_v1 run
                  LEFT JOIN push_evaluation_jobs job
                    ON job.project_id = run.project_id
                   AND job.run_id = run.id
                 WHERE run.id = :runId
                   AND (
                       run.status = 'COMPLETED'
                       OR (
                           run.status = 'EVALUATING'
                           AND job.status = 'PAUSED'
                       )
                   )
                """)
            .bind("runId", runId)
            .map((row, metadata) -> exportRunContext(
                row,
                "COMPLETED".equals(row.get("run_status", String.class))
            ))
            .one();
    }

    @Override
    public Mono<List<ExportRow>> loadRowPage(
        UUID projectId,
        UUID runId,
        int afterRowNumber,
        int limit
    ) {
        if (afterRowNumber < 0 || limit < 1 || limit > 500) {
            return Mono.error(new IllegalArgumentException(
                "Export row page boundary is invalid"
            ));
        }
        String pageQuery = ROW_QUERY.replace(
            "ORDER BY r.row_number",
            "AND r.row_number > :afterRowNumber "
                + "ORDER BY r.row_number LIMIT :limit"
        );
        return database.sql(pageQuery)
            .bind("projectId", projectId)
            .bind("runId", runId)
            .bindNull("reviewCutoff", OffsetDateTime.class)
            .bind("afterRowNumber", afterRowNumber)
            .bind("limit", limit)
            .map((row, metadata) -> mapExportRow(row))
            .all()
            .collectList();
    }

    @Override
    public Mono<List<ExportRow>> loadRowPage(
        SnapshotSelection selection,
        int afterRowNumber,
        int limit
    ) {
        return metricQueries.findRowIds(
                selection,
                afterRowNumber,
                limit
            )
            .flatMap(rowIds -> {
                if (rowIds.isEmpty()) {
                    return Mono.just(List.of());
                }
                String query = ROW_QUERY.replace(
                    "ORDER BY r.row_number",
                    """
                        AND r.row_id = ANY(:rowIds)
                        ORDER BY r.row_number
                        """
                );
                query = query.replace(
                    "WHERE f.row_evaluation_id = r.row_evaluation_id",
                    """
                        WHERE f.row_evaluation_id = r.row_evaluation_id
                          AND f.created_at <= :dataWatermark
                        """
                );
                return database.sql(query)
                    .bind("projectId", selection.projectId())
                    .bind("runId", selection.runId())
                    .bind(
                        "reviewCutoff",
                        timestamp(selection.reviewCutoff())
                    )
                    .bind(
                        "dataWatermark",
                        timestamp(selection.dataWatermark())
                    )
                    .bind(
                        "rowIds",
                        rowIds.toArray(UUID[]::new)
                    )
                    .map((row, metadata) -> mapExportRow(row))
                    .all()
                    .collectList();
            });
    }

    @Override
    public Mono<List<EvaluatorExportRow>> loadEvaluatorResultRowPage(
        UUID projectId,
        UUID runId,
        int afterRowNumber,
        int limit
    ) {
        validateEvaluatorResultPage(afterRowNumber, limit);
        String query = EVALUATOR_RESULT_ROW_QUERY.replace(
            "/* ROW_FILTER */",
            "AND source_row.row_number > :afterRowNumber"
        ).replace(
            "ORDER BY source_row.row_number",
            "ORDER BY source_row.row_number LIMIT :limit"
        );
        return database.sql(query)
            .bind("projectId", projectId)
            .bind("runId", runId)
            .bind("afterRowNumber", afterRowNumber)
            .bind("limit", limit)
            .map((row, metadata) -> mapEvaluatorExportRow(row))
            .all()
            .collectList();
    }

    @Override
    public Mono<List<EvaluatorExportRow>> loadEvaluatorResultRowPage(
        SnapshotSelection selection,
        int afterRowNumber,
        int limit
    ) {
        validateEvaluatorResultPage(afterRowNumber, limit);
        return metricQueries.findRowIds(selection, afterRowNumber, limit)
            .flatMap(rowIds -> {
                if (rowIds.isEmpty()) {
                    return Mono.just(List.of());
                }
                String query = EVALUATOR_RESULT_ROW_QUERY.replace(
                    "/* ROW_FILTER */",
                    "AND source_row.id = ANY(:rowIds)"
                );
                return database.sql(query)
                    .bind("projectId", selection.projectId())
                    .bind("runId", selection.runId())
                    .bind("rowIds", rowIds.toArray(UUID[]::new))
                    .map((row, metadata) -> mapEvaluatorExportRow(row))
                    .all()
                    .collectList();
            });
    }

    @Override
    public Mono<List<CorrectedSelection>> validateCorrectedSelections(
        ExportRunContext context,
        List<ExportSelection> selections
    ) {
        List<ExportSelection> requested = validateSelectionSet(selections);
        UUID[] rowIds = requested.stream()
            .map(ExportSelection::rowId)
            .toArray(UUID[]::new);
        UUID[] evaluationIds = requested.stream()
            .map(ExportSelection::rowEvaluationId)
            .toArray(UUID[]::new);
        return database.sql("""
                WITH requested AS (
                    SELECT row_id, row_evaluation_id, logical_order
                      FROM unnest(
                          CAST(:rowIds AS uuid[]),
                          CAST(:evaluationIds AS uuid[])
                      ) WITH ORDINALITY
                        AS selected(
                            row_id,
                            row_evaluation_id,
                            logical_order
                        )
                )
                SELECT r.id AS row_id, r.origin_row_id, r.row_number,
                       e.id AS row_evaluation_id, e.content_revision_id,
                       e.system_verdict, e.quality_score, e.max_severity,
                       e.profile_version, e.rule_version,
                       e.model_capability_profile_version,
                       e.model_fingerprint,
                       c.content_hash, c.artifact_locator,
                       requested.logical_order,
                       COALESCE((
                           SELECT jsonb_agg(x.rule_code ORDER BY x.rule_code)
                             FROM (
                                 SELECT DISTINCT f.rule_code
                                   FROM push_evaluation_findings f
                                  WHERE f.row_evaluation_id = e.id
                             ) x
                       ), '[]'::jsonb) AS issue_codes
                  FROM requested
                  JOIN push_evaluation_rows r
                    ON r.id = requested.row_id
                   AND r.project_id = :projectId
                   AND r.run_id = :runId
                  JOIN push_quality_product_runs_v1 run
                    ON run.id = r.run_id
                   AND run.project_id = r.project_id
                   AND run.status = 'COMPLETED'
                   AND run.effective_source_state = 'AVAILABLE'
                  JOIN push_row_evaluations e
                    ON e.id = requested.row_evaluation_id
                   AND e.project_id = r.project_id
                   AND e.source_run_id = r.run_id
                   AND e.source_row_id = r.id
                   AND e.origin_row_id = r.origin_row_id
                  JOIN push_content_revisions c
                    ON c.id = e.content_revision_id
                   AND c.project_id = r.project_id
                   AND c.origin_row_id = r.origin_row_id
                 WHERE e.status = 'COMPLETED'
                   AND e.trigger = 'EDITED_CONTENT'
                   AND NOT e.contributes_to_batch_verdict
                   AND c.content_visibility = 'AVAILABLE'
                 ORDER BY requested.logical_order
                """)
            .bind("rowIds", rowIds)
            .bind("evaluationIds", evaluationIds)
            .bind("projectId", context.projectId())
            .bind("runId", context.runId())
            .map((row, metadata) -> new CorrectedSelection(
                row.get("row_id", UUID.class),
                row.get("origin_row_id", UUID.class),
                row.get("row_evaluation_id", UUID.class),
                row.get("content_revision_id", UUID.class),
                artifactId(
                    context,
                    row.get(
                        "artifact_locator",
                        String.class
                    )
                ),
                number(row.get("row_number")),
                row.get("content_hash", String.class),
                row.get("system_verdict", String.class),
                decimal(row.get("quality_score")),
                row.get("max_severity", String.class),
                strings(row.get("issue_codes")),
                number(row.get("profile_version")),
                row.get("rule_version", String.class),
                row.get(
                    "model_capability_profile_version",
                    String.class
                ),
                row.get("model_fingerprint", String.class)
            ))
            .all()
            .collectList()
            .flatMap(validated -> {
                if (validated.size() == requested.size()) {
                    return Mono.just(validated);
                }
                return findCompletedRun(context.runId())
                    .flatMap(current -> current.sourceAvailable()
                        ? Mono.<List<CorrectedSelection>>error(
                        new IllegalArgumentException(
                            "Corrected export requires "
                            + "an explicit completed "
                            + "EDITED_CONTENT revision"
                        )
                    )
                        : Mono.error(
                        new ExportSourceUnavailableException()
                    ))
                    .switchIfEmpty(Mono.error(
                        new ExportSourceUnavailableException()
                    ));
            });
    }

    @Override
    public Mono<ExportJob> createOrReplay(
        ExportJob draft,
        List<CorrectedSelection> selections,
        long operationGeneration
    ) {
        if (operationGeneration < 0L
            || operationGeneration > 999_999_999L) {
            return Mono.error(new IllegalArgumentException(
                "Export operation generation is invalid"
            ));
        }
        Mono<ExportJob> work = insertJob(draft, operationGeneration)
            .flatMap(result -> {
                if (!result.sourceAvailable()) {
                    return Mono.error(
                        new ExportSourceUnavailableException()
                    );
                }
                ExportJob canonical = withCreatedAt(
                    draft,
                    result.createdAt()
                );
                if (result.inserted()) {
                    return insertSelections(canonical.id(), selections)
                        .then(auditReceipts
                            .registerInCurrentTransaction(
                                PushQualityAuditReceiptBoundary
                                    .Event.EXPORT_REQUESTED,
                                canonical.id(),
                                canonical.createdAt()
                            ))
                        .then(audit.exportRequested(
                            new PushQualityAuditPort.ExportRequested(
                                canonical.projectId(),
                                canonical.runId(),
                                canonical.id(),
                                canonical.createdAt(),
                                canonical.type(),
                                selections.size(),
                                canonical.selectionFingerprint(),
                                "CURRENT_RUN_PROJECTION",
                                "ALL_ROWS"
                            )
                        ))
                        .then(findById(canonical.id()));
                }
                return findReplay(canonical, operationGeneration)
                    .switchIfEmpty(Mono.error(
                        new IllegalArgumentException(
                            "Idempotency-Key was reused with "
                                + "another export operation"
                        )
                    ))
                    .flatMap(existing -> replayMatches(
                        existing,
                        canonical
                    )
                        ? Mono.just(existing)
                        : Mono.error(
                        new IllegalArgumentException(
                            "Idempotency-Key was reused "
                            + "with another "
                            + "export request"
                        )
                    ));
            });
        return transactions.transactional(work);
    }

    @Override
    public Mono<ExportJob> findById(UUID exportId) {
        return database.sql("SELECT " + EFFECTIVE_JOB_COLUMNS
                + " FROM push_evaluation_exports job"
                + " JOIN push_quality_product_runs_v1 run"
                + " ON run.id = job.run_id"
                + " AND run.project_id = job.project_id"
                + " WHERE job.id = :exportId")
            .bind("exportId", exportId)
            .map((row, metadata) -> job(row))
            .one();
    }

    @Override
    public Mono<ExportJob> findByIdempotency(
        UUID projectId,
        String requestedBy,
        String idempotencyKeyHash
    ) {
        return database.sql("SELECT " + EFFECTIVE_JOB_COLUMNS
                + " FROM push_evaluation_exports job"
                + " JOIN push_quality_product_runs_v1 run"
                + " ON run.id = job.run_id"
                + " AND run.project_id = job.project_id"
                + " WHERE job.project_id = :projectId"
                + " AND job.requested_by = :requestedBy"
                + " AND job.idempotency_key_hash = :idempotencyKeyHash")
            .bind("projectId", projectId)
            .bind("requestedBy", requestedBy)
            .bind("idempotencyKeyHash", idempotencyKeyHash)
            .map((row, metadata) -> job(row))
            .one();
    }

    @Override
    public Mono<List<ExportSelection>> loadSelections(UUID exportId) {
        return database.sql("""
                SELECT e.source_row_id AS row_id, s.row_evaluation_id
                  FROM push_evaluation_export_selections s
                  JOIN push_row_evaluations e
                    ON e.id = s.row_evaluation_id
                 WHERE s.export_id = :exportId
                 ORDER BY s.logical_order
                """)
            .bind("exportId", exportId)
            .map((row, metadata) -> new ExportSelection(
                row.get("row_id", UUID.class),
                row.get("row_evaluation_id", UUID.class)
            ))
            .all()
            .collectList();
    }

    @Override
    public Mono<List<ExportJob>> findExpiredCompleted(Instant now, int limit) {
        int boundedLimit = Math.max(1, Math.min(1_000, limit));
        return database.sql("SELECT " + JOB_COLUMNS
                + " FROM push_evaluation_exports"
                + " WHERE status = 'COMPLETED'"
                + " AND expires_at <= statement_timestamp()"
                + " ORDER BY expires_at, id"
                + " LIMIT " + boundedLimit)
            .map((row, metadata) -> job(row))
            .all()
            .collectList();
    }

    @Override
    public Mono<Boolean> markExpired(UUID exportId, Instant occurredAt) {
        return database.sql("""
                UPDATE push_evaluation_exports
                   SET status = 'EXPIRED',
                       updated_at = clock_timestamp()
                 WHERE id = :exportId
                   AND status = 'COMPLETED'
                   AND expires_at <= statement_timestamp()
                """)
            .bind("exportId", exportId)
            .fetch()
            .rowsUpdated()
            .map(updated -> updated == 1);
    }

    @Override
    public Mono<Boolean> renewLease(
        ClaimedExport claimed,
        Instant now,
        Duration leaseDuration
    ) {
        long leaseMillis = positiveDurationMillis(
            leaseDuration,
            "leaseDuration"
        );
        return database.sql("""
                WITH db_time AS MATERIALIZED (
                    SELECT clock_timestamp() AS occurred_at
                )
                UPDATE push_evaluation_exports
                   SET lease_expires_at = GREATEST(
                           lease_expires_at,
                           db_time.occurred_at
                               + (:leaseMillis
                                   * interval '1 millisecond')
                       ),
                       updated_at = GREATEST(
                           updated_at,
                           db_time.occurred_at
                       )
                  FROM db_time
                 WHERE id = :id
                   AND status = 'RUNNING'
                   AND lease_owner = :leaseOwner
                   AND lease_token = :leaseToken
                   AND lease_expires_at > db_time.occurred_at
                """)
            .bind("leaseMillis", leaseMillis)
            .bind("id", claimed.job().id())
            .bind("leaseOwner", claimed.leaseOwner())
            .bind("leaseToken", claimed.leaseToken())
            .fetch()
            .rowsUpdated()
            .map(updated -> updated == 1);
    }

    @Override
    public Mono<com.svedentsov.qa.pushquality.application
        .PushWorkerLeaseMetricsPort.QueueSnapshot> queueSnapshot() {
        return database.sql("""
                WITH observed AS MATERIALIZED (
                    SELECT clock_timestamp() AS now
                ), eligible AS (
                    SELECT CASE
                               WHEN status = 'RUNNING'
                                   THEN lease_expires_at
                               ELSE GREATEST(created_at, next_attempt_at)
                           END AS ready_at
                      FROM push_evaluation_exports
                      CROSS JOIN observed
                     WHERE (
                             status = 'QUEUED'
                             AND next_attempt_at <= observed.now
                           )
                        OR (
                             status = 'RUNNING'
                             AND lease_expires_at <= observed.now
                           )
                )
                SELECT COUNT(eligible.ready_at) AS queue_depth,
                       COALESCE(
                           GREATEST(
                               0,
                               EXTRACT(EPOCH FROM (
                                   observed.now - MIN(eligible.ready_at)
                               ))
                           ),
                           0
                       ) AS oldest_ready_age_seconds,
                       observed.now AS observed_at
                  FROM observed
                  LEFT JOIN eligible ON TRUE
                 GROUP BY observed.now
                """)
            .map((row, metadata) ->
                PostgresPushWorkerQueueSnapshotMapper.map(row))
            .one();
    }

    @Override
    public Mono<ClaimedExport> claimNext(
        String leaseOwner,
        Instant now,
        Duration leaseDuration
    ) {
        UUID leaseToken = UUID.randomUUID();
        long leaseMillis = positiveDurationMillis(
            leaseDuration,
            "leaseDuration"
        );
        return database.sql("""
                WITH db_time AS MATERIALIZED (
                    SELECT clock_timestamp() AS occurred_at
                ),
                candidate AS MATERIALIZED (
                    SELECT job.id,
                           job.lease_token AS abandoned_artifact_id
                      FROM push_evaluation_exports job
                      CROSS JOIN db_time
                     WHERE (
                             job.status = 'QUEUED'
                             AND job.next_attempt_at
                                 <= db_time.occurred_at
                           )
                        OR (
                             job.status = 'RUNNING'
                             AND job.lease_expires_at
                                 <= db_time.occurred_at
                           )
                     ORDER BY job.next_attempt_at,
                              job.created_at,
                              job.id
                     FOR UPDATE OF job SKIP LOCKED
                     LIMIT 1
                )
                UPDATE push_evaluation_exports job
                   SET status = 'RUNNING',
                       lease_owner = :leaseOwner,
                       lease_token = :leaseToken,
                       lease_expires_at = db_time.occurred_at
                           + (:leaseMillis * interval '1 millisecond'),
                       attempt_count = attempt_count + 1,
                       failure_code = NULL,
                       updated_at = db_time.occurred_at
                  FROM candidate, db_time
                 WHERE job.id = candidate.id
                RETURNING %s, candidate.abandoned_artifact_id
                """.formatted(prefixedColumns("job")))
            .bind("leaseOwner", leaseOwner)
            .bind("leaseToken", leaseToken)
            .bind("leaseMillis", leaseMillis)
            .map((row, metadata) -> {
                ExportJob claimed = job(row);
                return new ClaimedExport(
                    claimed,
                    claimed.leaseOwner(),
                    claimed.leaseToken(),
                    row.get("abandoned_artifact_id", UUID.class)
                );
            })
            .one();
    }

    @Override
    public Mono<Boolean> complete(
        ClaimedExport claimed,
        StoredArtifact artifact,
        String reportFingerprint,
        int rowCount,
        Map<String, Object> manifestMetadata,
        Instant completedAt,
        Instant expiresAt
    ) {
        long retentionMillis = boundedDurationBetweenMillis(
            completedAt,
            expiresAt,
            Duration.ofHours(24),
            "export artifact retention"
        );
        Mono<Boolean> work = database.sql("""
                WITH db_time AS MATERIALIZED (
                    SELECT clock_timestamp() AS occurred_at
                )
                UPDATE push_evaluation_exports job
                   SET status = 'COMPLETED',
                       report_fingerprint = :reportFingerprint,
                       artifact_locator = :artifactLocator,
                       artifact_sha256 = :artifactSha256,
                       artifact_bytes = :artifactBytes,
                       row_count = :rowCount,
                       manifest_metadata_json = CAST(:manifestMetadata AS jsonb),
                       completed_at = db_time.occurred_at,
                       expires_at = db_time.occurred_at
                           + (
                               :retentionMillis
                               * interval '1 millisecond'
                           ),
                       retention_policy_version =
                           'push-retention-v1',
                       metadata_expires_at = db_time.occurred_at
                           + interval '365 days',
                       lease_owner = NULL,
                       lease_token = NULL,
                       lease_expires_at = NULL,
                       failure_code = NULL,
                       updated_at = db_time.occurred_at
                  FROM push_quality_product_runs_v1 run, db_time
                 WHERE job.id = :id
                   AND job.status = 'RUNNING'
                   AND job.lease_owner = :leaseOwner
                   AND job.lease_token = :leaseToken
                   AND job.lease_expires_at > db_time.occurred_at
                   AND run.id = job.run_id
                   AND run.project_id = job.project_id
                   AND run.status = 'COMPLETED'
                   AND run.effective_source_state = 'AVAILABLE'
                RETURNING job.completed_at
                """)
            .bind("reportFingerprint", reportFingerprint)
            .bind("artifactLocator", artifact.locator())
            .bind("artifactSha256", artifact.plaintextSha256())
            .bind("artifactBytes", artifact.plaintextBytes())
            .bind("rowCount", rowCount)
            .bind("manifestMetadata", json(manifestMetadata))
            .bind("retentionMillis", retentionMillis)
            .bind("id", claimed.job().id())
            .bind("leaseOwner", claimed.leaseOwner())
            .bind("leaseToken", claimed.leaseToken())
            .map((row, metadata) -> instant(row.get("completed_at")))
            .one()
            .flatMap(canonicalCompletedAt ->
                auditReceipts.registerInCurrentTransaction(
                    PushQualityAuditReceiptBoundary.Event
                        .EXPORT_COMPLETED,
                    claimed.job().id(),
                    canonicalCompletedAt
                ).then(audit.exportCompleted(
                    new PushQualityAuditPort.ExportCompleted(
                        claimed.job().projectId(),
                        claimed.job().runId(),
                        claimed.job().id(),
                        canonicalCompletedAt,
                        new PushQualityAuditPort.Worker(
                            claimed.job().requestedBy()
                        ),
                        claimed.job().type(),
                        reportFingerprint,
                        rowCount,
                        MANIFEST_SCHEMA_VERSION,
                        CORRECTED_CSV_SCHEMA_VERSION,
                        FORMULA_ESCAPE_VERSION
                    )
                )).thenReturn(true)
            )
            .defaultIfEmpty(false);
        return transactions.transactional(work);
    }

    @Override
    public Mono<Boolean> retry(
        ClaimedExport claimed,
        String failureCode,
        Instant nextAttemptAt,
        Instant occurredAt
    ) {
        long retryDelayMillis = boundedDurationBetweenMillis(
            occurredAt,
            nextAttemptAt,
            Duration.ofHours(24),
            "export retry delay"
        );
        return database.sql("""
                WITH db_time AS MATERIALIZED (
                    SELECT clock_timestamp() AS occurred_at
                )
                UPDATE push_evaluation_exports
                   SET status = 'QUEUED',
                       failure_code = :failureCode,
                       next_attempt_at = db_time.occurred_at
                           + (
                               :retryDelayMillis
                               * interval '1 millisecond'
                           ),
                       lease_owner = NULL,
                       lease_token = NULL,
                       lease_expires_at = NULL,
                       updated_at = db_time.occurred_at
                  FROM db_time
                 WHERE id = :id
                   AND status = 'RUNNING'
                   AND lease_owner = :leaseOwner
                   AND lease_token = :leaseToken
                   AND lease_expires_at > db_time.occurred_at
                """)
            .bind("failureCode", failureCode)
            .bind("retryDelayMillis", retryDelayMillis)
            .bind("id", claimed.job().id())
            .bind("leaseOwner", claimed.leaseOwner())
            .bind("leaseToken", claimed.leaseToken())
            .fetch()
            .rowsUpdated()
            .map(updated -> updated == 1);
    }

    @Override
    public Mono<Boolean> fail(
        ClaimedExport claimed,
        String failureCode,
        Instant occurredAt
    ) {
        return database.sql("""
                WITH db_time AS MATERIALIZED (
                    SELECT clock_timestamp() AS occurred_at
                )
                UPDATE push_evaluation_exports
                   SET status = 'FAILED',
                       failure_code = :failureCode,
                       lease_owner = NULL,
                       lease_token = NULL,
                       lease_expires_at = NULL,
                       updated_at = db_time.occurred_at
                  FROM db_time
                 WHERE id = :id
                   AND status = 'RUNNING'
                   AND lease_owner = :leaseOwner
                   AND lease_token = :leaseToken
                   AND lease_expires_at > db_time.occurred_at
                """)
            .bind("failureCode", failureCode)
            .bind("id", claimed.job().id())
            .bind("leaseOwner", claimed.leaseOwner())
            .bind("leaseToken", claimed.leaseToken())
            .fetch()
            .rowsUpdated()
            .map(updated -> updated == 1);
    }

    private Mono<InsertJobResult> insertJob(
        ExportJob draft,
        long operationGeneration
    ) {
        return database.sql("""
                WITH db_time AS MATERIALIZED (
                    SELECT clock_timestamp() AS occurred_at
                ),
                live_run AS MATERIALIZED (
                    SELECT run.id
                      FROM push_quality_product_runs_v1 run
                      CROSS JOIN db_time
                     WHERE run.id = :runId
                       AND run.project_id = :projectId
                       AND run.status = 'COMPLETED'
                       AND run.completed_at IS NOT NULL
                       AND run.effective_source_state = 'AVAILABLE'
                ),
                inserted AS (
                    INSERT INTO push_evaluation_exports (
                        id, project_id, run_id, requested_by,
                        export_type, status, selection_fingerprint,
                        download_token_hash, idempotency_key_hash,
                        operation_generation,
                        created_at, next_attempt_at, updated_at
                    )
                    SELECT :id, :projectId, :runId, :requestedBy,
                           :exportType, 'QUEUED',
                           :selectionFingerprint,
                           :downloadTokenHash, :idempotencyKeyHash,
                           :operationGeneration,
                           db_time.occurred_at,
                           db_time.occurred_at,
                           db_time.occurred_at
                      FROM live_run
                      CROSS JOIN db_time
                    ON CONFLICT (
                        project_id,
                        requested_by,
                        idempotency_key_hash
                    )
                    DO NOTHING
                    RETURNING id
                )
                SELECT EXISTS(SELECT 1 FROM live_run)
                           AS source_available,
                       EXISTS(SELECT 1 FROM inserted) AS inserted,
                       db_time.occurred_at
                  FROM db_time
                """)
            .bind("id", draft.id())
            .bind("projectId", draft.projectId())
            .bind("runId", draft.runId())
            .bind("requestedBy", draft.requestedBy())
            .bind("exportType", draft.type().name())
            .bind("selectionFingerprint", draft.selectionFingerprint())
            .bind("downloadTokenHash", draft.downloadTokenHash())
            .bind("idempotencyKeyHash", draft.idempotencyKeyHash())
            .bind("operationGeneration", operationGeneration)
            .map((row, metadata) -> new InsertJobResult(
                Boolean.TRUE.equals(
                    row.get("source_available", Boolean.class)
                ),
                Boolean.TRUE.equals(
                    row.get("inserted", Boolean.class)
                ),
                instant(row.get("occurred_at"))
            ))
            .one();
    }

    private Mono<Void> insertSelections(
        UUID exportId,
        List<CorrectedSelection> selections
    ) {
        UUID[] originRowIds = selections.stream()
            .map(CorrectedSelection::originRowId)
            .toArray(UUID[]::new);
        UUID[] evaluationIds = selections.stream()
            .map(CorrectedSelection::rowEvaluationId)
            .toArray(UUID[]::new);
        UUID[] revisionIds = selections.stream()
            .map(CorrectedSelection::contentRevisionId)
            .toArray(UUID[]::new);
        Integer[] logicalOrder = java.util.stream.IntStream.rangeClosed(
                1,
                selections.size()
            )
            .boxed()
            .toArray(Integer[]::new);
        return database.sql("""
                INSERT INTO push_evaluation_export_selections (
                    export_id, origin_row_id, row_evaluation_id,
                    content_revision_id, logical_order
                )
                SELECT :exportId,
                       selected.origin_row_id,
                       selected.row_evaluation_id,
                       selected.content_revision_id,
                       selected.logical_order
                  FROM unnest(
                      CAST(:originRowIds AS uuid[]),
                      CAST(:evaluationIds AS uuid[]),
                      CAST(:revisionIds AS uuid[]),
                      CAST(:logicalOrder AS integer[])
                  ) AS selected(
                      origin_row_id,
                      row_evaluation_id,
                      content_revision_id,
                      logical_order
                  )
                """)
            .bind("exportId", exportId)
            .bind("originRowIds", originRowIds)
            .bind("evaluationIds", evaluationIds)
            .bind("revisionIds", revisionIds)
            .bind("logicalOrder", logicalOrder)
            .fetch()
            .rowsUpdated()
            .then();
    }

    private Mono<ExportJob> findReplay(
        ExportJob draft,
        long operationGeneration
    ) {
        return database.sql("SELECT " + JOB_COLUMNS
                + " FROM push_evaluation_exports"
                + " WHERE project_id = :projectId"
                + " AND requested_by = :requestedBy"
                + " AND idempotency_key_hash = :idempotencyKeyHash"
                + " AND operation_generation = :operationGeneration")
            .bind("projectId", draft.projectId())
            .bind("requestedBy", draft.requestedBy())
            .bind("idempotencyKeyHash", draft.idempotencyKeyHash())
            .bind("operationGeneration", operationGeneration)
            .map((row, metadata) -> job(row))
            .one();
    }

    private static boolean replayMatches(ExportJob existing, ExportJob draft) {
        return existing.runId().equals(draft.runId())
            && existing.type() == draft.type()
            && existing.selectionFingerprint().equals(
            draft.selectionFingerprint()
        )
            && existing.downloadTokenHash().equals(draft.downloadTokenHash());
    }

    private static ExportJob withCreatedAt(
        ExportJob draft,
        Instant createdAt
    ) {
        return new ExportJob(
            draft.id(),
            draft.projectId(),
            draft.runId(),
            draft.requestedBy(),
            draft.type(),
            draft.status(),
            draft.selectionFingerprint(),
            draft.reportFingerprint(),
            draft.artifactLocator(),
            draft.artifactSha256(),
            draft.artifactBytes(),
            draft.rowCount(),
            draft.downloadTokenHash(),
            draft.idempotencyKeyHash(),
            draft.failureCode(),
            draft.manifestMetadata(),
            draft.attemptCount(),
            draft.leaseOwner(),
            draft.leaseToken(),
            draft.leaseExpiresAt(),
            createdAt,
            draft.completedAt(),
            draft.expiresAt()
        );
    }

    private ExportRow mapExportRow(Row row) {
        return new ExportRow(
            row.get("id", UUID.class),
            row.get("origin_row_id", UUID.class),
            row.get("initial_row_evaluation_id", UUID.class),
            number(row.get("row_number")),
            row.get("user_id_hmac", String.class),
            row.get("content_hash", String.class),
            row.get("system_verdict", String.class),
            row.get("effective_verdict", String.class),
            decimal(row.get("quality_score")),
            row.get("max_severity", String.class),
            strings(row.get("issue_codes")),
            jsonString(row.get("evidence")),
            List.of(),
            row.get("cluster_id", UUID.class),
            Boolean.TRUE.equals(
                row.get("requires_human_review", Boolean.class)
            ),
            number(row.get("profile_version")),
            row.get("rule_version", String.class),
            row.get(
                "model_capability_profile_version",
                String.class
            ),
            row.get("model_fingerprint", String.class),
            nullableJsonString(row.get("evaluator_results")),
            decisionPolicyOutcome(row.get("decision_policy_outcome"))
        );
    }

    private RowDecisionProvenance decisionPolicyOutcome(Object raw) {
        if (raw == null) {
            return null;
        }
        try {
            JsonNode node = jsonNode(raw);
            if (node == null || node.isNull()) {
                return null;
            }
            if (!node.isObject()) {
                throw new IllegalStateException(
                    "Stored export decision policy outcome is not an object"
                );
            }
            return objectMapper.treeToValue(
                node,
                RowDecisionProvenance.class
            );
        } catch (IllegalStateException error) {
            throw error;
        } catch (Exception error) {
            throw new IllegalStateException(
                "Stored export decision policy outcome is invalid",
                error
            );
        }
    }

    private ExportRunContext exportRunContext(Row row, boolean requireBatch) {
        String decisionPolicyVersion = row.get(
            "decision_policy_version",
            String.class
        );
        String decisionPolicyDigest = row.get(
            "decision_policy_digest",
            String.class
        );
        String decisionPolicySnapshotVersion = row.get(
            "decision_policy_snapshot_version",
            String.class
        );
        BatchDecisionProvenance batchOutcome =
            batchDecisionPolicyOutcome(
                row.get("batch_decision_policy_outcome")
            );
        if (decisionPolicyVersion == null) {
            if (decisionPolicyDigest != null
                || decisionPolicySnapshotVersion != null
                || batchOutcome != null) {
                throw new IllegalStateException(
                    "Stored export decision policy lineage is incomplete"
                );
            }
        } else if (decisionPolicyDigest == null
            || decisionPolicySnapshotVersion == null
            || (requireBatch && batchOutcome == null)
            || (batchOutcome != null
                && (!batchOutcome.policyDigest().equals(
                    decisionPolicyDigest
                )
                || !batchOutcome.policySnapshotVersion().equals(
                    decisionPolicySnapshotVersion
                )))) {
            throw new IllegalStateException(
                "Stored export decision policy lineage is inconsistent"
            );
        }
        return new ExportRunContext(
            row.get("project_id", UUID.class),
            row.get("id", UUID.class),
            row.get("source_sha256", String.class),
            row.get("source_state", String.class),
            inputSchema(row.get("column_mapping_json")),
            longNumber(row.get("decision_version")),
            number(row.get("total_rows")),
            number(row.get("profile_version")),
            row.get("config_fingerprint", String.class),
            decisionPolicyVersion,
            decisionPolicyDigest,
            batchOutcome,
            decisionPolicySnapshotVersion
        );
    }

    private BatchDecisionProvenance batchDecisionPolicyOutcome(Object raw) {
        if (raw == null) {
            return null;
        }
        try {
            JsonNode node = jsonNode(raw);
            if (node == null || node.isNull()) {
                return null;
            }
            if (!node.isObject()) {
                throw new IllegalStateException(
                    "Stored batch decision policy outcome is not an object"
                );
            }
            return objectMapper.treeToValue(
                node,
                BatchDecisionProvenance.class
            );
        } catch (IllegalStateException error) {
            throw error;
        } catch (Exception error) {
            throw new IllegalStateException(
                "Stored batch decision policy outcome is invalid",
                error
            );
        }
    }

    private EvaluatorExportRow mapEvaluatorExportRow(Row row) {
        return new EvaluatorExportRow(
            row.get("id", UUID.class),
            number(row.get("row_number")),
            row.get("user_id_hmac", String.class),
            row.get("content_hash", String.class),
            row.get("row_status", String.class),
            row.get("effective_verdict", String.class),
            nullableDecimal(row.get("quality_score")),
            nullableJsonString(row.get("evaluator_results"))
        );
    }

    private static void validateEvaluatorResultPage(
        int afterRowNumber,
        int limit
    ) {
        if (afterRowNumber < 0 || limit < 1 || limit > 500) {
            throw new IllegalArgumentException(
                "Evaluator export row page boundary is invalid"
            );
        }
    }

    private ExportJob job(io.r2dbc.spi.Row row) {
        return new ExportJob(
            row.get("id", UUID.class),
            row.get("project_id", UUID.class),
            row.get("run_id", UUID.class),
            row.get("requested_by", String.class),
            ExportType.valueOf(row.get("export_type", String.class)),
            ExportStatus.valueOf(row.get("status", String.class)),
            row.get("selection_fingerprint", String.class),
            row.get("report_fingerprint", String.class),
            row.get("artifact_locator", String.class),
            row.get("artifact_sha256", String.class),
            longNumber(row.get("artifact_bytes")),
            number(row.get("row_count")),
            row.get("download_token_hash", String.class),
            row.get("idempotency_key_hash", String.class),
            row.get("failure_code", String.class),
            object(row.get("manifest_metadata_json")),
            number(row.get("attempt_count")),
            row.get("lease_owner", String.class),
            row.get("lease_token", UUID.class),
            nullableInstant(row.get("lease_expires_at")),
            instant(row.get("created_at")),
            nullableInstant(row.get("completed_at")),
            nullableInstant(row.get("expires_at"))
        );
    }

    private List<ExportSelection> validateSelectionSet(
        List<ExportSelection> selections
    ) {
        if (selections == null
            || selections.isEmpty()
            || selections.size() > MAX_CORRECTED_SELECTIONS) {
            throw new IllegalArgumentException(
                "Corrected export selections must contain 1..100000 rows"
            );
        }
        Set<UUID> rows = new HashSet<>();
        Set<UUID> evaluations = new HashSet<>();
        for (ExportSelection selection : selections) {
            if (!rows.add(selection.rowId())
                || !evaluations.add(selection.rowEvaluationId())) {
                throw new IllegalArgumentException(
                    "Corrected export contains duplicate or conflicting selections"
                );
            }
        }
        return List.copyOf(selections);
    }

    private UUID artifactId(
        ExportRunContext context,
        String locator
    ) {
        String prefix = "pushquality://projects/" + context.projectId()
            + "/runs/" + context.runId() + "/";
        if (locator == null || !locator.startsWith(prefix)) {
            throw new IllegalStateException(
                "Corrected content locator escaped its run boundary"
            );
        }
        int slash = locator.lastIndexOf('/');
        try {
            return UUID.fromString(locator.substring(slash + 1));
        } catch (RuntimeException exception) {
            throw new IllegalStateException(
                "Corrected content locator is invalid",
                exception
            );
        }
    }

    private InputSchemaSnapshot inputSchema(Object raw) {
        try {
            return objectMapper.treeToValue(
                jsonNode(raw),
                InputSchemaSnapshot.class
            );
        } catch (Exception exception) {
            throw new IllegalStateException(
                "Stored Push Quality input schema is invalid",
                exception
            );
        }
    }

    private List<String> strings(Object raw) {
        try {
            return objectMapper.convertValue(
                jsonNode(raw),
                new TypeReference<List<String>>() {
                }
            );
        } catch (Exception exception) {
            throw new IllegalStateException("Stored export code list is invalid", exception);
        }
    }

    private Map<String, Object> object(Object raw) {
        try {
            return objectMapper.convertValue(
                jsonNode(raw),
                new TypeReference<Map<String, Object>>() {
                }
            );
        } catch (Exception exception) {
            throw new IllegalStateException(
                "Stored export manifest metadata is invalid",
                exception
            );
        }
    }

    private String jsonString(Object raw) {
        try {
            return objectMapper.writeValueAsString(jsonNode(raw));
        } catch (Exception exception) {
            throw new IllegalStateException("Stored export evidence is invalid", exception);
        }
    }

    private String nullableJsonString(Object raw) {
        return raw == null ? null : jsonString(raw);
    }

    private JsonNode jsonNode(Object raw) {
        try {
            String value = raw instanceof Json json ? json.asString() : String.valueOf(raw);
            return objectMapper.readTree(value);
        } catch (Exception exception) {
            throw new IllegalStateException("Stored Push Quality JSON is invalid", exception);
        }
    }

    private Json json(Object value) {
        try {
            return Json.of(objectMapper.writeValueAsString(value));
        } catch (Exception exception) {
            throw new IllegalStateException("Could not serialize export JSON", exception);
        }
    }

    private static String prefixedColumns(String alias) {
        return java.util.Arrays.stream(JOB_COLUMNS.split(","))
            .map(String::trim)
            .map(column -> alias + "." + column)
            .collect(java.util.stream.Collectors.joining(", "));
    }

    private static int number(Object value) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        throw new IllegalStateException("Required export number is missing");
    }

    private static long longNumber(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        throw new IllegalStateException("Required export count is missing");
    }

    private static BigDecimal decimal(Object value) {
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        if (value instanceof Number number) {
            return BigDecimal.valueOf(number.doubleValue());
        }
        throw new IllegalStateException("Required export score is missing");
    }

    private static BigDecimal nullableDecimal(Object value) {
        return value == null ? null : decimal(value);
    }

    private static Instant instant(Object value) {
        if (value instanceof Instant instant) {
            return instant;
        }
        if (value instanceof OffsetDateTime offsetDateTime) {
            return offsetDateTime.toInstant();
        }
        throw new IllegalStateException("Required export timestamp is missing");
    }

    private static Instant nullableInstant(Object value) {
        return value == null ? null : instant(value);
    }

    private static OffsetDateTime timestamp(Instant value) {
        return OffsetDateTime.ofInstant(
            value,
            java.time.ZoneOffset.UTC
        );
    }

    private static long positiveDurationMillis(
        Duration duration,
        String name
    ) {
        if (duration == null || duration.isNegative() || duration.isZero()) {
            throw new IllegalArgumentException(name + " must be positive");
        }
        long millis;
        try {
            millis = duration.toMillis();
        } catch (ArithmeticException exception) {
            throw new IllegalArgumentException(name + " is too large", exception);
        }
        if (millis < 1) {
            throw new IllegalArgumentException(
                name + " must be at least one millisecond"
            );
        }
        return millis;
    }

    private static long boundedDurationBetweenMillis(
        Instant from,
        Instant to,
        Duration maximum,
        String name
    ) {
        if (from == null || to == null) {
            throw new IllegalArgumentException(name + " timestamps are required");
        }
        Duration duration;
        try {
            duration = Duration.between(from, to);
        } catch (ArithmeticException exception) {
            throw new IllegalArgumentException(name + " is invalid", exception);
        }
        long millis = positiveDurationMillis(duration, name);
        if (duration.compareTo(maximum) > 0) {
            throw new IllegalArgumentException(name + " exceeds its maximum");
        }
        return millis;
    }

    private record InsertJobResult(
        boolean sourceAvailable,
        boolean inserted,
        Instant createdAt
    ) {
    }
}
