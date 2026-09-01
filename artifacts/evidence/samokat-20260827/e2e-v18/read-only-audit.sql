\pset pager off
\set ON_ERROR_STOP on
\if :{?run_id}
\else
\set run_id '3db9a81a-a281-49bd-8c99-0da672ecbb4a'
\endif

BEGIN TRANSACTION READ ONLY;

\echo 'RUN'
SELECT id,
       status,
       profile_id,
       profile_version,
       progress,
       processed_rows,
       total_rows,
       partial_failure_count,
       total_score,
       verdict,
       failure_code,
       score_formula_digest,
       started_at,
       completed_at
FROM push_evaluation_runs
WHERE id = :'run_id'::uuid;

\echo 'ROWS_AND_RESULT_CARDINALITY'
WITH latest AS (
    SELECT row.row_number,
           evaluation.status,
           jsonb_array_length(
               COALESCE(evaluation.display_metrics_json -> 'evaluatorResults', '[]'::jsonb)
           ) AS result_count
    FROM push_evaluation_rows row
    JOIN push_row_evaluations evaluation
      ON evaluation.id = row.latest_row_evaluation_id
    WHERE row.run_id = :'run_id'::uuid
)
SELECT count(*) AS rows,
       count(*) FILTER (WHERE status = 'COMPLETED') AS completed_rows,
       min(result_count) AS min_results_per_row,
       max(result_count) AS max_results_per_row,
       sum(result_count) AS accepted_results
FROM latest;

\echo 'FLAT_RESULT_CONTRACT'
WITH flat AS (
    SELECT row.row_number,
           result.value AS result
    FROM push_evaluation_rows row
    JOIN push_row_evaluations evaluation
      ON evaluation.id = row.latest_row_evaluation_id
    CROSS JOIN LATERAL jsonb_array_elements(
        COALESCE(evaluation.display_metrics_json -> 'evaluatorResults', '[]'::jsonb)
    ) result
    WHERE row.run_id = :'run_id'::uuid
)
SELECT count(*) AS accepted_results,
       count(DISTINCT row_number) AS rows,
       count(DISTINCT result ->> 'evaluatorCode') AS evaluator_codes,
       count(*) FILTER (WHERE result ->> 'status' NOT IN ('COMPLETED', 'SKIPPED'))
           AS non_terminal_results,
       count(*) FILTER (WHERE result ->> 'executionStatus' NOT IN ('COMPLETED', 'NOT_CALLED'))
           AS bad_execution_status,
       count(*) FILTER (
           WHERE result ->> 'applicability' = 'APPLICABLE'
             AND (result ->> 'rawScore' IS NULL
                  OR (result ->> 'rawScore')::numeric < 0
                  OR (result ->> 'rawScore')::numeric > 1)
       ) AS bad_numeric_scores,
       count(*) FILTER (
           WHERE result ->> 'applicability' = 'APPLICABLE'
             AND nullif(btrim(result ->> 'reason'), '') IS NULL
       ) AS missing_reasons,
       count(*) FILTER (
           WHERE result ->> 'applicability' = 'APPLICABLE'
             AND COALESCE(result ->> 'reason', '') !~ '[А-Яа-яЁё]'
       ) AS reasons_without_cyrillic,
       count(*) FILTER (WHERE result ? 'outcomeCode' AND result ->> 'outcomeCode' IS NOT NULL)
           AS model_owned_outcomes
FROM flat;

\echo 'DUPLICATE_OR_MISSING_BINDINGS'
WITH flat AS (
    SELECT row.row_number,
           result.value ->> 'evaluatorCode' AS evaluator_code
    FROM push_evaluation_rows row
    JOIN push_row_evaluations evaluation
      ON evaluation.id = row.latest_row_evaluation_id
    CROSS JOIN LATERAL jsonb_array_elements(
        COALESCE(evaluation.display_metrics_json -> 'evaluatorResults', '[]'::jsonb)
    ) result
    WHERE row.run_id = :'run_id'::uuid
), per_row AS (
    SELECT row_number,
           count(*) AS total_results,
           count(DISTINCT evaluator_code) AS distinct_results
    FROM flat
    GROUP BY row_number
)
SELECT count(*) FILTER (WHERE total_results <> 94) AS rows_not_94,
       count(*) FILTER (WHERE total_results <> distinct_results) AS rows_with_duplicates
FROM per_row;

\echo 'RESULT_STATUS_COUNTS'
WITH flat AS (
    SELECT result.value AS result
    FROM push_evaluation_rows row
    JOIN push_row_evaluations evaluation
      ON evaluation.id = row.latest_row_evaluation_id
    CROSS JOIN LATERAL jsonb_array_elements(
        COALESCE(evaluation.display_metrics_json -> 'evaluatorResults', '[]'::jsonb)
    ) result
    WHERE row.run_id = :'run_id'::uuid
)
SELECT result ->> 'applicability' AS applicability,
       result ->> 'executionStatus' AS execution_status,
       result ->> 'status' AS status,
       count(*) AS result_count
FROM flat
GROUP BY 1, 2, 3
ORDER BY 1, 2, 3;

