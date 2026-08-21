package com.svedentsov.qa.pushquality.infrastructure;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.svedentsov.qa.pushquality.application.PushEvaluationQueryPort;
import com.svedentsov.qa.pushquality.application.PushQualityFailure;
import com.svedentsov.qa.pushquality.domain.PushDeterministicRuleContracts.Severity;
import com.svedentsov.qa.pushquality.domain.PushEvaluationAggregationContracts.Verdict;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.Preflight;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluationContracts.RunType;
import com.svedentsov.qa.pushquality.domain.PushEvaluationPageLimits;
import com.svedentsov.qa.pushquality.domain.PushEvaluationQueryContracts.*;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorPromptContracts.ExecutionMechanism;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.EvaluatorSummary;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.EvaluatorSummaryItem;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.EvaluatorSummaryStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.AllEvaluatorRowItem;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.AllEvaluatorRowsPage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.AllEvaluatorRowsSortField;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.AllEvaluatorRowsSortOrder;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.EvaluatorRowItem;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.EvaluatorRowsPage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.EvaluatorRowStatus;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.EvaluatorRowStatusCount;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.TriageMatrixCell;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.TriageMatrixColumn;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.TriageMatrixPage;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.TriageMatrixRow;
import com.svedentsov.qa.pushquality.domain.PushEvaluatorRunSummaryContracts.TriageResultPresence;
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
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Repository
public class PostgresPushEvaluationQueryRepository
    implements PushEvaluationQueryPort {

    private static final int TRIAGE_MAX_PAGE_SIZE = 50;

    private static final String STATUS_SQL = """
        SELECT r.id AS run_id,
               r.project_id,
               r.source_sha256,
               r.preflight_summary_json ->> 'sourceFilename' AS source_filename,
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

    private static final String ROWS_SQL = """
        WITH scoped_run AS (
            SELECT id,
                   effective_source_state,
                   COALESCE(
                       jsonb_array_length(
                           input_snapshot_json #> ARRAY[
                               'profileRuntime',
                               'evaluatorPublication',
                               'bindings'
                           ]
                       ),
                       0
                   ) AS total_checks
              FROM push_quality_product_runs_v1
             WHERE project_id = :projectId
               AND id = :runId
        ),
        row_count AS (
            SELECT count(*) AS total_items
              FROM push_evaluation_rows r
              JOIN scoped_run s ON s.id = r.run_id
             WHERE r.project_id = :projectId
        ),
        row_page AS (
            SELECT r.id AS row_id,
                   r.row_number,
                   r.system_verdict,
                   r.effective_verdict,
                   r.quality_score,
                   r.max_severity,
                   r.requires_human_review,
                   r.cluster_id,
                   COALESCE(
                       (
                           r.display_metrics_json
                               ->> 'semanticClusterSize'
                       )::integer,
                       CASE
                           WHEN r.cluster_id IS NULL THEN 0
                           ELSE 1
                       END
                   ) AS cluster_size,
                   COALESCE(
                       (
                           r.display_metrics_json
                               ->> 'semanticNearDuplicate'
                       )::boolean,
                       FALSE
                   ) AS semantic_near_duplicate,
                   r.semantic_state,
                   r.review_state,
                   CASE
                       WHEN s.effective_source_state <> 'AVAILABLE'
                       THEN s.effective_source_state
                       ELSE r.source_state
                   END AS row_source_state,
                   CASE
                       WHEN s.effective_source_state <> 'AVAILABLE'
                       THEN s.effective_source_state
                       ELSE r.content_visibility
                   END AS content_visibility,
                   r.row_version,
                   r.review_version,
                   initial.id AS initial_row_evaluation_id,
                   COALESCE(
                       progress_evaluation.id,
                       latest.id
                   ) AS latest_row_evaluation_id,
                   COALESCE(
                       progress_evaluation.revision_number,
                       latest.revision_number
                   ) AS latest_revision_number,
                   COALESCE(
                       progress_evaluation.status,
                       latest.status
                   ) AS latest_revision_status,
                   COALESCE(progress.input_tokens, 0)::bigint
                       AS input_tokens,
                   COALESCE(progress.output_tokens, 0)::bigint
                       AS output_tokens,
                   COALESCE(progress.duration_millis, 0)::bigint
                       AS processing_duration_millis,
                   LEAST(
                       s.total_checks,
                       GREATEST(
                           COALESCE(
                               jsonb_array_length(
                                   r.display_metrics_json
                                       -> 'evaluatorResults'
                               ),
                               0
                           ),
                           COALESCE(
                               jsonb_array_length(
                                   r.display_metrics_json
                                       -> 'liveEvaluatorResults'
                               ),
                               0
                           ),
                           COALESCE(progress.completed_checks, 0)
                       )
                   )::integer AS completed_checks,
                   s.total_checks::integer AS total_checks,
                   r.updated_at AS row_updated_at
              FROM push_evaluation_rows r
              JOIN scoped_run s ON s.id = r.run_id
              LEFT JOIN push_row_evaluations initial
                ON initial.id = r.initial_row_evaluation_id
               AND initial.project_id = r.project_id
               AND initial.source_run_id = r.run_id
               AND initial.source_row_id = r.id
              LEFT JOIN push_row_evaluations latest
                ON latest.id = r.latest_row_evaluation_id
               AND latest.project_id = r.project_id
               AND latest.source_run_id = r.run_id
               AND latest.source_row_id = r.id
              LEFT JOIN LATERAL (
                  SELECT candidate.id,
                         candidate.revision_number,
                         candidate.status
                    FROM push_row_evaluations candidate
                   WHERE candidate.project_id = r.project_id
                     AND candidate.source_run_id = r.run_id
                     AND candidate.source_row_id = r.id
                   ORDER BY candidate.revision_number DESC,
                            candidate.created_at DESC,
                            candidate.id DESC
                   LIMIT 1
              ) progress_evaluation ON TRUE
              LEFT JOIN LATERAL (
                  SELECT COALESCE(sum(attempt.input_tokens), 0)::bigint
                             AS input_tokens,
                         COALESCE(sum(attempt.output_tokens), 0)::bigint
                             AS output_tokens,
                         COALESCE(sum(attempt.latency_millis), 0)::bigint
                             AS duration_millis,
                         count(DISTINCT attempt.semantic_batch_id) FILTER (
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
                     AND attempt.run_id = r.run_id
                     AND attempt.row_evaluation_id =
                         progress_evaluation.id
              ) progress ON TRUE
             WHERE r.project_id = :projectId
             ORDER BY r.row_number ASC, r.id ASC
             LIMIT :limit
             OFFSET :offset
        )
        SELECT s.id AS run_id,
               c.total_items,
               p.row_id,
               p.row_number,
               p.system_verdict,
               p.effective_verdict,
               p.quality_score,
               p.max_severity,
               p.requires_human_review,
               p.cluster_id,
               p.cluster_size,
               p.semantic_near_duplicate,
               p.semantic_state,
               p.review_state,
               p.row_source_state,
               p.content_visibility,
               p.row_version,
               p.review_version,
               p.initial_row_evaluation_id,
               p.latest_row_evaluation_id,
               p.latest_revision_number,
               p.latest_revision_status,
               p.input_tokens,
               p.output_tokens,
               p.processing_duration_millis,
               p.completed_checks,
               p.total_checks,
               p.row_updated_at
          FROM scoped_run s
          CROSS JOIN row_count c
          LEFT JOIN row_page p ON TRUE
         ORDER BY p.row_number ASC NULLS LAST, p.row_id ASC NULLS LAST
        """;

    private static final String EVALUATOR_SUMMARY_SQL = """
        WITH scoped_run AS (
            SELECT id,
                   total_rows,
                   input_snapshot_json #> ARRAY[
                       'profileRuntime',
                       'evaluatorPublication',
                       'bindings'
                   ] AS bindings
              FROM push_quality_product_runs_v1
             WHERE project_id = :projectId
               AND id = :runId
        ),
         evaluator_bindings AS (
             SELECT binding.ordinality::integer AS binding_ordinal,
                    binding.value ->> 'evaluatorCode' AS evaluator_code,
                    binding.value ->> 'evaluatorVersionId'
                        AS evaluator_version_id,
                    binding.value ->> 'familyCode' AS family_code,
                    COALESCE(
                        NULLIF(
                            binding.value #>> ARRAY[
                                'executionConfiguration',
                                'mechanism'
                            ],
                            ''
                        ),
                        'LLM'
                    ) AS execution_mechanism
              FROM scoped_run run
              CROSS JOIN LATERAL jsonb_array_elements(
                  COALESCE(run.bindings, '[]'::jsonb)
              ) WITH ORDINALITY binding(value, ordinality)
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
          LEFT JOIN aggregates aggregate
            ON aggregate.evaluator_code = binding.evaluator_code
          LEFT JOIN attempt_aggregates attempts
            ON attempts.evaluator_code = binding.evaluator_code
          LEFT JOIN push_evaluator_template_definitions definition
            ON definition.evaluator_code = binding.evaluator_code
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
                             ) AS usage_available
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
     * {@link #findRows(UUID, UUID, int, int)} before this query receives their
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
        legacy_source_sort_order AS (
            SELECT value::uuid AS row_id,
                   ordinality::bigint AS source_sort_rank
              FROM jsonb_array_elements_text(
                  CAST(:sourceRowOrder AS jsonb)
              ) WITH ORDINALITY ordered(value, ordinality)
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
        source_sort_order AS (
            SELECT COALESCE(legacy.row_id, multi.row_id) AS row_id,
                   legacy.source_sort_rank,
                   multi.title_sort_rank,
                   multi.description_sort_rank,
                   multi.insight_title_sort_rank,
                   multi.insight_description_sort_rank
              FROM legacy_source_sort_order legacy
              FULL OUTER JOIN multi_source_sort_order multi
                ON multi.row_id = legacy.row_id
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
                   source_order.source_sort_rank,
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
                   evaluator_result.value AS evaluator_result
              FROM scoped_run run
              JOIN push_evaluation_rows source_row
                ON source_row.project_id = :projectId
               AND source_row.run_id = run.id
              LEFT JOIN source_sort_order source_order
                ON source_order.row_id = source_row.id
              JOIN evaluator_bindings binding ON TRUE
              LEFT JOIN LATERAL (
                  SELECT candidate.id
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
               page.row_score
          FROM scoped_run run
          CROSS JOIN result_count count
          CROSS JOIN status_counts statuses
          LEFT JOIN result_page page ON TRUE
         ORDER BY page.result_order ASC NULLS LAST
        """;

    private static final String HISTORY_SQL = """
        WITH history_count AS (
            SELECT count(*) AS total_items
              FROM push_quality_product_runs_v1_api r
             WHERE r.project_id = :projectId
               AND (
                   :apiVersion IS NULL
                   OR r.audit_api_version = :apiVersion
               )
        ),
        history_page AS (
            SELECT r.id AS run_id,
                   r.source_sha256,
                   r.preflight_summary_json ->> 'sourceFilename'
                       AS source_filename,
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
                AND (
                    :apiVersion IS NULL
                    OR r.audit_api_version = :apiVersion
                )
             ORDER BY r.created_at DESC, r.id DESC
             LIMIT :limit
             OFFSET :offset
        )
        SELECT :projectId AS project_id,
               history_count.total_items,
               history_page.run_id,
               history_page.source_sha256,
               history_page.source_filename,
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

    public PostgresPushEvaluationQueryRepository(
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
        int size
    ) {
        return findHistory(projectId, page, size, null);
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
        if (auditApiVersion != null && !"V1".equals(auditApiVersion)) {
            return Mono.error(new IllegalArgumentException(
                "Push audit API version must be V1"
            ));
        }
        long offset = Math.multiplyExact((long) page, size);
        DatabaseClient.GenericExecuteSpec query = database.sql(HISTORY_SQL)
            .bind("projectId", projectId)
            .bind("offset", offset)
            .bind("limit", size);
        query = auditApiVersion == null
            ? query.bindNull("apiVersion", String.class)
            : query.bind("apiVersion", auditApiVersion);
        return query
            .map((row, metadata) -> mapHistoryRow(row))
            .all()
            .collectList()
            .flatMap(rows -> rows.isEmpty()
                ? Mono.empty()
                : Mono.just(historyPage(page, size, rows)));
    }

    @Override
    public Mono<RowsPage> findRows(
        UUID projectId,
        UUID runId,
        int page,
        int size
    ) {
        validatePage(page, size);
        if (projectId == null || runId == null) {
            return Mono.empty();
        }
        long offset = Math.multiplyExact((long) page, size);
        return database.sql(ROWS_SQL)
            .bind("projectId", projectId)
            .bind("runId", runId)
            .bind("offset", offset)
            .bind("limit", size)
            .map((row, metadata) -> mapPageRow(row))
            .all()
            .collectList()
            .flatMap(rows -> rows.isEmpty()
                ? Mono.empty()
                : Mono.just(rowsPage(page, size, rows)));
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
                    EvaluatorSummaryStatus.valueOf(
                        row.get("summary_status", String.class)
                    )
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
                requiredLong(row, "input_tokens"),
                requiredLong(row, "output_tokens"),
                requiredLong(row, "processing_duration_millis"),
                requiredBoolean(row, "usage_available")
            ))
            .all()
            .collectList();
        return Mono.zip(
                findRows(projectId, runId, page, size),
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
        return findRows(projectId, runId, page, size)
            .flatMap(rows -> findEvaluatorSummary(projectId, runId)
                .defaultIfEmpty(new EvaluatorSummary(
                    runId,
                    Math.toIntExact(rows.totalItems()),
                    0,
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
                    .filter(PostgresPushEvaluationQueryRepository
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
        String evaluatorCode,
        EvaluatorRowStatus status,
        BigDecimal minimumScore,
        BigDecimal maximumScore,
        AllEvaluatorRowsSortField sortField,
        boolean descending,
        List<UUID> sourceRowOrder,
        int page,
        int size
    ) {
        validatePage(page, size);
        if (projectId == null || runId == null) {
            return Mono.empty();
        }
        sortField = java.util.Objects.requireNonNull(sortField, "sortField");
        sourceRowOrder = List.copyOf(
            java.util.Objects.requireNonNull(sourceRowOrder, "sourceRowOrder")
        );
        if (Set.copyOf(sourceRowOrder).size() != sourceRowOrder.size()) {
            throw new IllegalArgumentException(
                "sourceRowOrder must contain unique rows"
            );
        }
        String normalizedQuery = optionalFilter(query, 200, "query");
        String normalizedEvaluatorCode = optionalFilter(
            evaluatorCode,
            120,
            "evaluatorCode"
        );
        long offset = Math.multiplyExact((long) page, size);
        DatabaseClient.GenericExecuteSpec statement = database
            .sql(allEvaluatorRowsSql(sortField, descending))
            .bind("projectId", projectId)
            .bind("runId", runId)
            .bind(
                "sourceRowOrder",
                objectMapper.valueToTree(sourceRowOrder).toString()
            )
            .bind("sourceSortRanks", "{}")
            .bind(
                "evaluatorCodes",
                objectMapper.valueToTree(
                    normalizedEvaluatorCode == null
                        ? List.of()
                        : List.of(normalizedEvaluatorCode)
                ).toString()
            )
            .bind("excludedEvaluatorCodes", "[]")
            .bind(
                "statuses",
                objectMapper.valueToTree(
                    status == null ? List.of() : List.of(status.name())
                ).toString()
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
                        row.get("row_score", BigDecimal.class)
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

    @Override
    public Mono<AllEvaluatorRowsPage> findAllEvaluatorRows(
        UUID projectId,
        UUID runId,
        String query,
        String evaluatorCode,
        EvaluatorRowStatus status,
        BigDecimal minimumScore,
        BigDecimal maximumScore,
        List<AllEvaluatorRowsSortOrder> sortOrders,
        Map<AllEvaluatorRowsSortField, Map<UUID, Long>> sourceSortRanks,
        int page,
        int size
    ) {
        return findAllEvaluatorRows(
            projectId,
            runId,
            query,
            evaluatorCode == null ? List.of() : List.of(evaluatorCode),
            status == null ? List.of() : List.of(status),
            minimumScore,
            maximumScore,
            sortOrders,
            sourceSortRanks,
            page,
            size
        );
    }

    @Override
    public Mono<AllEvaluatorRowsPage> findAllEvaluatorRows(
        UUID projectId,
        UUID runId,
        String query,
        List<String> evaluatorCodes,
        List<EvaluatorRowStatus> statuses,
        BigDecimal minimumScore,
        BigDecimal maximumScore,
        List<AllEvaluatorRowsSortOrder> sortOrders,
        Map<AllEvaluatorRowsSortField, Map<UUID, Long>> sourceSortRanks,
        int page,
        int size
    ) {
        return findAllEvaluatorRows(
            projectId,
            runId,
            query,
            evaluatorCodes,
            List.of(),
            statuses,
            minimumScore,
            maximumScore,
            sortOrders,
            sourceSortRanks,
            page,
            size
        );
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
            .bind("sourceRowOrder", "[]")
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
                        row.get("row_score", BigDecimal.class)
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
        AllEvaluatorRowsSortField sortField,
        boolean descending
    ) {
        AllEvaluatorRowsSortOrder primary =
            new AllEvaluatorRowsSortOrder(sortField, descending);
        return switch (sortField) {
            case EVALUATOR_GROUP_SCORE -> allEvaluatorRowsSql(List.of(
                primary,
                new AllEvaluatorRowsSortOrder(
                    AllEvaluatorRowsSortField.EVALUATOR_CODE,
                    false
                ),
                new AllEvaluatorRowsSortOrder(
                    AllEvaluatorRowsSortField.SCORE,
                    descending
                )
            ));
            case ROW_SCORE -> allEvaluatorRowsSql(List.of(
                primary,
                new AllEvaluatorRowsSortOrder(
                    AllEvaluatorRowsSortField.ROW_NUMBER,
                    false
                ),
                new AllEvaluatorRowsSortOrder(
                    AllEvaluatorRowsSortField.SCORE,
                    descending
                )
            ));
            default -> allEvaluatorRowsSql(List.of(primary));
        };
    }

    private static String allEvaluatorRowsSql(
        List<AllEvaluatorRowsSortOrder> sortOrders
    ) {
        List<AllEvaluatorRowsSortOrder> effectiveOrders = sortOrders == null
            || sortOrders.isEmpty()
            ? List.of(new AllEvaluatorRowsSortOrder(
                AllEvaluatorRowsSortField.ROW_NUMBER,
                false
            ))
            : sortOrders;
        String sortClause = effectiveOrders.stream()
            .map(PostgresPushEvaluationQueryRepository::sortClause)
            .collect(java.util.stream.Collectors.joining(", "));
        return ALL_EVALUATOR_ROWS_SQL.replace("__SORT_CLAUSE__", sortClause);
    }

    private static String sortClause(AllEvaluatorRowsSortOrder order) {
        AllEvaluatorRowsSortField sortField = order.field();
        String direction = order.descending() ? "DESC" : "ASC";
        String expression = switch (sortField) {
            case ROW_NUMBER -> "row_number";
            case TITLE -> "COALESCE(title_sort_rank, source_sort_rank)";
            case DESCRIPTION ->
                "COALESCE(description_sort_rank, source_sort_rank)";
            case INSIGHT_TITLE ->
                "COALESCE(insight_title_sort_rank, source_sort_rank)";
            case INSIGHT_DESCRIPTION ->
                "COALESCE(insight_description_sort_rank, source_sort_rank)";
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

    private static int intValue(Object value) {
        if (!(value instanceof Number number)) {
            throw new IllegalStateException("Expected numeric query value");
        }
        return number.intValue();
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
            evaluatorPlan(first.profileRuntimeJson())
        );
    }

    private PageQueryRow mapPageRow(Row row) {
        UUID rowId = row.get("row_id", UUID.class);
        RowItem item = rowId == null ? null : new RowItem(
            rowId,
            requiredInt(row, "row_number"),
            nullableEnum(row.get("system_verdict", String.class), Verdict.class),
            nullableEnum(row.get("effective_verdict", String.class), Verdict.class),
            decimal(row.get("quality_score")),
            nullableEnum(row.get("max_severity", String.class), Severity.class),
            requiredBoolean(row, "requires_human_review"),
            row.get("cluster_id", UUID.class),
            requiredInt(row, "cluster_size"),
            requiredBoolean(row, "semantic_near_duplicate"),
            requiredEnum(row, "semantic_state", SemanticState.class),
            requiredEnum(row, "review_state", ReviewState.class),
            requiredEnum(row, "row_source_state", SourceState.class),
            requiredEnum(row, "content_visibility", ContentVisibility.class),
            requiredLong(row, "row_version"),
            requiredLong(row, "review_version"),
            row.get("initial_row_evaluation_id", UUID.class),
            row.get("latest_row_evaluation_id", UUID.class),
            nullableInteger(row.get("latest_revision_number")),
            nullableEnum(
                row.get("latest_revision_status", String.class),
                RowEvaluationStatus.class
            ),
            requiredLong(row, "input_tokens"),
            requiredLong(row, "output_tokens"),
            requiredLong(row, "processing_duration_millis"),
            requiredInt(row, "completed_checks"),
            requiredInt(row, "total_checks"),
            requiredInstant(row, "row_updated_at")
        );
        return new PageQueryRow(
            row.get("run_id", UUID.class),
            requiredLong(row, "total_items"),
            item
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
            nullableInstant(row.get("completed_at"))
        );
        return new HistoryQueryRow(
            row.get("project_id", UUID.class),
            requiredLong(row, "total_items"),
            item
        );
    }

    private static RowsPage rowsPage(
        int page,
        int size,
        List<PageQueryRow> rows
    ) {
        PageQueryRow first = rows.getFirst();
        List<RowItem> items = rows.stream()
            .map(PageQueryRow::item)
            .filter(java.util.Objects::nonNull)
            .toList();
        long totalPages = first.totalItems() / size
            + (first.totalItems() % size == 0 ? 0 : 1);
        return new RowsPage(
            first.runId(),
            page,
            size,
            first.totalItems(),
            totalPages,
            items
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

    private static void validatePage(int page, int size) {
        if (page < 0) {
            throw new IllegalArgumentException("page must be zero-based");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException("size must be between one and 200");
        }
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

    private record PageQueryRow(
        UUID runId,
        long totalItems,
        RowItem item
    ) {
    }

    private record HistoryQueryRow(
        UUID projectId,
        long totalItems,
        RunHistoryItem item
    ) {
    }
}
