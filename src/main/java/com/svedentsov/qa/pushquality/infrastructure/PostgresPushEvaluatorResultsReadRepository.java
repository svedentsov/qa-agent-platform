package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.svedentsov.qa.pushquality.application.PushEvaluatorResultsReadPort;
import com.svedentsov.qa.pushquality.application.PushRowReadPort;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.*;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.EvaluatorSummary;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.EvaluatorSummaryItem;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.EvaluatorSummaryStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.BlockedRowsCompleteness;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.AllEvaluatorRowItem;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.AllEvaluatorRowsPage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.AllEvaluatorRowsSortField;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.AllEvaluatorRowsSortOrder;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.EvaluatorRowItem;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.EvaluatorRowsPage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.EvaluatorRowStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.EvaluatorRowStatusCount;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.EvaluatorRerunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.EvaluatorRerunSummary;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.EvaluatorRerunRow;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.TriageMatrixCell;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.TriageMatrixColumn;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.TriageMatrixPage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.TriageMatrixRow;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.TriageResultPresence;
import io.r2dbc.spi.Row;
import io.r2dbc.postgresql.codec.Json;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Repository
public class PostgresPushEvaluatorResultsReadRepository
    implements PushEvaluatorResultsReadPort {

    private static final int TRIAGE_MAX_PAGE_SIZE = 50;

    private static final String EVALUATOR_SUMMARY_SQL = """
        WITH """ + PushBlockingAttributionSql.BLOCKING_CTES + """
        blocked_row_counts AS (
             SELECT evaluator_code,
                    count(DISTINCT row_id)::integer AS blocked_rows
               FROM blocked_row_attributions
              GROUP BY evaluator_code
         ),
         evaluator_results AS (
            SELECT source_row.id AS row_id,
                   result.value ->> 'evaluatorCode' AS evaluator_code,
                   result.value AS result
              FROM push_evaluation_rows source_row
              CROSS JOIN LATERAL (
                  SELECT DISTINCT ON (
                             candidate.value ->> 'evaluatorCode'
                         ) candidate.value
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
                   ORDER BY candidate.value ->> 'evaluatorCode',
                            candidate.priority
              ) result(value)
             WHERE source_row.project_id = :projectId
               AND source_row.run_id = :runId
        ),
        aggregates AS (
            SELECT result.evaluator_code,
                   count(DISTINCT result.row_id)::integer AS observed_rows,
                   count(DISTINCT result.row_id) FILTER (
                       WHERE jsonb_typeof(result.result -> 'score') = 'number'
                         AND COALESCE(
                             result.result ->> 'executionStatus',
                             result.result ->> 'status'
                         ) = 'COMPLETED'
                   )::integer AS scored_rows,
                   count(DISTINCT result.row_id) FILTER (
                       WHERE COALESCE(
                           result.result ->> 'applicability',
                           CASE
                               WHEN (result.result ->> 'applicable')::boolean
                               THEN 'APPLICABLE'
                               ELSE 'NOT_APPLICABLE'
                           END
                       ) = 'NOT_APPLICABLE'
                   )::integer AS not_applicable_rows,
                   count(DISTINCT result.row_id) FILTER (
                       WHERE jsonb_typeof(result.result -> 'score')
                             IS DISTINCT FROM 'number'
                         AND COALESCE(
                             result.result ->> 'applicability',
                             'APPLICABLE'
                         ) <> 'NOT_APPLICABLE'
                   )::integer AS failed_rows,
                   round(avg((result.result ->> 'score')::numeric) FILTER (
                       WHERE jsonb_typeof(result.result -> 'score') = 'number'
                   ), 3) AS average_score,
                   max(result.result ->> 'scoreGroupId') AS score_group_id
             FROM evaluator_results result
             GROUP BY result.evaluator_code
        ),
         attempt_aggregates AS (
             SELECT binding.evaluator_code,
                    COALESCE(round(sum(
                        CASE WHEN exchange.token_usage_confirmed
                            THEN exchange.input_tokens
                                * member.allocation_fraction
                            ELSE NULL::numeric
                        END
                    )), 0)::bigint
                        AS input_tokens,
                    COALESCE(round(sum(
                        CASE WHEN exchange.token_usage_confirmed
                            THEN exchange.output_tokens
                                * member.allocation_fraction
                            ELSE NULL::numeric
                        END
                    )), 0)::bigint
                        AS output_tokens,
                    COALESCE(round(sum(
                        attempt.latency_millis
                            * member.allocation_fraction
                    )), 0)::bigint AS processing_duration_millis,
                    count(*) > 0
                        AND bool_and(
                            exchange.attempt_id IS NOT NULL
                            AND exchange.token_usage_confirmed
                        ) AS usage_available
               FROM push_semantic_stage_attempts attempt
              JOIN push_evaluator_quality_attempt_members member
                ON member.project_id = attempt.project_id
               AND member.run_id = attempt.run_id
               AND member.attempt_id = attempt.id
              JOIN push_row_evaluations attempt_evaluation
                ON attempt_evaluation.project_id = attempt.project_id
               AND attempt_evaluation.source_run_id = attempt.run_id
               AND attempt_evaluation.id = attempt.row_evaluation_id
               AND attempt_evaluation.execution_kind
                   IS DISTINCT FROM 'EVALUATOR_RERUN'
              JOIN evaluator_bindings binding
                ON binding.evaluator_version_id
                    = member.evaluator_version_id::text
              LEFT JOIN push_semantic_llm_exchanges exchange
                ON exchange.project_id = attempt.project_id
               AND exchange.run_id = attempt.run_id
               AND exchange.attempt_id = attempt.id
              WHERE attempt.project_id = :projectId
                AND attempt.run_id = :runId
               AND attempt.semantic_task_type
                   = 'CONFIGURABLE_EVALUATOR_EXECUTE'
             GROUP BY binding.evaluator_code
        )
        SELECT run.id AS run_id,
               run.total_rows,
               binding.binding_ordinal,
               binding.evaluator_code,
               COALESCE(definition.label, binding.evaluator_code)
                   AS evaluator_name,
               definition.description AS evaluator_description,
               binding.family_code,
               binding.execution_mechanism,
               COALESCE(aggregate.score_group_id, 'UNGROUPED')
                   AS score_group_id,
               COALESCE(aggregate.observed_rows, 0)::integer
                   AS observed_rows,
               COALESCE(aggregate.scored_rows, 0)::integer AS scored_rows,
               COALESCE(aggregate.not_applicable_rows, 0)::integer
                   AS not_applicable_rows,
               COALESCE(aggregate.failed_rows, 0)::integer AS failed_rows,
               GREATEST(
                   run.total_rows - COALESCE(aggregate.observed_rows, 0),
                   0
               )::integer AS missing_rows,
               CASE
                   WHEN run.total_rows = 0 THEN 0::numeric
                   ELSE round(
                       100::numeric * COALESCE(aggregate.scored_rows, 0)
                           / run.total_rows,
                       2
                   )
               END AS coverage_percent,
               aggregate.average_score,
               COALESCE(attempts.input_tokens, 0)::bigint AS input_tokens,
               COALESCE(attempts.output_tokens, 0)::bigint AS output_tokens,
                COALESCE(
                    attempts.processing_duration_millis,
                    0
                )::bigint AS processing_duration_millis,
                COALESCE(attempts.usage_available, FALSE)
                    AS usage_available,
                latest_audit_rerun.operation_id
                    AS latest_rerun_operation_id,
                latest_audit_rerun.status AS latest_rerun_status,
                latest_audit_rerun.target_count
                    AS latest_rerun_target_count,
                latest_audit_rerun.completed_count
                    AS latest_rerun_completed_count,
                latest_audit_rerun.failed_count
                    AS latest_rerun_failed_count,
                latest_audit_rerun.completed_at
                    AS latest_rerun_completed_at,
                CASE
                    WHEN coverage.total_rows = 0
                     AND coverage.status = 'COMPLETED'
                    THEN 0::integer
                    WHEN coverage.valid_rows = 0
                    THEN NULL::integer
                    ELSE COALESCE(blocked.blocked_rows, 0)::integer
                END AS blocked_rows,
                CASE
                    WHEN coverage.total_rows = 0
                     AND coverage.status = 'COMPLETED'
                    THEN 'COMPLETE'
                    WHEN coverage.status = 'COMPLETED'
                     AND coverage.observed_rows = coverage.total_rows
                     AND coverage.valid_rows = coverage.total_rows
                    THEN 'COMPLETE'
                    WHEN coverage.valid_rows > 0
                    THEN 'PARTIAL'
                    ELSE 'UNAVAILABLE'
                END AS blocked_rows_completeness,
                CASE
                   WHEN COALESCE(aggregate.scored_rows, 0) = 0
                    AND COALESCE(aggregate.not_applicable_rows, 0) = 0
                   THEN 'NOT_CALCULATED'
                   WHEN COALESCE(aggregate.failed_rows, 0) = 0
                    AND COALESCE(aggregate.observed_rows, 0) = run.total_rows
                   THEN 'COMPLETED'
                   ELSE 'PARTIAL'
               END AS summary_status
           FROM scoped_run run
           JOIN evaluator_bindings binding ON TRUE
          CROSS JOIN decision_policy_coverage coverage
          LEFT JOIN aggregates aggregate
            ON aggregate.evaluator_code = binding.evaluator_code
          LEFT JOIN attempt_aggregates attempts
            ON attempts.evaluator_code = binding.evaluator_code
          LEFT JOIN blocked_row_counts blocked
            ON blocked.evaluator_code = binding.evaluator_code
          LEFT JOIN push_evaluator_template_definitions definition
            ON definition.evaluator_code = binding.evaluator_code
          LEFT JOIN LATERAL (
                SELECT operation.id AS operation_id,
                       operation.status,
                       operation.target_count,
                       operation.completed_count,
                       operation.failed_count,
                       operation.completed_at
                  FROM push_evaluator_rerun_operations operation
                 WHERE operation.project_id = :projectId
                   AND operation.source_run_id = run.id
                   AND operation.evaluator_code = binding.evaluator_code
                   AND operation.target_kind = 'AUDIT'
                 ORDER BY operation.created_at DESC, operation.id DESC
                 LIMIT 1
          ) latest_audit_rerun ON TRUE
         ORDER BY binding.binding_ordinal, binding.evaluator_code
        """;

    private static final String EVALUATOR_ROWS_SQL = """
        WITH evaluator_binding AS (
            SELECT binding.value ->> 'evaluatorVersionId'
                       AS evaluator_version_id
              FROM push_quality_product_runs_v1 run
              CROSS JOIN LATERAL jsonb_array_elements(COALESCE(
                  run.input_snapshot_json #> ARRAY[
                      'profileRuntime',
                      'evaluatorPublication',
                      'bindings'
                  ],
                  '[]'::jsonb
              )) WITH ORDINALITY binding(value, ordinality)
             WHERE run.project_id = :projectId
               AND run.id = :runId
               AND binding.value ->> 'evaluatorCode' = :evaluatorCode
             ORDER BY binding.ordinality
             LIMIT 1
        ),
        row_page AS (
            SELECT source_row.id AS row_id,
                   source_row.row_number,
                   progress_evaluation.id AS latest_row_evaluation_id,
                   evaluator_result.value AS evaluator_result,
                   evaluator_usage.llm_calls,
                   evaluator_usage.input_tokens,
                   evaluator_usage.output_tokens,
                   evaluator_usage.processing_duration_millis,
                   evaluator_usage.usage_available
              FROM push_evaluation_rows source_row
              LEFT JOIN LATERAL (
                  SELECT candidate.id
                    FROM push_row_evaluations candidate
                   WHERE candidate.project_id = source_row.project_id
                     AND candidate.source_run_id = source_row.run_id
                     AND candidate.source_row_id = source_row.id
                     AND candidate.execution_kind
                         IS DISTINCT FROM 'EVALUATOR_RERUN'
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
                       = :evaluatorCode
                   ORDER BY candidate.priority
                   LIMIT 1
              ) evaluator_result ON TRUE
              LEFT JOIN LATERAL (
                  SELECT COALESCE(round(sum(
                             CASE WHEN exchange.token_usage_confirmed
                                 THEN exchange.input_tokens
                                     * member.allocation_fraction
                                 ELSE NULL::numeric
                             END
                         )), 0)::bigint AS input_tokens,
                         COALESCE(round(sum(
                             CASE WHEN exchange.token_usage_confirmed
                                 THEN exchange.output_tokens
                                     * member.allocation_fraction
                                 ELSE NULL::numeric
                             END
                         )), 0)::bigint AS output_tokens,
                         COALESCE(round(sum(
                             attempt.latency_millis
                                 * member.allocation_fraction
                         )), 0)::bigint AS processing_duration_millis,
                         count(*) > 0
                             AND bool_and(
                                 exchange.attempt_id IS NOT NULL
                                 AND exchange.token_usage_confirmed
                             ) AS usage_available,
                         count(DISTINCT attempt.id)::bigint AS llm_calls
                    FROM push_semantic_stage_attempts attempt
                    JOIN push_evaluator_quality_attempt_members member
                      ON member.project_id = attempt.project_id
                     AND member.run_id = attempt.run_id
                     AND member.attempt_id = attempt.id
                    JOIN evaluator_binding binding
                      ON binding.evaluator_version_id
                          = member.evaluator_version_id::text
                    LEFT JOIN push_semantic_llm_exchanges exchange
                      ON exchange.project_id = attempt.project_id
                     AND exchange.run_id = attempt.run_id
                     AND exchange.attempt_id = attempt.id
                   WHERE attempt.project_id = source_row.project_id
                     AND attempt.run_id = source_row.run_id
                     AND attempt.row_evaluation_id = progress_evaluation.id
                     AND attempt.semantic_task_type
                         = 'CONFIGURABLE_EVALUATOR_EXECUTE'
              ) evaluator_usage ON TRUE
             WHERE source_row.project_id = :projectId
               AND source_row.run_id = :runId
             ORDER BY source_row.row_number ASC, source_row.id ASC
             LIMIT :limit
             OFFSET :offset
        )
        SELECT row_id,
               row_number,
               latest_row_evaluation_id,
               COALESCE(
                   evaluator_result ->> 'status',
                   'NOT_CALCULATED'
               ) AS evaluator_status,
               CASE
                   WHEN evaluator_result ->> 'status' = 'COMPLETED'
                    AND jsonb_typeof(evaluator_result -> 'score') = 'number'
                   THEN (evaluator_result ->> 'score')::numeric
                   ELSE NULL
               END AS evaluator_score,
               CASE
                   WHEN evaluator_result ->> 'status' = 'COMPLETED'
                   THEN evaluator_result ->> 'reason'
                   ELSE NULL
               END AS evaluator_reason,
               CASE WHEN jsonb_typeof(evaluator_result -> 'effectiveFormulaWeight') = 'number'
                    THEN (evaluator_result ->> 'effectiveFormulaWeight')::numeric
                    ELSE NULL END AS effective_formula_weight,
               COALESCE(llm_calls, 0)::bigint AS llm_calls,
               COALESCE(input_tokens, 0)::bigint AS input_tokens,
               COALESCE(output_tokens, 0)::bigint AS output_tokens,
               COALESCE(
                   processing_duration_millis,
                   0
               )::bigint AS processing_duration_millis,
               COALESCE(usage_available, FALSE) AS usage_available
          FROM row_page
         ORDER BY row_number ASC, row_id ASC
        """;

    /**
     * Bounded matrix projection. Source rows are selected and paged by
     * {@link PushRowReadPort#findRows(UUID, UUID, String, int, int)} before this query receives their
     * identifiers, so the cross join can never span the whole audit.
     */
    private static final String TRIAGE_MATRIX_CELLS_SQL = """
        WITH scoped_run AS (
            SELECT run.id,
                   run.input_snapshot_json #> ARRAY[
                       'profileRuntime',
                       'evaluatorPublication',
                       'bindings'
                   ] AS bindings
              FROM push_quality_product_runs_v1 run
             WHERE run.project_id = :projectId
               AND run.id = :runId
        ),
        selected_rows AS (
            SELECT value::uuid AS row_id,
                   ordinality::integer AS row_ordinal
              FROM jsonb_array_elements_text(
                  CAST(:rowIds AS jsonb)
              ) WITH ORDINALITY selected(value, ordinality)
        ),
        evaluator_bindings AS (
            SELECT binding.ordinality::integer AS binding_ordinal,
                   binding.value ->> 'evaluatorCode' AS evaluator_code
              FROM scoped_run run
              CROSS JOIN LATERAL jsonb_array_elements(
                  COALESCE(run.bindings, '[]'::jsonb)
              ) WITH ORDINALITY binding(value, ordinality)
             WHERE jsonb_array_length(
                       CAST(:evaluatorCodes AS jsonb)
                   ) = 0
                OR binding.value ->> 'evaluatorCode' IN (
                       SELECT jsonb_array_elements_text(
                           CAST(:evaluatorCodes AS jsonb)
                       )
                   )
        ),
        matrix AS (
            SELECT selected.row_ordinal,
                   source_row.id AS row_id,
                   binding.binding_ordinal,
                   binding.evaluator_code,
                   evaluator_result.value AS evaluator_result
              FROM scoped_run run
              JOIN selected_rows selected ON TRUE
              JOIN push_evaluation_rows source_row
                ON source_row.project_id = :projectId
               AND source_row.run_id = run.id
               AND source_row.id = selected.row_id
              JOIN evaluator_bindings binding ON TRUE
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
        )
        SELECT row_ordinal,
               row_id,
               binding_ordinal,
               evaluator_code,
               CASE
                   WHEN evaluator_result IS NULL THEN 'ABSENT'
                   ELSE 'PRESENT'
               END AS result_presence,
               COALESCE(
                   evaluator_result ->> 'status',
                   'NOT_CALCULATED'
               ) AS evaluator_status,
               CASE
                   WHEN evaluator_result ->> 'status' = 'COMPLETED'
                    AND jsonb_typeof(evaluator_result -> 'score') = 'number'
                   THEN (evaluator_result ->> 'score')::numeric
                   ELSE NULL
               END AS evaluator_score,
               CASE
                   WHEN jsonb_typeof(evaluator_result -> 'evidence') = 'array'
                   THEN jsonb_array_length(
                       evaluator_result -> 'evidence'
                   ) > 0
                   ELSE FALSE
               END AS has_evidence
          FROM matrix
         ORDER BY row_ordinal, binding_ordinal, evaluator_code
        """;

    private static final String ALL_EVALUATOR_ROWS_SQL = """
        WITH scoped_run AS (
            SELECT run.id,
                   run.input_snapshot_json #> ARRAY[
                       'profileRuntime',
                       'evaluatorPublication',
                       'bindings'
                   ] AS bindings
              FROM push_quality_product_runs_v1 run
             WHERE run.project_id = :projectId
               AND run.id = :runId
        ),
        multi_source_sort_order AS (
            SELECT row_rank.key::uuid AS row_id,
                   max(CAST(row_rank.value AS bigint)) FILTER (
                       WHERE sort_field.key = 'TITLE'
                   ) AS title_sort_rank,
                   max(CAST(row_rank.value AS bigint)) FILTER (
                       WHERE sort_field.key = 'DESCRIPTION'
                   ) AS description_sort_rank,
                   max(CAST(row_rank.value AS bigint)) FILTER (
                       WHERE sort_field.key = 'INSIGHT_TITLE'
                   ) AS insight_title_sort_rank,
                   max(CAST(row_rank.value AS bigint)) FILTER (
                       WHERE sort_field.key = 'INSIGHT_DESCRIPTION'
                   ) AS insight_description_sort_rank
              FROM jsonb_each(
                  CAST(:sourceSortRanks AS jsonb)
              ) sort_field
              CROSS JOIN LATERAL jsonb_each_text(
                  sort_field.value
              ) row_rank
             GROUP BY row_rank.key
        ),
        evaluator_bindings AS (
            SELECT binding.ordinality::integer AS binding_ordinal,
                   binding.value ->> 'evaluatorCode' AS evaluator_code,
                   binding.value ->> 'familyCode' AS family_code
              FROM scoped_run run
              CROSS JOIN LATERAL jsonb_array_elements(
                  COALESCE(run.bindings, '[]'::jsonb)
              ) WITH ORDINALITY binding(value, ordinality)
        ),
        flattened AS (
            SELECT source_row.id AS row_id,
                   source_row.row_number,
                   source_row.user_id,
                   source_row.quality_score AS row_score,
                   progress_evaluation.id AS latest_row_evaluation_id,
                   source_order.title_sort_rank,
                   source_order.description_sort_rank,
                   source_order.insight_title_sort_rank,
                   source_order.insight_description_sort_rank,
                   binding.binding_ordinal,
                   binding.evaluator_code,
                   COALESCE(definition.label, binding.evaluator_code)
                       AS evaluator_name,
                   definition.description AS evaluator_description,
                   binding.family_code,
                   evaluator_result.value AS evaluator_result,
                   latest_rerun.operation_id AS latest_rerun_operation_id,
                   latest_rerun.status AS latest_rerun_status,
                   latest_rerun.target_count AS latest_rerun_target_count,
                   latest_rerun.completed_count
                       AS latest_rerun_completed_count,
                   latest_rerun.failed_count AS latest_rerun_failed_count,
                   latest_rerun.completed_at AS latest_rerun_completed_at,
                   latest_rerun.result_envelope_json
                       AS latest_rerun_result_json
              FROM scoped_run run
              JOIN push_evaluation_rows source_row
                ON source_row.project_id = :projectId
               AND source_row.run_id = run.id
              LEFT JOIN multi_source_sort_order source_order
                ON source_order.row_id = source_row.id
              JOIN evaluator_bindings binding ON TRUE
              LEFT JOIN LATERAL (
                  SELECT candidate.id
                    FROM push_row_evaluations candidate
                   WHERE candidate.project_id = source_row.project_id
                     AND candidate.source_run_id = source_row.run_id
                     AND candidate.source_row_id = source_row.id
                     AND candidate.execution_kind
                         IS DISTINCT FROM 'EVALUATOR_RERUN'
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
              LEFT JOIN LATERAL (
                  SELECT operation.id AS operation_id,
                         operation.status,
                         operation.target_count,
                         operation.completed_count,
                         operation.failed_count,
                         operation.completed_at,
                         CASE
                             WHEN target.status = 'COMPLETED'
                             THEN target.result_envelope_json
                             ELSE NULL::jsonb
                         END AS result_envelope_json
                    FROM push_evaluator_rerun_targets target
                    JOIN push_evaluator_rerun_operations operation
                      ON operation.id = target.operation_id
                     AND operation.project_id = target.project_id
                     AND operation.source_run_id = target.source_run_id
                   WHERE target.project_id = :projectId
                     AND target.source_run_id = run.id
                     AND target.source_row_id = source_row.id
                     AND operation.evaluator_code = binding.evaluator_code
                     AND operation.target_kind = 'AUDIT'
                   ORDER BY operation.created_at DESC, operation.id DESC
                   LIMIT 1
              ) latest_rerun ON TRUE
              LEFT JOIN push_evaluator_template_definitions definition
                ON definition.evaluator_code = binding.evaluator_code
        ),
        normalized AS (
            SELECT flattened.*,
                   COALESCE(
                       evaluator_result ->> 'status',
                       'NOT_CALCULATED'
                   ) AS evaluator_status,
                   CASE
                       WHEN evaluator_result ->> 'status' = 'COMPLETED'
                        AND jsonb_typeof(evaluator_result -> 'score') = 'number'
                       THEN (evaluator_result ->> 'score')::numeric
                       ELSE NULL
                   END AS evaluator_score,
                   CASE
                       WHEN evaluator_result ->> 'status' = 'COMPLETED'
                       THEN evaluator_result ->> 'reason'
                       ELSE NULL
                   END AS evaluator_reason
              FROM flattened
        ),
        status_counts AS (
            SELECT count(*) FILTER (
                       WHERE evaluator_status = 'COMPLETED'
                   )::bigint AS completed_status_count,
                   count(*) FILTER (
                       WHERE evaluator_status = 'ABSTAINED'
                   )::bigint AS abstained_status_count,
                   count(*) FILTER (
                       WHERE evaluator_status = 'SKIPPED'
                   )::bigint AS skipped_status_count,
                   count(*) FILTER (
                       WHERE evaluator_status = 'UNAVAILABLE'
                   )::bigint AS unavailable_status_count,
                   count(*) FILTER (
                       WHERE evaluator_status = 'FAILED'
                   )::bigint AS failed_status_count,
                   count(*) FILTER (
                       WHERE evaluator_status = 'NOT_CALCULATED'
                   )::bigint AS not_calculated_status_count
              FROM normalized
        ),
        filtered AS (
            SELECT *
             FROM normalized
             WHERE (
                       jsonb_array_length(
                           CAST(:evaluatorCodes AS jsonb)
                       ) = 0
                       OR evaluator_code IN (
                           SELECT jsonb_array_elements_text(
                               CAST(:evaluatorCodes AS jsonb)
                           )
                       )
                   )
               AND (
                       jsonb_array_length(
                           CAST(:excludedEvaluatorCodes AS jsonb)
                       ) = 0
                       OR evaluator_code NOT IN (
                           SELECT jsonb_array_elements_text(
                               CAST(:excludedEvaluatorCodes AS jsonb)
                           )
                       )
                   )
               AND (
                       jsonb_array_length(
                           CAST(:statuses AS jsonb)
                       ) = 0
                       OR evaluator_status IN (
                           SELECT jsonb_array_elements_text(
                               CAST(:statuses AS jsonb)
                           )
                       )
                   )
               AND (
                       CAST(:minimumScore AS numeric) IS NULL
                       OR evaluator_score >= CAST(:minimumScore AS numeric)
                   )
               AND (
                       CAST(:maximumScore AS numeric) IS NULL
                       OR evaluator_score <= CAST(:maximumScore AS numeric)
                   )
               AND (
                       CAST(:query AS text) IS NULL
                       OR lower(concat_ws(
                           ' ',
                           row_number::text,
                           evaluator_code,
                           evaluator_name,
                           evaluator_description,
                           family_code,
                           evaluator_status,
                           evaluator_reason
                       )) LIKE '%' || lower(CAST(:query AS text)) || '%'
                   )
        ),
        result_count AS (
            SELECT count(*)::bigint AS total_items
              FROM filtered
        ),
        grouped AS (
            SELECT filtered.*,
                   count(*) OVER (
                       PARTITION BY evaluator_code
                   )::bigint AS evaluator_group_count,
                   avg(evaluator_score) OVER (
                       PARTITION BY evaluator_code
                   ) AS evaluator_group_average_score,
                   count(*) OVER (
                       PARTITION BY row_id
                   )::bigint AS row_group_count
              FROM filtered
        ),
        ranked AS (
            SELECT grouped.*,
                   row_number() OVER (
                       ORDER BY __SORT_CLAUSE__,
                           row_number ASC,
                           row_id ASC,
                           binding_ordinal ASC,
                           evaluator_code ASC
                   ) AS result_order
              FROM grouped
        ),
        result_page AS (
            SELECT *
              FROM ranked
             ORDER BY result_order
             LIMIT :limit
             OFFSET :offset
        )
        SELECT run.id AS run_id,
               count.total_items,
               statuses.completed_status_count,
               statuses.abstained_status_count,
               statuses.skipped_status_count,
               statuses.unavailable_status_count,
               statuses.failed_status_count,
               statuses.not_calculated_status_count,
               page.row_id,
               page.row_number,
               page.latest_row_evaluation_id,
               page.binding_ordinal,
               page.evaluator_code,
               page.evaluator_name,
               page.evaluator_description,
               page.family_code,
               page.evaluator_status,
               page.evaluator_score,
               page.evaluator_reason,
               page.evaluator_group_count,
               page.evaluator_group_average_score,
               page.row_group_count,
               page.row_score,
               page.latest_rerun_operation_id,
               page.latest_rerun_status,
               page.latest_rerun_target_count,
               page.latest_rerun_completed_count,
               page.latest_rerun_failed_count,
               page.latest_rerun_completed_at,
               page.latest_rerun_result_json
          FROM scoped_run run
          CROSS JOIN result_count count
          CROSS JOIN status_counts statuses
          LEFT JOIN result_page page ON TRUE
         ORDER BY page.result_order ASC NULLS LAST
        """;

    private final DatabaseClient database;

    private final ObjectMapper objectMapper;
    private final PushRowReadPort rows;

    public PostgresPushEvaluatorResultsReadRepository(
        DatabaseClient database,
        ObjectMapper objectMapper,
        PushRowReadPort rows
    ) {
        this.database = database;
        this.objectMapper = objectMapper;
        this.rows = rows;
    }

    @Override
    public Mono<EvaluatorSummary> findEvaluatorSummary(
        UUID projectId,
        UUID runId
    ) {
        if (projectId == null || runId == null) {
            return Mono.empty();
        }
        return database.sql(EVALUATOR_SUMMARY_SQL)
            .bind("projectId", projectId)
            .bind("runId", runId)
            .map((row, metadata) -> new EvaluatorSummaryQueryRow(
                row.get("run_id", UUID.class),
                intValue(row.get("total_rows")),
                BlockedRowsCompleteness.valueOf(
                    row.get("blocked_rows_completeness", String.class)
                ),
                new EvaluatorSummaryItem(
                    row.get("evaluator_code", String.class),
                    row.get("evaluator_name", String.class),
                    row.get("evaluator_description", String.class),
                    row.get("family_code", String.class),
                    row.get("score_group_id", String.class),
                    ExecutionMechanism.valueOf(
                        row.get("execution_mechanism", String.class)
                    ),
                    intValue(row.get("total_rows")),
                    intValue(row.get("observed_rows")),
                    intValue(row.get("scored_rows")),
                    intValue(row.get("not_applicable_rows")),
                    intValue(row.get("failed_rows")),
                    intValue(row.get("missing_rows")),
                    row.get("coverage_percent", BigDecimal.class),
                    row.get("average_score", BigDecimal.class),
                    requiredLong(row, "input_tokens"),
                    requiredLong(row, "output_tokens"),
                    requiredLong(row, "processing_duration_millis"),
                    requiredBoolean(row, "usage_available"),
                    row.get("blocked_rows", Integer.class),
                    EvaluatorSummaryStatus.valueOf(
                        row.get("summary_status", String.class)
                    ),
                    evaluatorRerunSummary(row)
                )
            ))
            .all()
            .collectList()
            .flatMap(rows -> rows.isEmpty()
                ? Mono.empty()
                : Mono.just(new EvaluatorSummary(
                    rows.getFirst().runId(),
                    rows.getFirst().totalRows(),
                    rows.size(),
                    rows.getFirst().blockedRowsCompleteness(),
                    rows.stream()
                        .map(EvaluatorSummaryQueryRow::item)
                        .toList()
                )));
    }

    @Override
    public Mono<EvaluatorRowsPage> findEvaluatorRows(
        UUID projectId,
        UUID runId,
        String evaluatorCode,
        int page,
        int size
    ) {
        validatePage(page, size);
        if (projectId == null || runId == null || evaluatorCode == null
            || evaluatorCode.isBlank() || evaluatorCode.length() > 120) {
            return Mono.empty();
        }
        String normalizedEvaluatorCode = evaluatorCode.trim();
        long offset = Math.multiplyExact((long) page, size);
        Mono<List<EvaluatorRowItem>> results = database
            .sql(EVALUATOR_ROWS_SQL)
            .bind("projectId", projectId)
            .bind("runId", runId)
            .bind("evaluatorCode", normalizedEvaluatorCode)
            .bind("offset", offset)
            .bind("limit", size)
            .map((row, metadata) -> new EvaluatorRowItem(
                row.get("row_id", UUID.class),
                row.get("latest_row_evaluation_id", UUID.class),
                requiredInt(row, "row_number"),
                EvaluatorRowStatus.valueOf(
                    row.get("evaluator_status", String.class)
                ),
                row.get("evaluator_score", BigDecimal.class),
                row.get("evaluator_reason", String.class),
                row.get("effective_formula_weight", BigDecimal.class),
                requiredLong(row, "llm_calls"),
                requiredLong(row, "input_tokens"),
                requiredLong(row, "output_tokens"),
                requiredLong(row, "processing_duration_millis"),
                requiredBoolean(row, "usage_available")
            ))
            .all()
            .collectList();
        return Mono.zip(
                rows.findRows(projectId, runId, null, page, size),
                results
            )
            .map(tuple -> new EvaluatorRowsPage(
                tuple.getT1(),
                tuple.getT2()
            ));
    }

    @Override
    public Mono<TriageMatrixPage> findTriageMatrix(
        UUID projectId,
        UUID runId,
        List<String> evaluatorCodes,
        int page,
        int size
    ) {
        validatePage(page, size);
        if (size > TRIAGE_MAX_PAGE_SIZE) {
            throw new IllegalArgumentException(
                "triage matrix size must be between one and "
                    + TRIAGE_MAX_PAGE_SIZE
            );
        }
        if (projectId == null || runId == null) {
            return Mono.empty();
        }
        List<String> normalizedCodes = normalizedEvaluatorCodes(
            evaluatorCodes,
            "evaluatorCodes"
        );
        Set<String> requestedCodes = Set.copyOf(normalizedCodes);
        return rows.findRows(projectId, runId, null, page, size)
            .flatMap(rows -> findEvaluatorSummary(projectId, runId)
                .defaultIfEmpty(new EvaluatorSummary(
                    runId,
                    Math.toIntExact(rows.totalItems()),
                    0,
                    BlockedRowsCompleteness.UNAVAILABLE,
                    List.of()
                ))
                .flatMap(summary -> {
                    List<TriageMatrixColumn> columns = java.util.stream
                        .IntStream.range(0, summary.items().size())
                        .filter(index -> requestedCodes.isEmpty()
                            || requestedCodes.contains(
                                summary.items().get(index).evaluatorCode()
                            ))
                        .mapToObj(index -> {
                            EvaluatorSummaryItem item =
                                summary.items().get(index);
                            return new TriageMatrixColumn(
                                index + 1,
                                item.evaluatorCode(),
                                item.evaluatorName(),
                                item.evaluatorDescription(),
                                item.familyCode(),
                                item.scoreGroupId(),
                                item.expectedRows(),
                                item.observedRows(),
                                item.scoredRows(),
                                item.notApplicableRows(),
                                item.failedRows(),
                                item.missingRows(),
                                item.coveragePercent(),
                                item.averageScore(),
                                item.status()
                            );
                        })
                        .toList();
                    List<UUID> rowIds = rows.items().stream()
                        .map(RowItem::rowId)
                        .toList();
                    if (rowIds.isEmpty() || columns.isEmpty()) {
                        return Mono.just(triageMatrixPage(
                            rows,
                            columns,
                            List.of()
                        ));
                    }
                    List<String> visibleCodes = columns.stream()
                        .map(TriageMatrixColumn::evaluatorCode)
                        .toList();
                    return database.sql(TRIAGE_MATRIX_CELLS_SQL)
                        .bind("projectId", projectId)
                        .bind("runId", runId)
                        .bind(
                            "rowIds",
                            objectMapper.valueToTree(rowIds).toString()
                        )
                        .bind(
                            "evaluatorCodes",
                            objectMapper.valueToTree(visibleCodes).toString()
                        )
                        .map((row, metadata) -> new TriageCellQueryRow(
                            row.get("row_id", UUID.class),
                            new TriageMatrixCell(
                                requiredInt(row, "binding_ordinal"),
                                row.get("evaluator_code", String.class),
                                TriageResultPresence.valueOf(row.get(
                                    "result_presence",
                                    String.class
                                )),
                                EvaluatorRowStatus.valueOf(row.get(
                                    "evaluator_status",
                                    String.class
                                )),
                                row.get("evaluator_score", BigDecimal.class),
                                Boolean.TRUE.equals(row.get(
                                    "has_evidence",
                                    Boolean.class
                                ))
                            )
                        ))
                        .all()
                        .collectList()
                        .map(cells -> triageMatrixPage(
                            rows,
                            columns,
                            cells
                        ));
                }));
    }

    private static TriageMatrixPage triageMatrixPage(
        RowsPage rows,
        List<TriageMatrixColumn> columns,
        List<TriageCellQueryRow> cellRows
    ) {
        Map<UUID, List<TriageMatrixCell>> cellsByRow = new java.util
            .LinkedHashMap<>();
        for (TriageCellQueryRow cellRow : cellRows) {
            cellsByRow.computeIfAbsent(
                cellRow.rowId(),
                ignored -> new ArrayList<>()
            ).add(cellRow.cell());
        }
        java.util.EnumMap<EvaluatorRowStatus, Long> counts =
            new java.util.EnumMap<>(EvaluatorRowStatus.class);
        java.util.Arrays.stream(EvaluatorRowStatus.values())
            .forEach(status -> counts.put(status, 0L));
        cellRows.forEach(cellRow -> counts.compute(
            cellRow.cell().status(),
            (status, count) -> Math.addExact(count == null ? 0L : count, 1L)
        ));
        List<TriageMatrixRow> items = rows.items().stream()
            .map(row -> {
                List<TriageMatrixCell> cells = List.copyOf(
                    cellsByRow.getOrDefault(row.rowId(), List.of())
                );
                long attentionCount = cells.stream()
                    .filter(PostgresPushEvaluatorResultsReadRepository
                        ::triageCellRequiresAttention)
                    .count();
                BigDecimal worstScore = cells.stream()
                    .map(TriageMatrixCell::score)
                    .filter(java.util.Objects::nonNull)
                    .min(BigDecimal::compareTo)
                    .orElse(null);
                return new TriageMatrixRow(
                    row,
                    attentionCount,
                    worstScore,
                    cells
                );
            })
            .toList();
        List<EvaluatorRowStatusCount> statusCounts = java.util.Arrays
            .stream(EvaluatorRowStatus.values())
            .map(status -> new EvaluatorRowStatusCount(
                status,
                counts.get(status)
            ))
            .toList();
        return new TriageMatrixPage(
            rows,
            statusCounts,
            columns,
            items
        );
    }

    private static boolean triageCellRequiresAttention(
        TriageMatrixCell cell
    ) {
        if (cell.status() == EvaluatorRowStatus.FAILED
            || cell.status() == EvaluatorRowStatus.UNAVAILABLE) {
            return true;
        }
        return cell.status() == EvaluatorRowStatus.COMPLETED
            && cell.score() != null
            && cell.score().compareTo(BigDecimal.valueOf(95)) < 0;
    }

    @Override
    public Mono<AllEvaluatorRowsPage> findAllEvaluatorRows(
        UUID projectId,
        UUID runId,
        String query,
        List<String> evaluatorCodes,
        List<String> excludedEvaluatorCodes,
        List<EvaluatorRowStatus> statuses,
        BigDecimal minimumScore,
        BigDecimal maximumScore,
        List<AllEvaluatorRowsSortOrder> sortOrders,
        Map<AllEvaluatorRowsSortField, Map<UUID, Long>> sourceSortRanks,
        int page,
        int size
    ) {
        validatePage(page, size);
        if (projectId == null || runId == null) {
            return Mono.empty();
        }
        sortOrders = List.copyOf(java.util.Objects.requireNonNull(
            sortOrders,
            "sortOrders"
        ));
        if (sortOrders.isEmpty()) {
            throw new IllegalArgumentException("sortOrders must not be empty");
        }
        if (Set.copyOf(sortOrders.stream()
            .map(AllEvaluatorRowsSortOrder::field)
            .toList()).size() != sortOrders.size()) {
            throw new IllegalArgumentException(
                "sortOrders must contain unique fields"
            );
        }
        sourceSortRanks = Map.copyOf(java.util.Objects.requireNonNull(
            sourceSortRanks,
            "sourceSortRanks"
        ));
        String normalizedQuery = optionalFilter(query, 200, "query");
        List<String> normalizedEvaluatorCodes = normalizedEvaluatorCodes(
            evaluatorCodes,
            "evaluatorCodes"
        );
        List<String> normalizedExcludedEvaluatorCodes =
            normalizedEvaluatorCodes(
                excludedEvaluatorCodes,
                "excludedEvaluatorCodes"
            );
        List<String> normalizedStatuses = normalizedStatuses(statuses);
        long offset = Math.multiplyExact((long) page, size);
        DatabaseClient.GenericExecuteSpec statement = database
            .sql(allEvaluatorRowsSql(sortOrders))
            .bind("projectId", projectId)
            .bind("runId", runId)
            .bind(
                "sourceSortRanks",
                objectMapper.valueToTree(sourceSortRanks).toString()
            )
            .bind(
                "evaluatorCodes",
                objectMapper.valueToTree(normalizedEvaluatorCodes).toString()
            )
            .bind(
                "excludedEvaluatorCodes",
                objectMapper.valueToTree(
                    normalizedExcludedEvaluatorCodes
                ).toString()
            )
            .bind(
                "statuses",
                objectMapper.valueToTree(normalizedStatuses).toString()
            )
            .bind("offset", offset)
            .bind("limit", size);
        statement = normalizedQuery == null
            ? statement.bindNull("query", String.class)
            : statement.bind("query", normalizedQuery);
        statement = minimumScore == null
            ? statement.bindNull("minimumScore", BigDecimal.class)
            : statement.bind("minimumScore", minimumScore);
        statement = maximumScore == null
            ? statement.bindNull("maximumScore", BigDecimal.class)
            : statement.bind("maximumScore", maximumScore);
        return statement
            .map((row, metadata) -> {
                UUID rowId = row.get("row_id", UUID.class);
                AllEvaluatorRowItem item = rowId == null
                    ? null
                    : new AllEvaluatorRowItem(
                        rowId,
                        row.get("latest_row_evaluation_id", UUID.class),
                        requiredInt(row, "row_number"),
                        requiredInt(row, "binding_ordinal"),
                        row.get("evaluator_code", String.class),
                        row.get("evaluator_name", String.class),
                        row.get("evaluator_description", String.class),
                        row.get("family_code", String.class),
                        EvaluatorRowStatus.valueOf(
                            row.get("evaluator_status", String.class)
                        ),
                        row.get("evaluator_score", BigDecimal.class),
                        row.get("evaluator_reason", String.class),
                        requiredLong(row, "evaluator_group_count"),
                        row.get(
                            "evaluator_group_average_score",
                            BigDecimal.class
                        ),
                        requiredLong(row, "row_group_count"),
                        row.get("row_score", BigDecimal.class),
                        evaluatorRerunRow(row)
                    );
                return new AllEvaluatorRowsQueryRow(
                    row.get("run_id", UUID.class),
                    requiredLong(row, "total_items"),
                    evaluatorRowStatusCounts(row),
                    item
                );
            })
            .all()
            .collectList()
            .flatMap(rows -> {
                if (rows.isEmpty()) {
                    return Mono.empty();
                }
                long totalItems = rows.getFirst().totalItems();
                long totalPages = totalItems / size
                    + (totalItems % size == 0 ? 0 : 1);
                return Mono.just(new AllEvaluatorRowsPage(
                    rows.getFirst().runId(),
                    page,
                    size,
                    totalItems,
                    totalPages,
                    rows.getFirst().statusCounts(),
                    rows.stream()
                        .map(AllEvaluatorRowsQueryRow::item)
                        .filter(java.util.Objects::nonNull)
                        .toList()
                ));
            });
    }

    private static String allEvaluatorRowsSql(
        List<AllEvaluatorRowsSortOrder> sortOrders
    ) {
        String sortClause = sortOrders.stream()
            .map(PostgresPushEvaluatorResultsReadRepository::sortClause)
            .collect(java.util.stream.Collectors.joining(", "));
        return ALL_EVALUATOR_ROWS_SQL.replace("__SORT_CLAUSE__", sortClause);
    }

    private static String sortClause(AllEvaluatorRowsSortOrder order) {
        AllEvaluatorRowsSortField sortField = order.field();
        String direction = order.descending() ? "DESC" : "ASC";
        String expression = switch (sortField) {
            case ROW_NUMBER -> "row_number";
            case TITLE -> "title_sort_rank";
            case DESCRIPTION -> "description_sort_rank";
            case INSIGHT_TITLE -> "insight_title_sort_rank";
            case INSIGHT_DESCRIPTION -> "insight_description_sort_rank";
            case USER_ID -> "lower(user_id)";
            case EVALUATOR_NAME -> "lower(evaluator_name)";
            case FAMILY_CODE -> "lower(CASE "
                + "WHEN family_code IN ('LENGTH', 'COMPOSITION', "
                + "'INDEPENDENCE') THEN 'Структура' "
                + "WHEN family_code IN ('LEXICON', 'REPETITION', 'STYLE') "
                + "THEN 'Язык и стиль' "
                + "WHEN family_code IN ('PUNCTUATION', 'FORMAT', 'EMOJI') "
                + "THEN 'Оформление' "
                + "WHEN family_code IN ('ADDRESS', 'CALENDAR', 'COUNTRY', "
                + "'CULTURE', 'NUMBERS') THEN 'Контекст и данные' "
                + "WHEN family_code IN ('CALL_TO_ACTION', 'PROMO', 'BRAND') "
                + "THEN 'Маркетинг и бренд' "
                + "WHEN family_code IN ('HEALTH', 'ALCOHOL', 'ETHICS') "
                + "THEN 'Этика и риски' "
                + "ELSE 'Контекст и данные' END)";
            case STATUS -> "lower(CASE evaluator_status "
                + "WHEN 'COMPLETED' THEN 'Рассчитано' "
                + "WHEN 'ABSTAINED' THEN 'Без оценки' "
                + "WHEN 'SKIPPED' THEN 'Пропущено' "
                + "WHEN 'UNAVAILABLE' THEN 'Недоступно' "
                + "WHEN 'FAILED' THEN 'Ошибка' "
                + "WHEN 'NOT_CALCULATED' THEN 'Не рассчитано' END)";
            case SCORE -> "evaluator_score";
            case EVALUATOR_GROUP_SCORE ->
                "evaluator_group_average_score";
            case ROW_SCORE -> "row_score";
            case REASON -> "lower(evaluator_reason)";
            case EVALUATOR_CODE -> "lower(evaluator_code)";
            case EVALUATOR_DESCRIPTION -> "lower(evaluator_description)";
        };
        String effectiveDirection = sortField.requiresSourceContent()
            ? "ASC"
            : direction;
        return expression + " " + effectiveDirection + " NULLS LAST";
    }

    private record EvaluatorSummaryQueryRow(
        UUID runId,
        int totalRows,
        BlockedRowsCompleteness blockedRowsCompleteness,
        EvaluatorSummaryItem item
    ) {
    }

    private record TriageCellQueryRow(
        UUID rowId,
        TriageMatrixCell cell
    ) {
    }

    private record AllEvaluatorRowsQueryRow(
        UUID runId,
        long totalItems,
        List<EvaluatorRowStatusCount> statusCounts,
        AllEvaluatorRowItem item
    ) {
    }

    private static List<EvaluatorRowStatusCount> evaluatorRowStatusCounts(
        Row row
    ) {
        return List.of(
            new EvaluatorRowStatusCount(
                EvaluatorRowStatus.COMPLETED,
                requiredLong(row, "completed_status_count")
            ),
            new EvaluatorRowStatusCount(
                EvaluatorRowStatus.ABSTAINED,
                requiredLong(row, "abstained_status_count")
            ),
            new EvaluatorRowStatusCount(
                EvaluatorRowStatus.SKIPPED,
                requiredLong(row, "skipped_status_count")
            ),
            new EvaluatorRowStatusCount(
                EvaluatorRowStatus.UNAVAILABLE,
                requiredLong(row, "unavailable_status_count")
            ),
            new EvaluatorRowStatusCount(
                EvaluatorRowStatus.FAILED,
                requiredLong(row, "failed_status_count")
            ),
            new EvaluatorRowStatusCount(
                EvaluatorRowStatus.NOT_CALCULATED,
                requiredLong(row, "not_calculated_status_count")
            )
        );
    }

    private static EvaluatorRerunSummary evaluatorRerunSummary(Row row) {
        UUID operationId = row.get(
            "latest_rerun_operation_id",
            UUID.class
        );
        if (operationId == null) {
            return null;
        }
        return new EvaluatorRerunSummary(
            operationId,
            EvaluatorRerunStatus.valueOf(
                row.get("latest_rerun_status", String.class)
            ),
            requiredInt(row, "latest_rerun_target_count"),
            requiredInt(row, "latest_rerun_completed_count"),
            requiredInt(row, "latest_rerun_failed_count"),
            nullableInstant(row.get("latest_rerun_completed_at"))
        );
    }

    private EvaluatorRerunRow evaluatorRerunRow(Row row) {
        UUID operationId = row.get(
            "latest_rerun_operation_id",
            UUID.class
        );
        if (operationId == null) {
            return null;
        }
        Json encodedResult = row.get("latest_rerun_result_json", Json.class);
        JsonNode result = null;
        if (encodedResult != null) {
            try {
                result = objectMapper.readTree(encodedResult.asString());
            } catch (JsonProcessingException exception) {
                throw new IllegalStateException(
                    "Could not decode evaluator rerun result envelope",
                    exception
                );
            }
        }
        return new EvaluatorRerunRow(
            operationId,
            EvaluatorRerunStatus.valueOf(
                row.get("latest_rerun_status", String.class)
            ),
            requiredInt(row, "latest_rerun_target_count"),
            requiredInt(row, "latest_rerun_completed_count"),
            requiredInt(row, "latest_rerun_failed_count"),
            nullableInstant(row.get("latest_rerun_completed_at")),
            result
        );
    }

    private static String optionalFilter(
        String value,
        int maximumLength,
        String field
    ) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.trim();
        if (normalized.length() > maximumLength
            || normalized.codePoints().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        return normalized;
    }

    private static List<String> normalizedEvaluatorCodes(
        List<String> evaluatorCodes,
        String field
    ) {
        List<String> normalized = List.copyOf(java.util.Objects.requireNonNull(
            evaluatorCodes,
            field
        )).stream()
            .map(value -> optionalFilter(value, 120, field))
            .toList();
        if (normalized.stream().anyMatch(java.util.Objects::isNull)) {
            throw new IllegalArgumentException(field + " is invalid");
        }
        if (Set.copyOf(normalized).size() != normalized.size()) {
            throw new IllegalArgumentException(
                field + " must contain unique values"
            );
        }
        return normalized;
    }

    private static List<String> normalizedStatuses(
        List<EvaluatorRowStatus> statuses
    ) {
        List<EvaluatorRowStatus> stable = List.copyOf(
            java.util.Objects.requireNonNull(statuses, "statuses")
        );
        if (Set.copyOf(stable).size() != stable.size()) {
            throw new IllegalArgumentException(
                "statuses must contain unique values"
            );
        }
        return stable.stream().map(Enum::name).toList();
    }

    private static void validatePage(int page, int size) {
        if (page < 0) {
            throw new IllegalArgumentException("page must be zero-based");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("size must be between one and 200");
        }
    }

    private static int intValue(Object value) {
        if (!(value instanceof Number number)) {
            throw new IllegalStateException("Expected numeric query value");
        }
        return number.intValue();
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
}