\echo 'SCORE_DISTRIBUTION'
WITH flat AS (
    SELECT result.value AS result
    FROM push_evaluation_rows row
    JOIN push_row_evaluations evaluation
      ON evaluation.id = row.latest_row_evaluation_id
    CROSS JOIN LATERAL jsonb_array_elements(
        COALESCE(evaluation.display_metrics_json -> 'evaluatorResults', '[]'::jsonb)
    ) result
    WHERE row.run_id = :'run_id'::uuid
)
SELECT (result ->> 'rawScore')::numeric AS raw_score,
       count(*) AS result_count
FROM flat
WHERE result ->> 'rawScore' IS NOT NULL
GROUP BY 1
ORDER BY 1;

\echo 'LOWERED_RESULTS'
WITH flat AS (
    SELECT row.row_number,
           result.value AS result
    FROM push_evaluation_rows row
    JOIN push_row_evaluations evaluation
      ON evaluation.id = row.latest_row_evaluation_id
    CROSS JOIN LATERAL jsonb_array_elements(
        COALESCE(evaluation.display_metrics_json -> 'evaluatorResults', '[]'::jsonb)
    ) result
    WHERE row.run_id = :'run_id'::uuid
)
SELECT row_number,
       result ->> 'evaluatorCode' AS evaluator_code,
       result ->> 'rawScore' AS raw_score,
       result ->> 'reason' AS reason,
       result -> 'evidence' AS evidence
FROM flat
WHERE result ->> 'rawScore' IS NOT NULL
  AND (result ->> 'rawScore')::numeric < 1
ORDER BY row_number, evaluator_code;

\echo 'TARGETED_APPLICABILITY'
WITH flat AS (
    SELECT row.row_number,
           result.value AS result
    FROM push_evaluation_rows row
    JOIN push_row_evaluations evaluation
      ON evaluation.id = row.latest_row_evaluation_id
    CROSS JOIN LATERAL jsonb_array_elements(
        COALESCE(evaluation.display_metrics_json -> 'evaluatorResults', '[]'::jsonb)
    ) result
    WHERE row.run_id = :'run_id'::uuid
)
SELECT result ->> 'evaluatorCode' AS evaluator_code,
       result ->> 'applicability' AS applicability,
       result ->> 'executionStatus' AS execution_status,
       count(*) AS result_count
FROM flat
WHERE result ->> 'evaluatorCode' IN ('TOV_PRODUCT_SCENARIO_FIT', 'TOV_INSIGHT_UTILIZATION')
GROUP BY 1, 2, 3
ORDER BY 1, 2, 3;

\echo 'PROVIDER_AND_PROMPT_CONTRACT'
SELECT count(*) AS exchanges,
       count(*) FILTER (WHERE exchange.unavailable_reason IS NOT NULL) AS unavailable_exchanges,
       count(*) FILTER (WHERE exchange.request_text IS NULL OR exchange.request_text = '') AS empty_requests,
       count(*) FILTER (WHERE exchange.response_text IS NULL OR exchange.response_text = '') AS empty_responses,
       count(*) FILTER (
           WHERE left(
                     exchange.request_text,
                     length(E'[system]\n' || version.compiled_prompt)
                 ) <> E'[system]\n' || version.compiled_prompt
       ) AS prompt_snapshot_mismatches,
       count(*) FILTER (WHERE exchange.request_text LIKE '%"evidenceIndex"%')
           AS legacy_evidence_index_requests,
       count(*) FILTER (
           WHERE exchange.request_text LIKE '%"campaignType"%'
              OR exchange.request_text LIKE '%"locale"%'
              OR exchange.request_text LIKE '%"platform"%'
              OR exchange.request_text LIKE '%"provider"%'
       ) AS removed_context_fields_in_requests,
       count(*) FILTER (
           WHERE exchange.response_text IS NOT NULL
             AND exchange.response_text <> ''
             AND exchange.response_text !~
               '"score"[[:space:]]*:[[:space:]]*[0-9]+([.][0-9]+)?[[:space:]]*}[[:space:]]*][[:space:]]*}[[:space:]]*$'
       ) AS responses_without_score_last
FROM push_semantic_llm_exchanges exchange
JOIN push_evaluator_template_versions version
  ON version.id = split_part(exchange.prompt_version, ':', 2)::uuid
WHERE exchange.run_id = :'run_id'::uuid;

\echo 'STAGE_ATTEMPTS'
SELECT status,
       count(*) AS attempts,
       count(*) FILTER (WHERE failure_reason_code IS NOT NULL) AS failures,
       sum(input_tokens) AS input_tokens,
       sum(output_tokens) AS output_tokens
FROM push_semantic_stage_attempts
WHERE run_id = :'run_id'::uuid
GROUP BY status
ORDER BY status;

\echo 'PERSISTED_STAGE_RESULTS'
SELECT output_schema_version,
       count(*) AS stage_results,
       sum(result_count) AS accepted_result_count
FROM push_semantic_stage_results
WHERE run_id = :'run_id'::uuid
GROUP BY output_schema_version
ORDER BY output_schema_version;

\echo 'BUDGET_TELEMETRY'
SELECT count(*) AS reservations,
       count(*) FILTER (WHERE telemetry_recorded_at IS NULL) AS missing_telemetry,
       sum(reserved_tokens) AS reserved_tokens,
       sum(actual_input_tokens) AS actual_input_tokens,
       sum(actual_output_tokens) AS actual_output_tokens
FROM push_semantic_budget_reservations
WHERE run_id = :'run_id'::uuid;

ROLLBACK;
