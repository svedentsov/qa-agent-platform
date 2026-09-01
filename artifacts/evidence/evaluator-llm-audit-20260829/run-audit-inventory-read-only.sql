\set ON_ERROR_STOP on
\pset pager off

BEGIN TRANSACTION READ ONLY;
SET LOCAL statement_timeout = '120s';

-- Scope contract:
-- * anchor is the terminal timestamp of Push-Sber-01.07.retest-v22;
-- * only runs that actually started and finished/cancelled after the anchor;
-- * internal dataset-run files are inventoried separately in Markdown and are
--   not mixed with the user-file audit sequence.
WITH cutoff AS (
    SELECT completed_at AS ts
    FROM push_evaluation_runs
    WHERE id = '14193f67-1cf2-4d13-b89f-60250eae86b6'::uuid
), runs AS (
    SELECT run.*,
           COALESCE(
               run.preflight_summary_json ->> 'sourceFilename',
               '<unknown>'
           ) AS filename
    FROM push_evaluation_runs run, cutoff
    WHERE run.completed_at >= cutoff.ts
      AND run.started_at IS NOT NULL
      AND COALESCE(
          run.preflight_summary_json ->> 'sourceFilename',
          ''
      ) NOT LIKE 'dataset-run-%'
), profiles AS (
    SELECT run.id AS run_id,
           jsonb_array_length(
               profile.model_capability_profile -> 'evaluators'
           ) AS binding_count
    FROM runs run
    JOIN push_evaluation_profiles profile ON profile.id = run.profile_id
), row_base AS (
    SELECT run.id AS run_id,
           source_row.id AS row_id,
           source_row.row_number,
           source_row.initial_row_evaluation_id,
           evaluation.status AS evaluation_status,
           evaluation.display_metrics_json
    FROM runs run
    JOIN push_evaluation_rows source_row ON source_row.run_id = run.id
    LEFT JOIN push_row_evaluations evaluation
      ON evaluation.id = source_row.initial_row_evaluation_id
), row_stats AS (
    SELECT run_id,
           count(*) AS stored_rows,
           count(initial_row_evaluation_id) AS reached_rows,
           count(*) FILTER (
               WHERE evaluation_status = 'COMPLETED'
           ) AS completed_eval_rows,
           count(*) FILTER (
               WHERE evaluation_status = 'FAILED'
           ) AS failed_eval_rows,
           count(*) FILTER (
               WHERE initial_row_evaluation_id IS NULL
           ) AS not_requested_rows
    FROM row_base
    GROUP BY run_id
), flat_results AS (
    SELECT row.run_id,
           row.row_id,
           item.value AS result
    FROM row_base row
    CROSS JOIN LATERAL jsonb_array_elements(
        COALESCE(
            row.display_metrics_json -> 'evaluatorResults',
            '[]'::jsonb
        )
    ) item
    WHERE row.initial_row_evaluation_id IS NOT NULL
), per_row_results AS (
    SELECT run_id,
           row_id,
           count(*) AS result_count,
           count(DISTINCT result ->> 'evaluatorCode') AS distinct_codes
    FROM flat_results
    GROUP BY run_id, row_id
), result_stats AS (
    SELECT run_id,
           count(*) AS envelopes,
           count(*) FILTER (
               WHERE result ->> 'status' = 'COMPLETED'
           ) AS completed_results,
           count(*) FILTER (
               WHERE result ->> 'status' = 'SKIPPED'
           ) AS skipped_results,
           count(*) FILTER (
               WHERE result ->> 'status' = 'FAILED'
           ) AS failed_results,
           count(*) FILTER (
               WHERE result -> 'rawScore' IS NOT NULL
                 AND jsonb_typeof(result -> 'rawScore') = 'number'
           ) AS numeric_results,
           count(DISTINCT result ->> 'evaluatorCode') AS evaluator_codes,
           count(*) FILTER (
               WHERE result ->> 'status' = 'COMPLETED'
                 AND nullif(btrim(result ->> 'reason'), '') IS NULL
           ) AS missing_reasons,
           count(*) FILTER (
               WHERE result ->> 'status' = 'COMPLETED'
                 AND COALESCE(result ->> 'reason', '') !~ '[А-Яа-яЁё]'
           ) AS non_russian_reasons,
           count(*) FILTER (
               WHERE result -> 'rawScore' IS NOT NULL
                 AND result -> 'rawScore' <> 'null'::jsonb
                 AND CASE
                     WHEN jsonb_typeof(result -> 'rawScore') = 'number'
                         THEN (result ->> 'rawScore')::numeric NOT BETWEEN 0 AND 1
                     ELSE true
                 END
           ) AS bad_numeric_scores
    FROM flat_results
    GROUP BY run_id
), cardinality_stats AS (
    SELECT result.run_id,
           count(*) FILTER (
               WHERE result.result_count <> profile.binding_count
                  OR result.distinct_codes <> profile.binding_count
           ) AS rows_bad_cardinality,
           min(result.result_count) AS min_results_per_reached_row,
           max(result.result_count) AS max_results_per_reached_row
    FROM per_row_results result
    JOIN profiles profile ON profile.run_id = result.run_id
    GROUP BY result.run_id
), attempts AS (
    SELECT attempt.*
    FROM push_semantic_stage_attempts attempt
    JOIN push_row_evaluations evaluation
      ON evaluation.id = attempt.row_evaluation_id
    JOIN runs run ON run.id = evaluation.source_run_id
    WHERE evaluation.contributes_to_batch_verdict
      AND attempt.semantic_task_type = 'CONFIGURABLE_EVALUATOR_EXECUTE'
), attempt_stats AS (
    SELECT run_id,
           count(*) AS llm_attempts,
           count(*) FILTER (
               WHERE status = 'COMPLETED'
           ) AS completed_attempts,
           count(*) FILTER (
               WHERE status <> 'COMPLETED'
           ) AS noncompleted_attempts,
           count(*) FILTER (
               WHERE failure_reason_code = 'SCHEMA_OUTPUT_INVALID'
           ) AS schema_invalid_attempts,
           count(*) FILTER (
               WHERE failure_reason_code = 'UNKNOWN_RUNTIME_FAILURE'
           ) AS runtime_failure_attempts,
           count(DISTINCT semantic_batch_id) AS llm_batches
    FROM attempts
    GROUP BY run_id
), exchange_stats AS (
    SELECT attempt.run_id,
           count(exchange.attempt_id) AS llm_exchanges,
           count(*) FILTER (
               WHERE exchange.attempt_id IS NULL
           ) AS attempts_without_exchange,
           count(*) FILTER (
               WHERE exchange.attempt_id IS NOT NULL
                 AND nullif(btrim(exchange.request_text), '') IS NULL
           ) AS empty_requests,
           count(*) FILTER (
               WHERE exchange.attempt_id IS NOT NULL
                 AND exchange.response_text IS NULL
           ) AS unavailable_responses,
           count(*) FILTER (
               WHERE exchange.attempt_id IS NOT NULL
                 AND exchange.response_text IS NOT NULL
                 AND nullif(btrim(exchange.response_text), '') IS NULL
           ) AS empty_responses
    FROM attempts attempt
    LEFT JOIN push_semantic_llm_exchanges exchange
      ON exchange.attempt_id = attempt.id
    GROUP BY attempt.run_id
)
SELECT row_number() OVER (
           ORDER BY run.completed_at, run.id
       ) AS ordinal,
       run.id AS run_id,
       run.filename,
       run.profile_version,
       profile.binding_count,
       run.status,
       run.total_rows,
       row_stats.stored_rows,
       row_stats.reached_rows,
       row_stats.completed_eval_rows,
       row_stats.failed_eval_rows,
       row_stats.not_requested_rows,
       COALESCE(cardinality.min_results_per_reached_row, 0)
           AS min_results_per_reached_row,
       COALESCE(cardinality.max_results_per_reached_row, 0)
           AS max_results_per_reached_row,
       COALESCE(cardinality.rows_bad_cardinality, 0)
           AS rows_bad_cardinality,
       COALESCE(result.envelopes, 0) AS envelopes,
       COALESCE(result.completed_results, 0) AS completed_results,
       COALESCE(result.skipped_results, 0) AS skipped_results,
       COALESCE(result.failed_results, 0) AS failed_results,
       COALESCE(result.numeric_results, 0) AS numeric_results,
       COALESCE(result.evaluator_codes, 0) AS evaluator_codes,
       COALESCE(result.missing_reasons, 0) AS missing_reasons,
       COALESCE(result.non_russian_reasons, 0) AS non_russian_reasons,
       COALESCE(result.bad_numeric_scores, 0) AS bad_numeric_scores,
       COALESCE(attempt.llm_batches, 0) AS llm_batches,
       COALESCE(attempt.llm_attempts, 0) AS llm_attempts,
       COALESCE(attempt.noncompleted_attempts, 0)
           AS noncompleted_attempts,
       COALESCE(attempt.schema_invalid_attempts, 0)
           AS schema_invalid_attempts,
       COALESCE(attempt.runtime_failure_attempts, 0)
           AS runtime_failure_attempts,
       COALESCE(exchange.llm_exchanges, 0) AS llm_exchanges,
       COALESCE(exchange.attempts_without_exchange, 0)
           AS attempts_without_exchange,
       COALESCE(exchange.empty_requests, 0) AS empty_requests,
       COALESCE(exchange.unavailable_responses, 0)
           AS unavailable_responses,
       COALESCE(exchange.empty_responses, 0) AS empty_responses,
       run.partial_failure_count,
       run.completed_at
FROM runs run
JOIN profiles profile ON profile.run_id = run.id
LEFT JOIN row_stats ON row_stats.run_id = run.id
LEFT JOIN result_stats result ON result.run_id = run.id
LEFT JOIN cardinality_stats cardinality ON cardinality.run_id = run.id
LEFT JOIN attempt_stats attempt ON attempt.run_id = run.id
LEFT JOIN exchange_stats exchange ON exchange.run_id = run.id
ORDER BY run.completed_at, run.id;

ROLLBACK;
