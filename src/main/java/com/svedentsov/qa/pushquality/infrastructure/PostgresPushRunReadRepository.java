package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.application.PushRunReadPort;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.Verdict;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Preflight;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunType;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPageLimits;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.*;
import io.r2dbc.postgresql.codec.Json;
import io.r2dbc.spi.Row;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Repository
public class PostgresPushRunReadRepository
    implements PushRunReadPort {

    private static final String STATUS_SQL = """
        SELECT r.id AS run_id,
               r.project_id,
               r.source_sha256,
               r.preflight_summary_json ->> 'sourceFilename' AS source_filename,
               metadata.audit_name,
               metadata.audit_description,
               r.effective_source_state AS source_state,
               CASE
                   WHEN r.started_at IS NULL
                   THEN COALESCE(
                       r.draft_expires_at,
                       r.retention_deadline
                   )
                   ELSE r.source_expires_at
               END AS retention_deadline,
               (r.preflight_summary_json - 'previewRows')
                   AS preflight_summary_json,
               r.status AS run_status,
               r.progress,
               r.total_rows,
               r.processed_rows,
               r.partial_failure_count,
               CASE
                   WHEN r.total_score IS NOT NULL THEN r.total_score
                   WHEN r.status <> 'COMPLETED'
                   THEN intermediate_score.average_score
                   ELSE NULL
               END AS total_score,
               r.verdict,
               r.decision_version,
               r.run_type,
               r.parent_run_id,
               r.root_run_id,
               r.version AS run_version,
               r.created_at AS run_created_at,
               r.uploaded_at,
               r.started_at,
               r.updated_at AS run_updated_at,
               r.completed_at,
               r.failure_code AS run_failure_code,
               r.input_snapshot_json -> 'profileRuntime'
                   AS profile_runtime_json,
               j.status AS job_status,
               j.checkpoint_row_number,
               j.attempt_count AS job_attempt_count,
               j.next_attempt_at,
               j.pause_requested_at,
               j.failure_code AS job_failure_code,
               e.sequence_number AS event_sequence,
               e.previous_status,
               e.new_status,
               e.reason_code,
               e.occurred_at,
               r.observed_at AS database_observed_at
          FROM push_quality_product_runs_v1 r
          JOIN push_evaluation_runs metadata
            ON metadata.project_id = r.project_id
           AND metadata.id = r.id
          LEFT JOIN push_evaluation_jobs j
            ON j.run_id = r.id
           AND j.project_id = r.project_id
          LEFT JOIN LATERAL (
              SELECT round(avg(scored_row.quality_score), 3)
                         AS average_score
                FROM push_evaluation_rows scored_row
               WHERE scored_row.project_id = r.project_id
                 AND scored_row.run_id = r.id
                 AND scored_row.quality_score IS NOT NULL
                 AND scored_row.row_number <= LEAST(
                     r.total_rows,
                     CASE
                         WHEN r.status IN ('VALIDATING', 'EVALUATING')
                          AND j.run_id IS NOT NULL
                         THEN j.checkpoint_row_number
                         ELSE GREATEST(
                             r.processed_rows,
                             COALESCE(j.checkpoint_row_number, 0)
                         )
                     END
                 )
          ) intermediate_score ON TRUE
          LEFT JOIN push_evaluation_state_events e
            ON e.run_id = r.id
           AND e.project_id = r.project_id
         WHERE r.project_id = :projectId
           AND r.id = :runId
         ORDER BY e.sequence_number ASC NULLS LAST
        """;

    private static final String HISTORY_SQL = """
        WITH history_count AS (
            SELECT count(*) AS total_items
              FROM push_quality_product_runs_v1_api r
             WHERE r.project_id = :projectId
               AND r.audit_api_version = :auditApiVersion
               AND public.push_quality_execution_scope_v1(r.project_id, r.id) = 'PRODUCTION'
        ),
        history_page AS (
            SELECT r.id AS run_id,
                   r.source_sha256,
                   r.preflight_summary_json ->> 'sourceFilename'
                       AS source_filename,
                   metadata.audit_name,
                   metadata.audit_description,
                   r.effective_source_state AS source_state,
                   r.status,
                   r.progress,
                   r.total_rows,
                   LEAST(
                       r.total_rows,
                       GREATEST(
                           r.processed_rows,
                           COALESCE(job.checkpoint_row_number, 0)
                       )
                   ) AS processed_rows,
                   check_usage.completed_checks,
                   (
                       r.total_rows::bigint
                       * evaluation_plan.total_checks_per_row::bigint
                   ) AS total_checks,
                   token_usage.input_tokens,
                   token_usage.output_tokens,
                   token_usage.llm_call_count,
                   token_usage.llm_average_latency_millis,
                   token_usage.llm_timing_call_count,
                   token_usage.llm_average_input_processing_millis,
                   token_usage.llm_average_output_processing_millis,
                   token_usage.llm_average_input_tokens_per_second,
                   token_usage.llm_average_output_tokens_per_second,
                   token_usage.llm_lifecycle_timing_call_count,
                   token_usage.llm_average_provider_total_millis,
                   token_usage.llm_average_provider_load_millis,
                   token_usage.llm_maximum_provider_load_millis,
                   token_usage.llm_average_effective_input_millis,
                   token_usage.llm_average_warm_input_millis,
                   token_usage.llm_effective_input_tokens_per_second,
                   token_usage.llm_warm_input_tokens_per_second,
                   CASE
                       WHEN r.started_at IS NULL THEN 0
                       ELSE GREATEST(
                           0,
                           floor(
                               EXTRACT(EPOCH FROM (
                                   CASE
                                       WHEN r.status IN (
                                           'COMPLETED',
                                           'FAILED',
                                           'CANCELLED'
                                       )
                                       THEN COALESCE(
                                           r.completed_at,
                                           r.updated_at
                                       )
                                       ELSE statement_timestamp()
                                   END - r.started_at
                               )) * 1000
                           )::bigint
                       )
                   END AS duration_millis,
                   CASE
                       WHEN r.total_score IS NOT NULL THEN r.total_score
                       WHEN r.status <> 'COMPLETED'
                       THEN check_usage.average_score
                       ELSE NULL
                   END AS total_score,
                   r.verdict,
                   r.run_type,
                   r.created_at,
                   r.started_at,
                   r.updated_at,
                   r.completed_at
               FROM push_quality_product_runs_v1_api r
               JOIN push_evaluation_runs metadata
                 ON metadata.project_id = r.project_id
                AND metadata.id = r.id
               LEFT JOIN push_evaluation_jobs job
                 ON job.project_id = r.project_id
                AND job.run_id = r.id
               CROSS JOIN LATERAL (
                  SELECT COALESCE(
                             jsonb_array_length(
                                 r.input_snapshot_json #> ARRAY[
                                     'profileRuntime',
                                     'evaluatorPublication',
                                     'bindings'
                                 ]
                             ),
                             0
                         )::integer AS total_checks_per_row
               ) evaluation_plan
               LEFT JOIN LATERAL (
                  SELECT COALESCE(sum(attempt.input_tokens), 0)::bigint
                             AS input_tokens,
                         COALESCE(sum(attempt.output_tokens), 0)::bigint
                             AS output_tokens,
                         count(exchange.attempt_id)::bigint
                             AS llm_call_count,
                         COALESCE(
                             round(avg(attempt.latency_millis) FILTER (
                                 WHERE exchange.attempt_id IS NOT NULL
                             )),
                             0
                         )::bigint AS llm_average_latency_millis,
                         count(exchange.attempt_id) FILTER (
                             WHERE exchange.input_processing_nanos IS NOT NULL
                               AND exchange.output_processing_nanos IS NOT NULL
                         )::bigint AS llm_timing_call_count,
                         CASE
                             WHEN count(exchange.attempt_id) FILTER (
                                 WHERE exchange.input_processing_nanos IS NOT NULL
                                   AND exchange.output_processing_nanos IS NOT NULL
                             ) > 0
                             THEN round(avg(
                                 exchange.input_processing_nanos
                             ) FILTER (
                                 WHERE exchange.input_processing_nanos IS NOT NULL
                                   AND exchange.output_processing_nanos IS NOT NULL
                             ) / 1000000.0)::bigint
                             ELSE NULL
                         END AS llm_average_input_processing_millis,
                         CASE
                             WHEN count(exchange.attempt_id) FILTER (
                                 WHERE exchange.input_processing_nanos IS NOT NULL
                                   AND exchange.output_processing_nanos IS NOT NULL
                             ) > 0
                             THEN round(avg(
                                 exchange.output_processing_nanos
                             ) FILTER (
                                 WHERE exchange.input_processing_nanos IS NOT NULL
                                   AND exchange.output_processing_nanos IS NOT NULL
                             ) / 1000000.0)::bigint
                             ELSE NULL
                         END AS llm_average_output_processing_millis,
                         CASE
                             WHEN count(exchange.attempt_id) FILTER (
                                 WHERE exchange.input_processing_nanos IS NOT NULL
                                   AND exchange.output_processing_nanos IS NOT NULL
                             ) > 0
                             THEN (
                                 COALESCE(sum(attempt.input_tokens) FILTER (
                                     WHERE exchange.input_processing_nanos IS NOT NULL
                                       AND exchange.output_processing_nanos IS NOT NULL
                                 ), 0)::numeric * 1000000000.0
                                 / NULLIF(sum(
                                     exchange.input_processing_nanos
                                 ) FILTER (
                                     WHERE exchange.input_processing_nanos IS NOT NULL
                                       AND exchange.output_processing_nanos IS NOT NULL
                                 ), 0)
                             )::double precision
                             ELSE NULL
                         END AS llm_average_input_tokens_per_second,
                         CASE
                             WHEN count(exchange.attempt_id) FILTER (
                                 WHERE exchange.input_processing_nanos IS NOT NULL
                                   AND exchange.output_processing_nanos IS NOT NULL
                             ) > 0
                             THEN (
                                 COALESCE(sum(attempt.output_tokens) FILTER (
                                     WHERE exchange.input_processing_nanos IS NOT NULL
                                       AND exchange.output_processing_nanos IS NOT NULL
                                 ), 0)::numeric * 1000000000.0
                                 / NULLIF(sum(
                                     exchange.output_processing_nanos
                                 ) FILTER (
                                     WHERE exchange.input_processing_nanos IS NOT NULL
                                       AND exchange.output_processing_nanos IS NOT NULL
                                 ), 0)
                             )::double precision
                             ELSE NULL
                          END AS llm_average_output_tokens_per_second,
                          count(exchange.attempt_id) FILTER (
                              WHERE exchange.provider_total_duration_nanos
                                  IS NOT NULL
                                AND exchange.provider_load_duration_nanos
                                  IS NOT NULL
                          )::bigint AS llm_lifecycle_timing_call_count,
                          CASE
                              WHEN count(exchange.attempt_id) FILTER (
                                  WHERE exchange.provider_total_duration_nanos
                                      IS NOT NULL
                                    AND exchange.provider_load_duration_nanos
                                      IS NOT NULL
                              ) > 0
                              THEN round(avg(
                                  exchange.provider_total_duration_nanos
                              ) FILTER (
                                  WHERE exchange.provider_total_duration_nanos
                                      IS NOT NULL
                                    AND exchange.provider_load_duration_nanos
                                      IS NOT NULL
                              ) / 1000000.0)::bigint
                              ELSE NULL
                          END AS llm_average_provider_total_millis,
                          CASE
                              WHEN count(exchange.attempt_id) FILTER (
                                  WHERE exchange.provider_total_duration_nanos
                                      IS NOT NULL
                                    AND exchange.provider_load_duration_nanos
                                      IS NOT NULL
                              ) > 0
                              THEN round(avg(
                                  exchange.provider_load_duration_nanos
                              ) FILTER (
                                  WHERE exchange.provider_total_duration_nanos
                                      IS NOT NULL
                                    AND exchange.provider_load_duration_nanos
                                      IS NOT NULL
                              ) / 1000000.0)::bigint
                              ELSE NULL
                          END AS llm_average_provider_load_millis,
                          CASE
                              WHEN count(exchange.attempt_id) FILTER (
                                  WHERE exchange.provider_total_duration_nanos
                                      IS NOT NULL
                                    AND exchange.provider_load_duration_nanos
                                      IS NOT NULL
                              ) > 0
                              THEN round(max(
                                  exchange.provider_load_duration_nanos
                              ) FILTER (
                                  WHERE exchange.provider_total_duration_nanos
                                      IS NOT NULL
                                    AND exchange.provider_load_duration_nanos
                                      IS NOT NULL
                              ) / 1000000.0)::bigint
                              ELSE NULL
                          END AS llm_maximum_provider_load_millis,
                          CASE
                              WHEN count(exchange.attempt_id) FILTER (
                                  WHERE exchange.provider_total_duration_nanos
                                      IS NOT NULL
                                    AND exchange.provider_load_duration_nanos
                                      IS NOT NULL
                              ) > 0
                              THEN round(avg(
                                  exchange.provider_total_duration_nanos
                                  - exchange.output_processing_nanos
                              ) FILTER (
                                  WHERE exchange.provider_total_duration_nanos
                                      IS NOT NULL
                                    AND exchange.provider_load_duration_nanos
                                      IS NOT NULL
                              ) / 1000000.0)::bigint
                              ELSE NULL
                          END AS llm_average_effective_input_millis,
                          CASE
                              WHEN count(exchange.attempt_id) FILTER (
                                  WHERE exchange.provider_total_duration_nanos
                                      IS NOT NULL
                                    AND exchange.provider_load_duration_nanos
                                      IS NOT NULL
                              ) > 0
                              THEN round(avg(
                                  exchange.provider_total_duration_nanos
                                  - exchange.provider_load_duration_nanos
                                  - exchange.output_processing_nanos
                              ) FILTER (
                                  WHERE exchange.provider_total_duration_nanos
                                      IS NOT NULL
                                    AND exchange.provider_load_duration_nanos
                                      IS NOT NULL
                              ) / 1000000.0)::bigint
                              ELSE NULL
                          END AS llm_average_warm_input_millis,
                          CASE
                              WHEN count(exchange.attempt_id) FILTER (
                                  WHERE exchange.provider_total_duration_nanos
                                      IS NOT NULL
                                    AND exchange.provider_load_duration_nanos
                                      IS NOT NULL
                              ) > 0
                              THEN (
                                  COALESCE(sum(attempt.input_tokens) FILTER (
                                      WHERE exchange.provider_total_duration_nanos
                                          IS NOT NULL
                                        AND exchange.provider_load_duration_nanos
                                          IS NOT NULL
                                  ), 0)::numeric * 1000000000.0
                                  / NULLIF(sum(
                                      exchange.provider_total_duration_nanos
                                      - exchange.output_processing_nanos
                                  ) FILTER (
                                      WHERE exchange.provider_total_duration_nanos
                                          IS NOT NULL
                                        AND exchange.provider_load_duration_nanos
                                          IS NOT NULL
                                  ), 0)
                              )::double precision
                              ELSE NULL
                          END AS llm_effective_input_tokens_per_second,
                          CASE
                              WHEN count(exchange.attempt_id) FILTER (
                                  WHERE exchange.provider_total_duration_nanos
                                      IS NOT NULL
                                    AND exchange.provider_load_duration_nanos
                                      IS NOT NULL
                              ) > 0
                              THEN (
                                  COALESCE(sum(attempt.input_tokens) FILTER (
                                      WHERE exchange.provider_total_duration_nanos
                                          IS NOT NULL
                                        AND exchange.provider_load_duration_nanos
                                          IS NOT NULL
                                  ), 0)::numeric * 1000000000.0
                                  / NULLIF(sum(
                                      exchange.provider_total_duration_nanos
                                      - exchange.provider_load_duration_nanos
                                      - exchange.output_processing_nanos
                                  ) FILTER (
                                      WHERE exchange.provider_total_duration_nanos
                                          IS NOT NULL
                                        AND exchange.provider_load_duration_nanos
                                          IS NOT NULL
                                  ), 0)
                              )::double precision
                              ELSE NULL
                          END AS llm_warm_input_tokens_per_second
                    FROM push_row_evaluations evaluation
                    JOIN push_semantic_stage_attempts attempt
                      ON attempt.row_evaluation_id = evaluation.id
                    LEFT JOIN push_semantic_llm_exchanges exchange
                      ON exchange.attempt_id = attempt.id
                     AND exchange.project_id = r.project_id
                     AND exchange.run_id = r.id
                   WHERE evaluation.project_id = r.project_id
                     AND evaluation.source_run_id = r.id
                     AND evaluation.execution_kind
                         IS DISTINCT FROM 'EVALUATOR_RERUN'
              ) token_usage ON TRUE
               LEFT JOIN LATERAL (
                  SELECT COALESCE(
                             sum(
                                 LEAST(
                                     evaluation_plan.total_checks_per_row,
                                     GREATEST(
                                         COALESCE(
                                             jsonb_array_length(
                                                 source_row.display_metrics_json
                                                     -> 'evaluatorResults'
                                             ),
                                             0
                                         ),
                                         COALESCE(
                                             progress.completed_checks,
                                             0
                                         )
                                     )
                                 )
                             ),
                             0
                         )::bigint AS completed_checks,
                         round(avg(source_row.quality_score) FILTER (
                             WHERE source_row.quality_score IS NOT NULL
                               AND source_row.row_number <= LEAST(
                                   r.total_rows,
                                   CASE
                                       WHEN r.status IN (
                                           'VALIDATING',
                                           'EVALUATING'
                                       )
                                        AND job.run_id IS NOT NULL
                                       THEN job.checkpoint_row_number
                                       ELSE GREATEST(
                                           r.processed_rows,
                                           COALESCE(
                                               job.checkpoint_row_number,
                                               0
                                           )
                                       )
                                   END
                               )
                         ), 3) AS average_score
                    FROM push_evaluation_rows source_row
                    LEFT JOIN LATERAL (
                        SELECT candidate.id
                          FROM push_row_evaluations candidate
                         WHERE candidate.project_id = r.project_id
                           AND candidate.source_run_id = r.id
                           AND candidate.source_row_id = source_row.id
                           AND candidate.execution_kind
                               IS DISTINCT FROM 'EVALUATOR_RERUN'
                         ORDER BY candidate.revision_number DESC,
                                  candidate.created_at DESC,
                                  candidate.id DESC
                         LIMIT 1
                    ) latest ON TRUE
                    LEFT JOIN LATERAL (
                        SELECT count(DISTINCT attempt.semantic_batch_id)
                                   FILTER (
                                       WHERE attempt.semantic_task_type =
                                             'CONFIGURABLE_EVALUATOR_EXECUTE'
                                         AND attempt.status IN (
                                             'COMPLETED',
                                             'ABSTAINED',
                                             'INVALID_OUTPUT',
                                             'REJECTED_BY_VALIDATOR',
                                             'RETRYABLE_FAILURE',
                                             'FAILED'
                                         )
                                   )::integer AS completed_checks
                          FROM push_semantic_stage_attempts attempt
                         WHERE attempt.project_id = r.project_id
                           AND attempt.run_id = r.id
                           AND attempt.row_evaluation_id = latest.id
                    ) progress ON TRUE
                   WHERE source_row.project_id = r.project_id
                     AND source_row.run_id = r.id
               ) check_usage ON TRUE
              WHERE r.project_id = :projectId
                AND r.audit_api_version = :auditApiVersion
                AND public.push_quality_execution_scope_v1(r.project_id, r.id) = 'PRODUCTION'
             ORDER BY r.created_at DESC, r.id DESC
             LIMIT :limit
             OFFSET :offset
        )
        SELECT :projectId AS project_id,
               history_count.total_items,
               history_page.run_id,
               history_page.source_sha256,
               history_page.source_filename,
               history_page.audit_name,
               history_page.audit_description,
               history_page.source_state,
               history_page.status,
               history_page.progress,
               history_page.total_rows,
               history_page.processed_rows,
               history_page.completed_checks,
               history_page.total_checks,
               history_page.input_tokens,
               history_page.output_tokens,
               history_page.llm_call_count,
               history_page.llm_average_latency_millis,
               history_page.llm_timing_call_count,
               history_page.llm_average_input_processing_millis,
               history_page.llm_average_output_processing_millis,
               history_page.llm_average_input_tokens_per_second,
               history_page.llm_average_output_tokens_per_second,
               history_page.llm_lifecycle_timing_call_count,
               history_page.llm_average_provider_total_millis,
               history_page.llm_average_provider_load_millis,
               history_page.llm_maximum_provider_load_millis,
               history_page.llm_average_effective_input_millis,
               history_page.llm_average_warm_input_millis,
               history_page.llm_effective_input_tokens_per_second,
               history_page.llm_warm_input_tokens_per_second,
               history_page.duration_millis,
               history_page.total_score,
               history_page.verdict,
               history_page.run_type,
               history_page.created_at,
               history_page.started_at,
               history_page.updated_at,
               history_page.completed_at
          FROM history_count
          LEFT JOIN history_page ON TRUE
         ORDER BY history_page.created_at DESC NULLS LAST,
                  history_page.run_id DESC NULLS LAST
        """;

    private final DatabaseClient database;

    private final ObjectMapper objectMapper;

    public PostgresPushRunReadRepository(
        DatabaseClient database,
        ObjectMapper objectMapper
    ) {
        this.database = database;
        this.objectMapper = objectMapper;
    }

    @Override
    public Mono<StatusProjection> findStatus(UUID projectId, UUID runId) {
        if (projectId == null || runId == null) {
            return Mono.empty();
        }
        return database.sql(STATUS_SQL)
            .bind("projectId", projectId)
            .bind("runId", runId)
            .map((row, metadata) -> mapStatusRow(row))
            .all()
            .collectList()
            .flatMap(rows -> rows.isEmpty()
                ? Mono.empty()
                : Mono.just(statusProjection(rows)));
    }

    @Override
    public Mono<RunHistoryPage> findHistory(
        UUID projectId,
        int page,
        int size,
        String auditApiVersion
    ) {
        validateHistoryPage(page, size);
        if (projectId == null) {
            return Mono.empty();
        }
        if (!"V1".equals(auditApiVersion)) {
            return Mono.error(new IllegalArgumentException(
                "Push audit API version must be V1"
            ));
        }
        long offset = Math.multiplyExact((long) page, size);
        return database.sql(HISTORY_SQL)
            .bind("projectId", projectId)
            .bind("offset", offset)
            .bind("limit", size)
            .bind("auditApiVersion", auditApiVersion)
            .map((row, metadata) -> mapHistoryRow(row))
            .all()
            .collectList()
            .flatMap(rows -> rows.isEmpty()
                ? Mono.empty()
                : Mono.just(historyPage(page, size, rows)));
    }

    private StatusQueryRow mapStatusRow(Row row) {
        JobDiagnostic job = row.get("job_status") == null
            ? null
            : new JobDiagnostic(
            JobStatus.valueOf(row.get("job_status", String.class)),
            requiredInt(row, "checkpoint_row_number"),
            requiredInt(row, "job_attempt_count"),
            requiredInstant(row, "next_attempt_at"),
            nullableInstant(row.get("pause_requested_at")),
            row.get("job_failure_code", String.class)
        );
        StateTransition transition = row.get("event_sequence") == null
            ? null
            : new StateTransition(
            requiredLong(row, "event_sequence"),
            nullableEnum(
                row.get("previous_status", String.class),
                RunStatus.class
            ),
            requiredEnum(row, "new_status", RunStatus.class),
            row.get("reason_code", String.class),
            requiredInstant(row, "occurred_at")
        );
        return new StatusQueryRow(
            row.get("run_id", UUID.class),
            row.get("project_id", UUID.class),
            row.get("source_sha256", String.class),
            row.get("source_filename", String.class),
            row.get("audit_name", String.class),
            row.get("audit_description", String.class),
            requiredEnum(row, "source_state", SourceState.class),
            nullableInstant(row.get("retention_deadline")),
            preflight(row.get("preflight_summary_json")).withoutPreview(),
            requiredEnum(row, "run_status", RunStatus.class),
            requiredNumber(row, "progress").doubleValue(),
            requiredInt(row, "total_rows"),
            requiredInt(row, "processed_rows"),
            requiredInt(row, "partial_failure_count"),
            nullableDouble(row.get("total_score")),
            nullableEnum(row.get("verdict", String.class), Verdict.class),
            requiredLong(row, "decision_version"),
            requiredEnum(row, "run_type", RunType.class),
            row.get("parent_run_id", UUID.class),
            row.get("root_run_id", UUID.class),
            requiredLong(row, "run_version"),
            requiredInstant(row, "run_created_at"),
            requiredInstant(row, "uploaded_at"),
            nullableInstant(row.get("started_at")),
            requiredInstant(row, "run_updated_at"),
            nullableInstant(row.get("completed_at")),
            row.get("run_failure_code", String.class),
            row.get("profile_runtime_json"),
            job,
            transition,
            requiredInstant(row, "database_observed_at")
        );
    }

    private StatusProjection statusProjection(List<StatusQueryRow> rows) {
        StatusQueryRow first = rows.getFirst();
        List<StateTransition> timeline = rows.stream()
            .map(StatusQueryRow::transition)
            .filter(java.util.Objects::nonNull)
            .toList();
        int visibleProcessedRows = first.job() == null
            ? first.processedRows()
            : Math.max(
            first.processedRows(),
            first.job().checkpointRowNumber()
        );
        return new StatusProjection(
            first.runId(),
            first.projectId(),
            first.sourceSha256(),
            first.sourceFilename(),
            first.sourceState(),
            first.retentionDeadline(),
            first.preflight(),
            first.status(),
            first.progress(),
            first.totalRows(),
            visibleProcessedRows,
            first.partialFailureCount(),
            first.totalScore(),
            first.verdict(),
            first.decisionVersion(),
            first.runType(),
            first.parentRunId(),
            first.rootRunId(),
            first.version(),
            first.createdAt(),
            first.uploadedAt(),
            first.startedAt(),
            first.updatedAt(),
            first.completedAt(),
            first.failureCode(),
            first.job(),
            timeline,
            first.observedAt(),
            evaluatorPlan(first.profileRuntimeJson()),
            first.auditName(),
            first.auditDescription()
        );
    }

    private HistoryQueryRow mapHistoryRow(Row row) {
        UUID runId = row.get("run_id", UUID.class);
        RunHistoryItem item = runId == null
            ? null
            : new RunHistoryItem(
            runId,
            row.get("source_sha256", String.class),
            row.get("source_filename", String.class),
            requiredEnum(row, "source_state", SourceState.class),
            requiredEnum(row, "status", RunStatus.class),
            requiredNumber(row, "progress").doubleValue(),
            requiredInt(row, "total_rows"),
            requiredInt(row, "processed_rows"),
            requiredLong(row, "completed_checks"),
            requiredLong(row, "total_checks"),
            requiredLong(row, "input_tokens"),
            requiredLong(row, "output_tokens"),
            requiredLong(row, "llm_call_count"),
            requiredLong(row, "llm_average_latency_millis"),
            requiredLong(row, "llm_timing_call_count"),
            nullableLong(row.get("llm_average_input_processing_millis")),
            nullableLong(row.get("llm_average_output_processing_millis")),
            nullableDouble(row.get(
                "llm_average_input_tokens_per_second"
            )),
            nullableDouble(row.get(
                "llm_average_output_tokens_per_second"
            )),
            requiredLong(row, "llm_lifecycle_timing_call_count"),
            nullableLong(row.get("llm_average_provider_total_millis")),
            nullableLong(row.get("llm_average_provider_load_millis")),
            nullableLong(row.get("llm_maximum_provider_load_millis")),
            nullableLong(row.get("llm_average_effective_input_millis")),
            nullableLong(row.get("llm_average_warm_input_millis")),
            nullableDouble(row.get(
                "llm_effective_input_tokens_per_second"
            )),
            nullableDouble(row.get(
                "llm_warm_input_tokens_per_second"
            )),
            requiredLong(row, "duration_millis"),
            nullableDouble(row.get("total_score")),
            nullableEnum(
                row.get("verdict", String.class),
                Verdict.class
            ),
            requiredEnum(row, "run_type", RunType.class),
            requiredInstant(row, "created_at"),
            nullableInstant(row.get("started_at")),
            requiredInstant(row, "updated_at"),
            nullableInstant(row.get("completed_at")),
            row.get("audit_name", String.class),
            row.get("audit_description", String.class)
        );
        return new HistoryQueryRow(
            row.get("project_id", UUID.class),
            requiredLong(row, "total_items"),
            item
        );
    }

    private static RunHistoryPage historyPage(
        int page,
        int size,
        List<HistoryQueryRow> rows
    ) {
        HistoryQueryRow first = rows.getFirst();
        List<RunHistoryItem> items = rows.stream()
            .map(HistoryQueryRow::item)
            .filter(java.util.Objects::nonNull)
            .toList();
        long totalPages = first.totalItems() / size
            + (first.totalItems() % size == 0 ? 0 : 1);
        return new RunHistoryPage(
            first.projectId(),
            page,
            size,
            first.totalItems(),
            totalPages,
            items
        );
    }

    private Preflight preflight(Object raw) {
        try {
            String value = raw instanceof Json json ? json.asString() : String.valueOf(raw);
            JsonNode stored = objectMapper.readTree(value);
            if (!stored.hasNonNull("inputSchema")) {
                throw new PushQualityFailure(
                    PushQualityFailure.FailureKind.GONE,
                    "Этот запуск создан в устаревшем формате без "
                        + "пользовательских инсайтов. Создайте новый аудит "
                        + "из CSV с пятью обязательными полями."
                );
            }
            if (stored instanceof ObjectNode objectNode) {
                objectNode.remove("sourceFilename");
            }
            return objectMapper.treeToValue(stored, Preflight.class);
        } catch (PushQualityFailure failure) {
            throw failure;
        } catch (Exception exception) {
            throw new IllegalStateException(
                "Stored Push Quality preflight is invalid",
                exception
            );
        }
    }

    /**
     * Projects only safe, immutable evaluator identifiers from the run's
     * already-frozen profile runtime. A missing publication is normal for a
     * legacy historical run and must not be reconstructed from current data.
     */
    private EvaluatorPlanLineage evaluatorPlan(Object raw) {
        if (raw == null) {
            return null;
        }
        try {
            String value = raw instanceof Json json
                ? json.asString()
                : String.valueOf(raw);
            JsonNode runtime = objectMapper.readTree(value);
            JsonNode publication = runtime.path("evaluatorPublication");
            if (!publication.isObject()) {
                return null;
            }
            List<EvaluatorPlanBinding> bindings = new ArrayList<>();
            for (JsonNode binding : publication.path("bindings")) {
                bindings.add(new EvaluatorPlanBinding(
                    requiredText(binding, "evaluatorCode"),
                    requiredUuid(binding, "evaluatorVersionId"),
                    requiredInt(binding, "evaluatorVersion"),
                    requiredText(binding, "familyCode"),
                    requiredText(binding, "taskType")
                ));
            }
            return new EvaluatorPlanLineage(
                requiredUuid(publication, "profileId"),
                requiredUuid(runtime, "profileFamilyId"),
                requiredLong(publication, "profileVersion"),
                requiredText(publication, "publicationVersion"),
                requiredText(publication, "executionPlanDigest"),
                bindings
            );
        } catch (Exception exception) {
            throw new IllegalStateException(
                "Stored evaluator evaluator run lineage is invalid",
                exception
            );
        }
    }

    private static UUID requiredUuid(
        JsonNode node,
        String field
    ) {
        return UUID.fromString(requiredText(node, field));
    }

    private static String requiredText(JsonNode node, String field) {
        String value = node.path(field).asText(null);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(
                "evaluator evaluator lineage field is missing: " + field
            );
        }
        return value;
    }

    private static int requiredInt(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (!value.canConvertToInt()) {
            throw new IllegalArgumentException(
                "evaluator evaluator lineage integer is missing: " + field
            );
        }
        return value.intValue();
    }

    private static long requiredLong(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (!value.canConvertToLong()) {
            throw new IllegalArgumentException(
                "evaluator evaluator lineage long is missing: " + field
            );
        }
        return value.longValue();
    }

    private static void validateHistoryPage(int page, int size) {
        if (page < 0) {
            throw new IllegalArgumentException("page must be zero-based");
        }
        if (size < 1
            || size > PushEvaluationPageLimits.HISTORY_MAX_PAGE_SIZE) {
            throw new IllegalArgumentException(
                "size must be between one and 200"
            );
        }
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
            "Required Push Quality numeric column is missing: " + column
        );
    }

    private static boolean requiredBoolean(Row row, String column) {
        Boolean value = row.get(column, Boolean.class);
        if (value == null) {
            throw new IllegalStateException(
                "Required Push Quality boolean column is missing: " + column
            );
        }
        return value;
    }

    private static Integer nullableInteger(Object value) {
        return value instanceof Number number ? number.intValue() : null;
    }

    private static Long nullableLong(Object value) {
        return value instanceof Number number ? number.longValue() : null;
    }

    private static Double nullableDouble(Object value) {
        return value instanceof Number number ? number.doubleValue() : null;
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
        throw new IllegalStateException("Push Quality score has an invalid type");
    }

    private static Instant requiredInstant(Row row, String column) {
        Instant value = nullableInstant(row.get(column));
        if (value == null) {
            throw new IllegalStateException(
                "Required Push Quality timestamp is missing: " + column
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
        if (value instanceof OffsetDateTime offsetDateTime) {
            return offsetDateTime.toInstant();
        }
        throw new IllegalStateException(
            "Unsupported Push Quality timestamp type: " + value.getClass()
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
                "Required Push Quality enum column is missing: " + column
            );
        }
        return value;
    }

    private static <T extends Enum<T>> T nullableEnum(
        String value,
        Class<T> type
    ) {
        return value == null ? null : Enum.valueOf(type, value);
    }

    private record StatusQueryRow(
        UUID runId,
        UUID projectId,
        String sourceSha256,
        String sourceFilename,
        String auditName,
        String auditDescription,
        SourceState sourceState,
        Instant retentionDeadline,
        Preflight preflight,
        RunStatus status,
        double progress,
        int totalRows,
        int processedRows,
        int partialFailureCount,
        Double totalScore,
        Verdict verdict,
        long decisionVersion,
        RunType runType,
        UUID parentRunId,
        UUID rootRunId,
        long version,
        Instant createdAt,
        Instant uploadedAt,
        Instant startedAt,
        Instant updatedAt,
        Instant completedAt,
        String failureCode,
        Object profileRuntimeJson,
        JobDiagnostic job,
        StateTransition transition,
        Instant observedAt
    ) {
    }

    private record HistoryQueryRow(
        UUID projectId,
        long totalItems,
        RunHistoryItem item
    ) {
    }
}
